plugins {
    // An included build evaluates its settings on its own, before the root build has put the resolver on any
    // classpath, so it names the version itself; keep it equal to the root `settings.gradle.kts`'s.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "build-logic"

// A separate build: it inherits neither the root's repositories nor its version catalog, so it declares the first and
// points at the same catalog file. Deliberately NOT mavenLocal(): a stale artifact in ~/.m2 would shadow the real one.
dependencyResolutionManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
