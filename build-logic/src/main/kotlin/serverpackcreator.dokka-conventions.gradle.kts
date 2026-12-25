import org.jetbrains.dokka.gradle.engine.parameters.VisibilityModifier

plugins {
    id("org.jetbrains.dokka")
    id("org.jetbrains.dokka-javadoc")
}

// The one Java version, from `gradle/libs.versions.toml`; see `JavaVersion` for why it is read
// this way rather than through the type-safe `libs` accessor.
val javaVersion: String = de.griefed.common.gradle.JavaVersion.of(project)

// `dokkaSourceSets.includes` below names `module.md` as a FILE, which Dokka opens unconditionally, so a
// module applying this plugin without one cannot run any Dokka task at all. The normal loop does not
// notice: only `-api` has `build { finalizedBy(dokkaGeneratePublicationJavadoc) }`, so `./gradlew build`
// exercises no other module's Dokka, and a missing module.md surfaces first in whatever release job runs
// Dokka across every project. Asserting it at configuration time fails the next `./gradlew` anybody runs,
// in the module that is actually missing the file.
require(projectDir.resolve("module.md").exists()) {
    "${project.path} applies serverpackcreator.dokka-conventions but has no module.md. Dokka includes " +
        "${projectDir.resolve("module.md")} in every source set, so every Dokka task in this module " +
        "would fail. Add the file -- the other modules' module.md files show the expected shape " +
        "(`# Module <name>` followed by one `# Package <fqn>` section per package)."
}


dokka {
    moduleName = "ServerPackCreator"
    // Both publications fail on a Dokka warning: every module documents cleanly, so a new warning (an
    // unresolvable KDoc link, a missing classpath entry) is a regression, and -api's Javadoc is published.
    dokkaPublications.javadoc {
        failOnWarning.set(true)
        // Beside the HTML publication, never inside it: the HTML task empties `build/dokka` before it
        // writes, and `dokkaJavadocJar` packs this directory whole.
        outputDirectory.set(layout.buildDirectory.dir("dokka-javadoc"))
    }
    dokkaPublications.html {
        suppressInheritedMembers.set(true)
        failOnWarning.set(true)
        outputDirectory.set(layout.buildDirectory.asFile.get().resolve("dokka"))
        includes.from("README.md")
    }

    dokkaSourceSets {
        configureEach {
            //includes.from("README.md")
            sourceLink {
                localDirectory.set(file("src/main/kotlin"))
                remoteUrl("https://git.griefed.de/Griefed/ServerPackCreator")
                remoteLineSuffix.set("#L")
            }
            documentedVisibilities.set(
                setOf(
                    VisibilityModifier.Public,
                    VisibilityModifier.Protected,
                    VisibilityModifier.Package
                )
            )
            skipDeprecated.set(false)
            // False, because the documentation policy in the root CLAUDE.md asks for a doc
            // comment only where a reader could not infer the same thing from the code. This flag
            // warns for every undocumented public, protected or package-visible declaration, so
            // leaving it on would contradict that policy on every accessor deliberately left bare.
            reportUndocumented.set(false)
            skipEmptyPackages.set(true)
            jdkVersion.set(javaVersion.toInt())
            // Generated sources (e.g. the i18n4k `Translations` object) carry no hand-written
            // KDoc, so documenting them is neither possible nor meaningful — exclude them to keep
            // the published docs focused on first-party code.
            // `suppressGeneratedFiles` alone does not catch the i18n4k output under
            // `build/generated`, so we additionally suppress that directory by path.
            suppressGeneratedFiles.set(true)
            suppressedFiles.from(layout.buildDirectory.dir("generated"))
            // Library superclasses we extend (i18n4k's MessageBundle, tipoftheday's BasicTipOfTheDayUI) have
            // members typed with their runtime-only dependencies, which the compile classpath lacks.
            classpath.from(configurations.named("runtimeClasspath"))
            includes.from(
                projectDir.resolve("module.md")
            )
        }
    }
}

// BOTH publications read `build/generated` — `suppressedFiles` above points at it — so both must
// declare the Java compilations that also write there, or Gradle fails the build with
// "uses this output of task ':…:compileJava' without declaring an explicit or implicit dependency".
// Keep the two in step. A gap here stays invisible, because `build` runs only the Javadoc publication
// (via `finalizedBy` in -api) and so never puts the HTML one in a graph with the compile tasks.
// Dokka's generator asks for an older Jackson than the catalog's. `dokkaPlugin` is the declarable root of both
// generator classpaths, and a platform adds constraints without adding a plugin.
dependencies.addProvider<MinimalExternalModuleDependency, ExternalModuleDependency>(
    "dokkaPlugin",
    dependencies.platform(
        extensions.getByType<VersionCatalogsExtension>().named("libs").findLibrary("jacksonBom").get()
    )
) {
    because("GHSA-p6pp-m3f8-5c89, GHSA-7hhh-6rmp-j9qf, GHSA-cxp5-3px4-pw24, GHSA-wv8q-qhhj-9h54")
}

listOf(tasks.dokkaGeneratePublicationJavadoc, tasks.dokkaGeneratePublicationHtml).forEach { publication ->
    publication.configure {
        dependsOn(tasks.named("compileJava"), tasks.named("compileTestJava"))
    }
}

tasks.register<Jar>("dokkaJavadocJar") {
    dependsOn(tasks.dokkaGeneratePublicationJavadoc)
    archiveClassifier.set("javadoc")
    // The Javadoc publication alone. The HTML reference ships on its own: the release's `-dokka-html.zip`
    // and the website.
    from(tasks.dokkaGeneratePublicationJavadoc.flatMap { it.outputDirectory })
}

// The javadoc jar a publication ships is Dokka's, not Gradle's stock one -- `publishing-conventions`
// deliberately does not call `withJavadocJar()`, so the two cannot collide on the `javadoc`
// classifier. The wiring lives HERE rather than there because this is the
// plugin that owns `dokkaJavadocJar`: `publishing-conventions` is applied first, so a
// `tasks.named("dokkaJavadocJar")` over there would resolve a task that does not exist yet.
// `withType(...).configureEach` is lazy, so the order the two plugins are applied in does not matter.
plugins.withId("maven-publish") {
    extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().configureEach {
            artifact(tasks.named("dokkaJavadocJar"))
        }
    }
}
