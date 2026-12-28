package de.griefed.serverpackcreator.api.common

import de.griefed.serverpackcreator.api.utilities.common.FileUtilities
import de.griefed.serverpackcreator.api.utilities.common.deleteQuietly
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import java.io.File
import java.io.IOException

class FileUtilitiesTest internal constructor() {

    @Test
    fun unzipArchiveTest() {
        val modpackDir = "src/test/resources/curseforge_tests"
        val zipFile = "src/test/resources/curseforge_tests/modpack.zip"
        FileUtilities.unzipArchive(zipFile, modpackDir)
        Assertions.assertTrue(
            File("src/test/resources/curseforge_tests/manifest.json").exists()
        )
        Assertions.assertTrue(
            File("src/test/resources/curseforge_tests/modlist.html").exists()
        )
        Assertions.assertTrue(
            File("src/test/resources/curseforge_tests/overrides").isDirectory
        )
        File("src/test/resources/curseforge_tests/manifest.json").deleteQuietly()
        File("src/test/resources/curseforge_tests/modlist.html").deleteQuietly()
        File("src/test/resources/curseforge_tests/overrides").deleteQuietly()
    }

    @Test
    @Throws(IOException::class)
    fun replaceFileTest() {
        val source = File("source.file")
        val destination = File("destination.file")
        source.createNewFile()
        destination.createNewFile()
        FileUtilities.replaceFile(source, destination)
        Assertions.assertFalse(source.exists())
        Assertions.assertTrue(destination.exists())
        destination.deleteQuietly()
    }

    /**
     * Pins that `unzipArchive` declares the `IOException` it throws to Java.
     *
     * Kotlin propagates a failed extraction either way. Without the declaration a Java caller is not told that
     * extracting can fail, and cannot catch `IOException` around the call without catching `Exception`, because
     * javac rejects a catch of a checked exception nothing in the block declares.
     *
     * Asserted through reflection, because the compiled signature is what a Java caller compiles against.
     */
    @Test
    fun unzipArchiveDeclaresTheIOExceptionItThrowsToJavaCallers() {
        val method = FileUtilities.Companion::class.java
            .getMethod("unzipArchive", String::class.java, String::class.java)

        Assertions.assertArrayEquals(
            arrayOf<Class<*>>(IOException::class.java), method.exceptionTypes,
            "unzipArchive declares ${method.exceptionTypes.map { it.simpleName }} to Java"
        )
    }
}
