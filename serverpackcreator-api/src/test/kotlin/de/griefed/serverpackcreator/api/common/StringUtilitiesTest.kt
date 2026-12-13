package de.griefed.serverpackcreator.api.common

import de.griefed.serverpackcreator.api.utilities.common.StringUtilities
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

class StringUtilitiesTest internal constructor() {
    /** What a file name may not hold. */
    private val fileNameCharacters =
        listOf("/", "<", ">", ":", "\"", "\\", "|", "?", "*", "#", "%", "&", "{", "}", "$", "!", "@", "+") +
                listOf("`", "´", "=")

    /** What a path declaration may not hold. */
    private val pathCharacters =
        listOf("<", ">", ":", "\"", "|", "?", "*", "#", "%", "&", "{", "}", "$", "!", "@", "`", "´", "=")

    @Test
    fun buildStringTest() {
        val args: List<String> = listOf("config", "mods", "scripts", "seeds", "defaultconfigs")
        val result: String = StringUtilities.buildString(args.toString())
        Assertions.assertEquals(args.toString(), "[%s]".format(result))
    }

    /**
     * A path free of forbidden characters is considered valid.
     */
    @Suppress("DEPRECATION")
    @Test
    fun checkForInvalidPathCharactersAcceptsCleanPath() {
        Assertions.assertTrue(StringUtilities.checkForInvalidPathCharacters("some/clean/path"))
        Assertions.assertTrue(StringUtilities.checkForInvalidPathCharacters(""))
    }

    /**
     * The presence of even a single forbidden character makes a path invalid. (Regression test for
     * the former OR-of-negations logic, which only flagged a path that contained *every* forbidden
     * character at once.)
     */
    @Suppress("DEPRECATION")
    @Test
    fun checkForInvalidPathCharactersRejectsAnySingleForbiddenCharacter() {
        for (forbidden in listOf("<", ">", ":", "\"", "|", "?", "*", "#", "%", "&", "{", "}", "$", "!", "@", "`", "´", "=")) {
            Assertions.assertFalse(
                StringUtilities.checkForInvalidPathCharacters("path${forbidden}name"),
                "A path containing '$forbidden' must be rejected"
            )
        }
    }

    /** Each character a file name may not hold is found on its own. */
    @Test
    fun containsIllegalCharactersFindsEachOne() {
        for (illegal in fileNameCharacters) {
            Assertions.assertTrue(StringUtilities.containsIllegalCharacters("name${illegal}part"), "'$illegal'")
        }
    }

    /** A clean file name, and the empty one, hold none. */
    @Test
    fun containsIllegalCharactersFindsNoneInACleanName() {
        Assertions.assertFalse(StringUtilities.containsIllegalCharacters("server-pack_1.20.1"))
        Assertions.assertFalse(StringUtilities.containsIllegalCharacters(""))
    }

    /** Each character a path declaration may not hold is found on its own. */
    @Test
    fun containsInvalidPathCharactersFindsEachOne() {
        for (invalid in pathCharacters) {
            Assertions.assertTrue(StringUtilities.containsInvalidPathCharacters("path${invalid}name"), "'$invalid'")
        }
    }

    /** A clean path, separators included, and the empty one, hold none. */
    @Test
    fun containsInvalidPathCharactersFindsNoneInACleanPath() {
        Assertions.assertFalse(StringUtilities.containsInvalidPathCharacters("some/clean/path"))
        Assertions.assertFalse(StringUtilities.containsInvalidPathCharacters(""))
    }

    /** The deprecated file-name predicate answers the opposite of [StringUtilities.containsIllegalCharacters]. */
    @Suppress("DEPRECATION")
    @Test
    fun checkForIllegalCharactersAcceptsACleanNameAndRejectsEachIllegalOne() {
        Assertions.assertTrue(StringUtilities.checkForIllegalCharacters("server-pack_1.20.1"))
        Assertions.assertTrue(StringUtilities.checkForIllegalCharacters(""))
        for (illegal in fileNameCharacters) {
            Assertions.assertFalse(StringUtilities.checkForIllegalCharacters("name${illegal}part"), "'$illegal'")
        }
    }

    /** A `+` and a `\` are legal in a path declaration but not in a file name; the deprecated predicates agree. */
    @Suppress("DEPRECATION")
    @Test
    fun plusAndBackslashAreLegalInAPathButNotInAFileName() {
        for (separator in listOf("+", "\\")) {
            val text = "name${separator}part"
            Assertions.assertTrue(StringUtilities.containsIllegalCharacters(text), "file name '$separator'")
            Assertions.assertFalse(StringUtilities.containsInvalidPathCharacters(text), "path '$separator'")
            Assertions.assertFalse(StringUtilities.checkForIllegalCharacters(text), "file name '$separator'")
            Assertions.assertTrue(StringUtilities.checkForInvalidPathCharacters(text), "path '$separator'")
        }
    }
}
