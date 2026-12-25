import org.siouan.frontendgradleplugin.infrastructure.gradle.RunNpmTaskType

plugins {
    id("org.siouan.frontend-jdk21")
}


frontend {
    packageJsonDirectory.set(project.layout.projectDirectory.asFile)

    nodeVersion.set("26.14.0")
    nodeInstallDirectory.set(project.layout.projectDirectory.dir("node"))
    // Node 25 and later ship without Corepack, which installPackageManager runs to activate the npm that
    // package.json's `packageManager` names; the plugin installs this version into the Node above first.
    corepackVersion.set("0.36.0")

    assembleScript.set("run build")

    // Without this the plugin SKIPs checkFrontend entirely, so `./gradlew build` compiled and bundled the
    // SPA while never running its test suite — green builds that had not executed a single frontend test.
    // Maps to `npm run test` -> `vitest run` (package.json).
    checkScript.set("run test")

    verboseModeEnabled.set(true)
}

tasks.register("installQuasar", RunNpmTaskType::class) {
    args.set("install -g @quasar/cli")
}

tasks.named("installNode") {
    finalizedBy(tasks.named("installQuasar"))
}

