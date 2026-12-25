package de.griefed.common.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Pins every JDK major that Gradle cannot read from the catalog to the catalog's `java`, whose map is
 * `misc/Java-References.md`. What builds SPC must name exactly that major; what runs SPC must name at least it,
 * because an older runtime meets the jar only as an `UnsupportedClassVersionError` on a user's machine.
 *
 * It also pins that every launcher enables native access, which Java 24+ otherwise warns about (JEP 472): the boot
 * jar's manifest for `java -jar`, the `--enable-native-access` flag where a main class is started instead.
 *
 * Paths resolve against the build-logic project directory, which is Gradle's working directory for this task.
 */
class JavaReferencesTest {

    private val repository = File("..")

    private val nativeAccessFlag = "--enable-native-access=ALL-UNNAMED"

    private val java: Int = majorsIn(read("gradle/libs.versions.toml"), """(?m)^java = "(\d+)"$""", "the catalog")
        .single()

    @Test
    fun `the Gradle daemon runs on the catalog's JDK`() =
        assertSameMajor("gradle/gradle-daemon-jvm.properties", """(?m)^toolchainVersion=(\d+)$""")

    @Test
    fun `the image builder runs the catalog's JDK`() =
        assertSameMajor("docker/Dockerfile", """FROM eclipse-temurin:(\d+)-jdk""")

    @Test
    fun `renovate keeps the image builder below the next major`() {
        val rule = Regex("""(?s)\{[^{}]*"eclipse-temurin"[^{}]*\}""").find(read("renovate.json"))?.value
            ?: fail("renovate.json has no eclipse-temurin rule")
        assertEquals(
            listOf(java + 1),
            majorsIn(rule, """"allowedVersions":\s*"<(\d+)"""", "renovate.json"),
            "renovate.json must hold eclipse-temurin below the major after the catalog's `java`"
        )
    }

    @Test
    fun `every CI job sets up the catalog's JDK`() {
        val githubWorkflows = File(repository, ".github/workflows").listFiles().orEmpty()
            .filter { it.extension == "yml" && it.readText().contains("actions/setup-java") }
            .map { ".github/workflows/${it.name}" }
        assertTrue(githubWorkflows.isNotEmpty(), "no GitHub workflow sets up a JDK; update this guard")
        for (path in listOf(".forgejo/actions/setup-build/action.yml") + githubWorkflows) {
            assertSameMajor(path, """java-version: '(\d+)'""")
            assertSameMajor(path, """name: Set up JDK (\d+)""")
        }
    }

    @Test
    fun `Qodana analyses with the catalog's JDK`() = assertSameMajor("qodana.yaml", """projectJDK: "(\d+)"""")

    @Test
    fun `the installers refuse a JDK older than the catalog's`() =
        assertSameMajor("spc.install4j", """javaMinVersion="(\d+)"""")

    @Test
    fun `the image runs at least the catalog's JDK`() =
        assertAtLeastMajor("docker/Dockerfile", """openjdk-(\d+)-jdk-headless""")

    @Test
    fun `the installers bundle at least the catalog's JDK`() =
        assertAtLeastMajor("spc.install4j", """<jreBundles [^>]*release="(\d+)/jdk-""")

    @Test
    fun `the AppImage bundles at least the catalog's JDK`() {
        assertAtLeastMajor("misc/build-appimage.sh", """(?m)^JDK_VERSION="(\d+)"""")
        assertAtLeastMajor("misc/build-appimage.sh", """(?m)^JDK_RELEASE="jdk-(\d+)""")
    }

    @Test
    fun `the grinder host is told to install at least the catalog's JDK`() {
        assertAtLeastMajor("serverpackcreator-grinder/deploy/install-grinder.sh", """(?:openjdk|temurin)-(\d+)-jdk""")
        assertAtLeastMajor("serverpackcreator-grinder/deploy/spc-grinder.service", """temurin-(\d+)-jdk""")
    }

    @Test
    fun `the documented container command runs at least the catalog's JDK`() =
        assertAtLeastMajor("README.md", """eclipse-temurin:(\d+)-jre""")

    @Test
    fun `the IDE's fat-jar run configuration runs at least the catalog's JDK`() =
        assertAtLeastMajor(".run/Debug Fat Jar.run.xml", """"ALTERNATIVE_JRE_PATH" value="temurin-(\d+)""")

    @Test
    fun `the boot jar's manifest enables native access`() = assertMatches(
        "serverpackcreator-app/build.gradle.kts", """attributes\("Enable-Native-Access" to "ALL-UNNAMED"\)"""
    )

    @Test
    fun `bootRun enables native access`() = assertMatches(
        "serverpackcreator-app/build.gradle.kts", """(?s)tasks\.bootRun \{[^}]*"$nativeAccessFlag""""
    )

    @Test
    fun `every install4j launcher enables native access`() {
        val launchers = Regex("""<java [^>]*>""").findAll(read("spc.install4j")).map { it.value }.toList()
        assertTrue(launchers.isNotEmpty(), "spc.install4j declares no <java> launcher; update this guard")
        launchers.forEach { assertTrue(it.contains(nativeAccessFlag), "an install4j launcher lacks $nativeAccessFlag: $it") }
    }

    @Test
    fun `the Windows app image enables native access`() = assertMatches("misc/build-winimage.ps1", nativeAccessFlag)

    @Test
    fun `the AppImage enables native access`() = assertMatches("misc/build-appimage.sh", """(?m)^APP_ARGS="$nativeAccessFlag """)

    @Test
    fun `the image's service enables native access`() =
        assertMatches("docker/root/etc/s6-overlay/s6-rc.d/svc-spc/run", nativeAccessFlag)

    @Test
    fun `the grinder's start script enables native access`() = assertMatches(
        "serverpackcreator-grinder/build.gradle.kts", """applicationDefaultJvmArgs = listOf\("$nativeAccessFlag"\)"""
    )

    @Test
    fun `every test JVM enables native access`() = assertMatches(
        "build-logic/src/main/kotlin/serverpackcreator.java-conventions.gradle.kts", """jvmArgs\([^)]*"$nativeAccessFlag""""
    )

    private fun read(path: String): String {
        val file = File(repository, path)
        assertTrue(file.isFile, "expected $path at ${file.absolutePath}")
        return file.readText()
    }

    /** Every major [pattern] captures in [text]. Capturing none fails, so a reference that changed shape cannot pass. */
    private fun majorsIn(text: String, pattern: String, where: String): List<Int> =
        Regex(pattern).findAll(text).map { it.groupValues[1].toInt() }.toList()
            .also { assertTrue(it.isNotEmpty(), "found no JDK reference matching `$pattern` in $where") }

    private fun assertSameMajor(path: String, pattern: String) = majorsIn(read(path), pattern, path).forEach {
        assertEquals(java, it, "$path names Java $it where `$pattern` must name the catalog's `java`")
    }

    private fun assertAtLeastMajor(path: String, pattern: String) = majorsIn(read(path), pattern, path).forEach {
        assertTrue(it >= java, "$path names Java $it where `$pattern` must name at least the catalog's `java` ($java)")
    }

    /** Fails unless [pattern] occurs in [path], so a launcher that lost its flag, or a file that changed shape, is caught. */
    private fun assertMatches(path: String, pattern: String) =
        assertTrue(Regex(pattern).containsMatchIn(read(path)), "$path no longer matches `$pattern`")
}
