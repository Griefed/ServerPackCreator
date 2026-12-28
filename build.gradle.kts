import com.install4j.gradle.Install4jTask
import de.griefed.common.gradle.BuildVersion
import de.griefed.common.gradle.LicenseAgreementRenderer
import de.griefed.common.gradle.SubprojectLicenseFilter
import org.gradle.internal.os.OperatingSystem
import org.gradle.plugins.ide.idea.model.IdeaLanguageLevel
import java.time.LocalDate

plugins {
    idea
    // Puts build-logic's helper classes (BuildVersion and friends) on this script's classpath.
    id("serverpackcreator.java-conventions") apply false
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.nexusPublish)
    alias(libs.plugins.licenseReport)
    alias(libs.plugins.install4j)
}

// A real build script, so the type-safe accessor works here; the precompiled script plugins in
// build-logic have to read the same entry the long way round. One value either way.
val javaLanguageLevel = IdeaLanguageLevel(libs.versions.java.get())

// The root project applies no convention plugin, so it needs the same guard `java-conventions` gives
// every module: `media` below hands `version.toString()` to install4j as the installer's release
// number and as the `projectVersion` compiler variable.
version = BuildVersion.of(project)

idea {
    project {
        languageLevel = javaLanguageLevel
        modules.forEach {
            it.isDownloadJavadoc = true
            it.isDownloadSources = true
            it.languageLevel = javaLanguageLevel
        }
    }
}


nexusPublishing {
    repositories {
        sonatype {
            nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
            snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
            username.set(System.getenv("OSSRH_USERNAME"))
            password.set(System.getenv("OSSRH_PASSWORD"))
        }
    }
}


licenseReport {
    outputDir = "$projectDir/licenses"
    configurations = arrayOf("runtimeClasspath", "compileClasspath")

    // springdoc exists only to regenerate serverpackcreator-help/Writerside/api-docs.yaml and is declared
    // `developmentOnly`, so it is NOT in the shipped jar -- verified by listing the bootJar, which contains
    // no springdoc or swagger entry. It nonetheless reaches compileClasspath/runtimeClasspath above, so
    // without this the LICENSE-AGREEMENT files -- documents about what ships -- would list a build tool,
    // and churn 303 lines in two shipped files on every springdoc bump.
    excludeGroups = arrayOf("org.springdoc")

    filters = arrayOf(
        com.github.jk1.license.filter.LicenseBundleNormalizer(),
        SubprojectLicenseFilter()
    )

    renderers = arrayOf(
        com.github.jk1.license.render.InventoryHtmlReportRenderer("index.html", "Dependency Licences"),
        com.github.jk1.license.render.InventoryMarkdownReportRenderer("licences.md", "Dependency Licenses"),
        LicenseAgreementRenderer("LICENSE-AGREEMENT"),
        LicenseAgreementRenderer("LICENSE-AGREEMENT.txt")
    )
}

// The example plugin's jar, consumed as an ARTIFACT rather than by reaching into the other project's
// task container. `project.childProjects[...]?.tasks?.jar?.get()?.archiveFile?.get()` needed that
// project to be evaluated already — which is what evaluationDependsOnChildren() was there for — and
// still ended in a `!!` at both use sites because every link in the chain is nullable. A dependency on
// the project resolves lazily and carries the task dependency with it, so the jar is built on demand.
// `create(name) { }` rather than the `creating` delegate, deprecated in Gradle 9.7 (9.6 upgrading
// guide). The delegate only supplied the name from the property, so the name is unchanged — which
// matters, because `pluginArtifact` below is consumed by string name.
val examplePlugin: Configuration = configurations.create("examplePlugin") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

// The grinder plugin's jar, kept in its own configuration rather than added to `examplePlugin`:
// only the example may reach the api test-resources directory below, and one configuration per
// destination is what keeps that separation from depending on somebody remembering it.
val grinderPlugin: Configuration = configurations.create("grinderPlugin") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

// The server-test plugin's jar. Same reasoning as the grinder's: its own configuration, and the app's
// plugins directory as its only destination.
val serverTestPlugin: Configuration = configurations.create("serverTestPlugin") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

// The self-extracting-packs plugin's jar. Same reasoning as the grinder's: its own configuration, and
// the app's plugins directory as its only destination — it provides one extension point, where
// `copyPluginsApiUnitTests` below needs a plugin that provides all six.
val selfExtractPlugin: Configuration = configurations.create("selfExtractPlugin") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    examplePlugin(project(path = ":serverpackcreator-plugin-example", configuration = "pluginArtifact"))
    grinderPlugin(project(path = ":serverpackcreator-plugin-grinder", configuration = "pluginArtifact"))
    serverTestPlugin(project(path = ":serverpackcreator-plugin-servertest", configuration = "pluginArtifact"))
    selfExtractPlugin(project(path = ":serverpackcreator-plugin-selfextract", configuration = "pluginArtifact"))
}

// Every plugin that belongs in the app's plugins directory, listed ONCE. Both the copy and the build
// below read this, so they cannot diverge — a plugin added here is staged *and* built, where two
// separate lists would let it be staged unbuilt, which is precisely the drift this list exists to stop.
// `copyPluginsApiUnitTests` deliberately does not read it; see the comment there.
val appPluginConfigurations: List<Configuration> =
    listOf(examplePlugin, grinderPlugin, serverTestPlugin, selfExtractPlugin)

val appPlugins = layout.projectDirectory.dir("serverpackcreator-app/tests/plugins")
val apiPlugins = layout.projectDirectory.dir("serverpackcreator-api/src/test/resources/testresources/plugins")

tasks.register<Delete>("cleanAppPlugins") {
    delete(fileTree(appPlugins) { include("**/*.jar") })
}

tasks.register<Copy>("copyPluginsToApp") {
    description = "Refreshes every plugin in the app's manual-test plugins directory."
    dependsOn("cleanAppPlugins")
    appPluginConfigurations.forEach { from(it) }
    into(appPlugins)
}

// The `build` task of every plugin the app stages, derived from the same list `copyPluginsToApp` reads --
// naming the configurations a second time here is how a plugin comes to be staged but never built.
// `ProjectDependency.path` rather than `dependencyProject` deliberately: a path is a lazy string, while
// reaching for the project object is cross-project access, which this build does not do.
val pluginBuildTasks: List<String> = appPluginConfigurations
    .flatMap { configuration -> configuration.dependencies.withType(ProjectDependency::class.java) }
    .map { dependency -> "${dependency.path}:build" }
    .distinct()

// `copyPluginsToApp` already builds the jars it copies — the `pluginArtifact` configurations carry that
// task dependency — so without this the copy is free to run before the builds that verify them, and the
// staged jars would be the ones from before the tests that were about to fail. Only ordering: it adds no
// dependency, so `copyPluginsToApp` on its own is unchanged and still skips the tests.
tasks.named("copyPluginsToApp") {
    group = "help"
    description = "Copy the plugins to the app's manual-test plugins directory."
    mustRunAfter(pluginBuildTasks)
}

tasks.register("buildPlugins") {
    group = "build"
    description = "Builds every plugin module, tests included, then refreshes them in the app's manual-test plugins directory."
    // Both, not just the copy: `copyPluginsToApp` builds the jars but runs none of the plugins' tests,
    // measured at 0 of them, so a jar staged that way is unverified. The `mustRunAfter` above is what
    // makes "then" mean anything.
    dependsOn(pluginBuildTasks)
    dependsOn("copyPluginsToApp")
}

tasks.register<Delete>("cleanApiUnitTestPlugins") {
    delete(fileTree(apiPlugins) { include("**/*.jar") })
}

// DELIBERATELY the example plugin alone. ApiPluginsTest loops over every plugin jar it finds here and
// asserts each one provides ALL SIX extension types; the grinder plugin provides two (TabExtension and
// PreGenExtension) and the server-test plugin provides one (TabExtension), so adding either to this copy
// turns that suite red. The example is the only plugin that exercises every extension point, which is
// exactly why it is the one this test loads.
tasks.register<Copy>("copyPluginsApiUnitTests") {
    description = "Refreshes the example plugin ApiPluginsTest loads through pf4j."
    dependsOn("cleanApiUnitTestPlugins")
    from(examplePlugin)
    into(apiPlugins)
}

tasks.register<Delete>("cleanLicenseReport") {
    delete(projectDir.resolve("serverpackcreator-app/src/main/resources/de/griefed/resources/gui/LICENSE-AGREEMENT"))
}

// Both ends of this task are GENERATED and gitignored -- `licenses/*` covers the source, and the
// destination has its own .gitignore entry. Neither is committed, so a build never dirties the tree
// and nobody can commit one developer's `-Pversion` into a document about what ships.
tasks.register<Copy>("copyLicenseReport") {
    // dependsOn, not just the `finalizedBy` below. A finalizer runs the copy AFTER the report, but it
    // does not make the copy REQUIRE it -- and `processResources` depends on this task directly, so
    // without this edge the copy can run with no source at all. A Gradle `Copy` whose source is absent
    // reports NO-SOURCE and succeeds, which packaged a jar carrying no third-party notice and said
    // nothing. Measured before this line existed: `:copyLicenseReport` -> `NO-SOURCE`, BUILD
    // SUCCESSFUL, destination absent.
    dependsOn(tasks.named("generateLicenseReport"))
    from(rootDir.resolve("licenses/LICENSE-AGREEMENT"))
    into(rootDir.resolve("serverpackcreator-app/src/main/resources/de/griefed/resources/gui"))
}

tasks.generateLicenseReport {
    mustRunAfter(tasks.named("cleanLicenseReport"))
    finalizedBy(tasks.named("copyLicenseReport"))
}

install4j {
    //Set the install4jHomeDir-property for building on your own machine, or use the paths listed below according
    //to your operating system family.
    // `providers.gradleProperty` instead of the `properties` map, which Gradle 9.7 deprecates. It also
    // avoids a trap: `properties["x"]` on an ABSENT key returns null, whose `.toString()` is the string
    // "null" — not blank, so a `isNotBlank` guard passes it and installDir becomes a directory named
    // `null`. `orNull` plus `takeIf { it.isNotBlank() }` handles the absent and the empty case alike.
    installDir = providers.gradleProperty("install4jHomeDir").orNull
        ?.takeIf { it.isNotBlank() }
        ?.let { file(it) }
        ?: when {
            OperatingSystem.current().isWindows -> file("C:\\Program Files\\install4j")
            //Ensure your install4j installation is available under this location
            OperatingSystem.current().isMacOsX -> file("/Applications/install4j.app")
            //Ensure your install4j installation is available under this location
            else -> file("/opt/install4j")
        }
    verbose = true
}

// Packages `serverpackcreator-app/build/libs` as it finds it and builds no application: CI restores that
// directory from the `gradle-jars` artifact, and a local run needs `:serverpackcreator-app:bootJar` first.
tasks.register<Install4jTask>("media") {
    // `spc.install4j` reads `licenses/LICENSE-AGREEMENT.txt` for the installer's licence screen, and that
    // file is generated and gitignored, so this edge is what puts it on disk before install4j reads it.
    dependsOn(tasks.named("generateLicenseReport"))
    // The launchers find their jar by scanning that directory, so exactly one application jar may be in it:
    // none ships an installer that cannot start, two leave the choice to scan order. Classifier jars are not
    // application jars: CI's `gradle-jars` artifact carries the `-javadoc` jar beside the boot jar, and
    // Spring Boot's JarLauncher starts from the jar holding its own class, which only the boot jar does.
    val applicationLibs = file("serverpackcreator-app/build/libs")
    val classifierJars = listOf("-plain.jar", "-javadoc.jar", "-sources.jar")
    doFirst {
        val applicationJars = applicationLibs.listFiles { jar ->
            jar.name.endsWith(".jar") && classifierJars.none { jar.name.endsWith(it) }
        }.orEmpty().map { it.name }.sorted()
        check(applicationJars.size == 1) {
            "media packages $applicationLibs as it finds it and expects exactly one application jar there, " +
                "found ${applicationJars.size}: $applicationJars. Run ./gradlew :serverpackcreator-app:bootJar " +
                "with the same -Pversion first, and remove any stale jar."
        }
    }
    verbose = true
    release = version.toString()
    projectFile = file("spc.install4j")
    variables.putAll(
        mutableMapOf(
        "projectDir" to rootDir.absolutePath,
        "projectVersion" to version.toString(),
        "projectYear" to LocalDate.now().year.toString()
    ))
}

// build-logic is its own build, so nothing reaches its `check` unless asked; this makes `./gradlew build` run its tests.
tasks.check {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}