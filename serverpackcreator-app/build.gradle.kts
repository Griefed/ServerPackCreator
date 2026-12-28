
plugins {
    id("serverpackcreator.dokka-conventions")
    id("org.springframework.boot") apply false
    id("serverpackcreator.application-conventions")
}

// Boot's BOM arrives as a Gradle `platform()` from `serverpackcreator.spring-conventions`; there is
// deliberately no `dependencyManagement { imports { mavenBom(...) } }` here and no
// `ext["<name>.version"]` overrides. See the comment in that convention plugin — the short version is
// that the BOM must constrain, not force, or it silently reverts this module's half of every version
// bump in `gradle/libs.versions.toml`.

configurations {
    all {
        // Exclude logging from dependencies because we already have logging set up
        exclude(group = "org.springframework.boot", module = "spring-boot-starter-logging")
        exclude(group = "org.slf4j", module = "slf4j-log4j12")
    }
    compileOnly {
        extendsFrom(configurations.annotationProcessor.get())
    }
}

dependencies {
    api(project(":serverpackcreator-api"))
    // Clientside-mod verification engine (platforms, metadata/boot signals, list editing). The CLI
    // verbs in this module are thin wrappers over it.
    api(project(":serverpackcreator-clientside"))
    api(libs.kotlinReflect)
    api(libs.commonsIo)
    api(libs.cronUtils)
    api(libs.jacksonModuleKotlin)
    compileOnly(libs.install4jRuntime)


    //CLI
    api(libs.picocli)

    //GUI
    api(libs.kotlinxCoroutinesSwing)
    api(libs.flatlaf)
    api(libs.flatlafExtras)
    api(libs.flatlafIntellijThemes)
    api(libs.flatlafFontsJetbrainsMono)
    api(libs.flatlafFontsInter)
    api(libs.flatlafFontsRoboto)
    api(libs.flatlafFontsRobotoMono)
    api(libs.miglayoutSwing)
    api(libs.svgSalamander)
    api(libs.balloontip)
    api(libs.tipoftheday)

    //WEB
    api(libs.springBootStarterWeb)
    api(libs.springBootStarterLog4j2)
    api(libs.springBootStarterDataMongodb)
    // Boot's Jackson 3 mapper finds it on the classpath and learns Kotlin's nullability from it, which is where
    // springdoc takes the API description's `required` lists from. ResponseShapesTest pins that no response moved.
    runtimeOnly(libs.jackson3ModuleKotlin)
    testImplementation(libs.springBootStarterTest) {
        exclude(group = "org.junit.vintage", module = "junit-vintage-engine")
        exclude(group = "org.mockito", module = "mockito-core")
    }

    testImplementation(libs.kotlinTestJunit5)
    testRuntimeOnly(libs.junitPlatformLauncher)

    // A real mongod, started in-process for the tests that need one. No Docker: Docker's own MongoDB
    // images refuse to start on Linux kernels 6.19+ (SERVER-121912), which is what made a containerised
    // database unusable here in the first place.
    testImplementation(libs.flapdoodleEmbedMongoSpring4x)
    testImplementation(libs.springmockk)
    // springmockk pulls an older mockk transitively. Declaring the catalog's version explicitly out-ranks
    // it, so this module tests against the same mockk as -api instead of quietly running a different one.
    // Without it the two drift on every mockk bump.
    testImplementation(libs.mockk)
    developmentOnly(libs.springBootDevtools)
    // Regenerates serverpackcreator-help/Writerside/api-docs.yaml from the live controllers:
    //   SPC_PREFERENCES_NODE=ServerPackCreator-api-docs ./gradlew :serverpackcreator-app:bootRun --args="-web --home <dir> --springdoc.paths-to-exclude=/error"
    //   curl localhost:8080/v3/api-docs.yaml > serverpackcreator-help/Writerside/api-docs.yaml
    // `--home` stores <dir> as the home in the Preferences node, and without SPC_PREFERENCES_NODE that is the node every
    // ServerPackCreator installation on this machine reads its home from, which the run would point at <dir>.
    // `/error` is the container's error forward (ErrorRedirect), not part of the API, and springdoc lists it unless
    // excluded. Then put back the file's hand-written `info` block, which says why it exists.
    // developmentOnly on purpose — swagger-ui has no business in the shipped jar. Note springdoc 2.x
    // targets Spring Boot 3 and cannot resolve against Boot 4.
    developmentOnly(libs.springdocOpenapiStarterWebmvcUi)
    // The annotations `PagedList` declares the list routes' headers and 400s with. compileOnly keeps them out of the
    // shipped jar: the JVM skips an annotation whose class is absent at runtime, and springdoc brings them when it runs.
    compileOnly(libs.swaggerAnnotations)
}

springBoot {
    mainClass.set("de.griefed.serverpackcreator.app.ServerPackCreatorKt")
}

tasks.clean {
    doFirst {
        delete {
            fileTree("tests") {
                exclude(".gitkeep")
            }
        }
    }
}

tasks.processResources {
    dependsOn(":copyLicenseReport")

    // The notice is GENERATED, not committed, so nothing on disk vouches for it any more -- and the
    // task that produces it cannot report its own absence. A Gradle `Copy` with an empty source set
    // is skipped as NO-SOURCE, and a skipped task runs none of its actions, so neither a `doLast` nor
    // a declared `inputs.file` inside `copyLicenseReport` can fail the build; both were tried against
    // a deleted source and both still reported BUILD SUCCESSFUL. The check therefore lives here,
    // where the file is consumed and where the task always runs, and it is the last thing standing
    // between a silent NO-SOURCE and a release whose About dialog says "Could not read resource".
    //
    // The file and its display path are resolved here, at configuration time, so the action closes over a
    // File and a String only: reading `rootDir` inside it captures the Project, which the configuration
    // cache cannot serialize.
    val notice = layout.projectDirectory.file("src/main/resources/de/griefed/resources/gui/LICENSE-AGREEMENT").asFile
    val noticePath = notice.relativeTo(rootDir).path
    doFirst {
        check(notice.isFile && notice.length() > 0) {
            "The third-party licence notice is missing or empty at $noticePath. " +
                "It is generated by :generateLicenseReport and copied by :copyLicenseReport; a Copy " +
                "with no source silently succeeds, so run `./gradlew :generateLicenseReport` and " +
                "check that licenses/LICENSE-AGREEMENT was written."
        }
    }
}

tasks.bootJar {
    dependsOn(":serverpackcreator-api:processTestResources")
    // FlatLaf and JLine load native libraries, which Java 24+ warns about (JEP 472) unless native access is
    // enabled. The attribute enables it for every `java -jar` launch; launchers that start a main class
    // pass `--enable-native-access=ALL-UNNAMED` instead (install4j, jpackage, bootRun).
    manifest {
        attributes("Enable-Native-Access" to "ALL-UNNAMED")
    }
}

tasks.bootRun {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.build {
    dependsOn(":generateLicenseReport")
    // This module bundles the license report and the built SPA, so both have to be finished first.
    // Declared here, by task PATH, rather than from the root reaching in with
    // `project("serverpackcreator-app").tasks.build.get()`: a string path is resolved lazily, whereas
    // reaching into another project's task container forces it to be evaluated, which is what used to
    // require evaluationDependsOnChildren() in the root build.
    mustRunAfter(":generateLicenseReport", ":serverpackcreator-web-frontend:build")
    finalizedBy(tasks.dokkaJavadocJar)
}

tasks.test {
    dependsOn(":serverpackcreator-api:processTestResources")
    // Jakarta/JBoss logging has to be the manager before the first log call; this is the only
    // module-specific thing `test` needs. `useJUnitPlatform()` and the test-home preparation come from
    // `java-conventions`, which this module reaches via application-conventions -> kotlin-conventions,
    // and re-declaring them here only created a second copy of TestHome.prepare's mkdirs-and-.gitkeep
    // to drift out of step with it.
    systemProperty("java.util.logging.manager","org.jboss.logmanager.LogManager")
    // MongoVersionAlignmentTest reads these; without the declaration an edit to them leaves it UP-TO-DATE.
    inputs.file(rootProject.file("docker/docker-compose.yml"))
    inputs.file(rootProject.file("docker/docker-compose-dev.yml"))
    inputs.file(rootProject.file("README.md"))
    // ShippedSpringPropertiesTest reads the Docker defaults the same way.
    inputs.file(rootProject.file("docker/root/defaults/serverpackcreator.properties"))
}
