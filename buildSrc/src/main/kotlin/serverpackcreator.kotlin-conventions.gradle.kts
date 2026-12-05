@file:Suppress("UnstableApiUsage")

import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("serverpackcreator.java-conventions")
    kotlin("jvm")
    // Coverage reporting for every Kotlin module: koverHtmlReport / koverXmlReport.
    id("org.jetbrains.kotlinx.kover")
}


dependencies {
    testImplementation(kotlin("test"))
}

// The Kotlin Gradle plugin resolves a BouncyCastle of its own (`kotlinBouncyCastleConfiguration`, in a module that
// signs its publication) older than the advisories' fix. The catalog's version replaces every module of it.
val bouncyCastle: String = extensions.getByType<VersionCatalogsExtension>().named("libs")
    .findVersion("bouncycastle").get().requiredVersion
val bouncyCastleConfiguration = "kotlinBouncyCastleConfiguration"
configurations.matching { it.name == bouncyCastleConfiguration }.configureEach {
    for (module in listOf("bcprov", "bcpg", "bcpkix", "bcutil")) {
        project.dependencies.constraints.add(name, "org.bouncycastle:$module-jdk18on:$bouncyCastle") {
            because("GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26")
        }
    }
}

// A matcher on a name constrains nothing, silently, once the Kotlin plugin renames the configuration, and the
// vulnerable copy then ships unnoticed. Where the publication is signed the configuration exists, so it must
// carry the catalog's version of every module.
pluginManager.withPlugin("signing") {
    afterEvaluate {
        val constrained = configurations.findByName(bouncyCastleConfiguration)?.dependencyConstraints
            ?.filter { it.group == "org.bouncycastle" && it.version == bouncyCastle }?.map { it.name }.orEmpty()
        check(constrained.size == 4) {
            "The Kotlin plugin's $bouncyCastleConfiguration holds the catalog's BouncyCastle $bouncyCastle for " +
                    "$constrained only, so its advisories are no longer fixed here; see serverpackcreator.kotlin-conventions."
        }
    }
}

// The one Java version, from `gradle/libs.versions.toml`; see `JavaVersion` for why it is read
// this way rather than through the type-safe `libs` accessor.
val javaVersion: String = de.griefed.common.gradle.JavaVersion.of(project)

// One block for main and test compilation; they only ever held identical settings. The JVM target IS
// repeated here rather than inherited from java-conventions' toolchain — the comment that used to sit
// here said otherwise while the next line contradicted it — but both now read the same catalog entry,
// so there is one value and two uses of it rather than two values.
tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget(javaVersion)
    }
}

