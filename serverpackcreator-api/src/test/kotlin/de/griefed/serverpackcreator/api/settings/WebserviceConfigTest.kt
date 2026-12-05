package de.griefed.serverpackcreator.api.settings

import de.griefed.serverpackcreator.api.PropertyStore
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * Tests for [WebserviceConfig], the web-service settings-group. Pins the MongoDB-URI migration- and
 * normalization-behavior and the schedule-properties' pass-through to the property-store.
 */
internal class WebserviceConfigTest {

    /**
     * Pins that a non-MongoDB database-URI (legacy SQLite/PostgreSQL or empty) is migrated to
     * the fallback-URI when read.
     */
    @Test
    fun databaseUriMigratesLegacyValuesOnRead() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.LEGACY_DATABASE_URI_KEY, "jdbc:sqlite:serverpackcreator.db")
        Assertions.assertEquals(WebserviceConfig.FALLBACK_DATABASE_URI, webserviceConfig.databaseUri)
        // Written under the live key, not the one it was read from: Spring Boot 4 does not bind the legacy
        // key at all, so leaving the result there would leave it unbound.
        Assertions.assertEquals(
            WebserviceConfig.FALLBACK_DATABASE_URI,
            store.properties.getProperty(WebserviceConfig.DATABASE_URI_KEY)
        )
    }

    /**
     * Pins that a valid MongoDB-URI is returned unchanged.
     */
    @Test
    fun databaseUriKeepsValidMongoValues() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.DATABASE_URI_KEY, "mongodb://user:pass@somehost:27017/spcdb")
        Assertions.assertEquals("mongodb://user:pass@somehost:27017/spcdb", webserviceConfig.databaseUri)
    }

    /**
     * Pins that setting a database-URI without the mongodb://-scheme gets the scheme prefixed.
     */
    @Test
    fun databaseUriSetterPrefixesMissingScheme() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        webserviceConfig.databaseUri = "user:pass@somehost:27017/spcdb"
        Assertions.assertEquals(
            "mongodb://user:pass@somehost:27017/spcdb",
            store.properties.getProperty(WebserviceConfig.DATABASE_URI_KEY)
        )
        webserviceConfig.databaseUri = "mongodb://user:pass@otherhost:27017/spcdb"
        Assertions.assertEquals(
            "mongodb://user:pass@otherhost:27017/spcdb",
            store.properties.getProperty(WebserviceConfig.DATABASE_URI_KEY)
        )
    }

    /**
     * Pins that the three webservice-schedules read and write through the property-store.
     */
    @Test
    fun schedulesPassThroughToStore() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        webserviceConfig.cleanupSchedule = "0 0 1 * * *"
        webserviceConfig.versionSchedule = "0 0 2 * * *"
        webserviceConfig.databaseCleanupSchedule = "0 0 3 * * *"
        Assertions.assertEquals("0 0 1 * * *", webserviceConfig.cleanupSchedule)
        Assertions.assertEquals("0 0 2 * * *", webserviceConfig.versionSchedule)
        Assertions.assertEquals("0 0 3 * * *", webserviceConfig.databaseCleanupSchedule)
        Assertions.assertEquals(
            "0 0 1 * * *",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.schedules.database.cleanup")
        )
        Assertions.assertEquals(
            "0 0 2 * * *",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.schedules.versions.refresh")
        )
        Assertions.assertEquals(
            "0 0 3 * * *",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.schedules.files.cleanup")
        )
    }

    /**
     * Pins the reset's two settings: off and at midnight when absent, and read and written through the property-store
     * under the keys Spring resolves.
     */
    @Test
    fun theResetIsOffAndAtMidnightUntilConfigured() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        Assertions.assertFalse(webserviceConfig.resetEnabled)
        Assertions.assertEquals("0 0 0 * * *", webserviceConfig.resetSchedule)

        webserviceConfig.resetEnabled = true
        webserviceConfig.resetSchedule = "0 30 4 * * *"

        Assertions.assertTrue(webserviceConfig.resetEnabled)
        Assertions.assertEquals("0 30 4 * * *", webserviceConfig.resetSchedule)
        Assertions.assertEquals(
            "true", store.properties.getProperty("de.griefed.serverpackcreator.spring.reset.enabled")
        )
        Assertions.assertEquals(
            "0 30 4 * * *", store.properties.getProperty("de.griefed.serverpackcreator.spring.schedules.reset")
        )
    }

    /**
     * Only `true` switches the reset on: a typo must leave a feature that deletes everything off, not on.
     */
    @Test
    fun anythingButTrueLeavesTheResetOff() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        for (value in listOf("yes", "1", "enabled", "")) {
            store.define(WebserviceConfig.RESET_ENABLED_KEY, value)
            Assertions.assertFalse(webserviceConfig.resetEnabled, "'$value' switched the reset on")
        }
    }

    /**
     * Pins the upgrade path: an installation that only has the pre-Spring-Boot-4 key keeps its configured
     * database, and the value is re-written under the live key so Spring actually binds it.
     *
     * This is the mechanism that protects existing users, and it has to be the mechanism rather than the
     * `MigrationManager` step beside it: migrations are skipped entirely on dev, alpha and beta builds.
     */
    @Test
    fun aLegacyKeyIsAdoptedAndRewrittenUnderTheLiveKey() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.LEGACY_DATABASE_URI_KEY, "mongodb://user:pass@legacyhost:27017/spcdb")

        Assertions.assertEquals(
            "mongodb://user:pass@legacyhost:27017/spcdb", webserviceConfig.databaseUri,
            "A configuration written before Spring Boot 4 must still be honoured"
        )
        Assertions.assertEquals(
            "mongodb://user:pass@legacyhost:27017/spcdb",
            store.properties.getProperty(WebserviceConfig.DATABASE_URI_KEY),
            "The adopted value must be re-written under the key Spring Boot actually binds"
        )
    }

    /**
     * Pins that the degenerate `mongodb:` value is rejected rather than passed to the driver.
     *
     * `!startsWith("mongodb")` is not enough, because `mongodb:` satisfies it — and that is exactly what a
     * partially-configured container produces when one `SPC_DATABASE_*` variable is missing. The driver then
     * rejects the URI much later, with a far less obvious message.
     */
    @Test
    fun theDegenerateMongoSchemeIsRejected() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.DATABASE_URI_KEY, "mongodb:")

        Assertions.assertEquals(WebserviceConfig.FALLBACK_DATABASE_URI, webserviceConfig.databaseUri)
    }

    /**
     * Pins that `mongodb+srv://` survives, since the tightened check enumerates schemes rather than
     * prefix-matching. A DNS-seedlist URI is what a hosted Atlas cluster hands out.
     */
    @Test
    fun theSrvSchemeIsAccepted() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.DATABASE_URI_KEY, "mongodb+srv://user:pass@cluster.example.net/spcdb")

        Assertions.assertEquals(
            "mongodb+srv://user:pass@cluster.example.net/spcdb", webserviceConfig.databaseUri
        )
    }

    /**
     * Pins that a fresh installation — nothing configured, so the fallback applies — yields a URI the
     * MongoDB driver will actually accept.
     *
     * `ConnectionString` takes only `mongodb://` or `mongodb+srv://`. The fallback is what every
     * first-time web user starts from, so if it is not itself a valid URI, the very first boot cannot
     * connect and the reason is a constant rather than anything the user did.
     */
    @Test
    fun theFallbackIsItselfAUsableUri() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)

        val uri = webserviceConfig.databaseUri

        Assertions.assertTrue(
            uri.startsWith("mongodb://") || uri.startsWith("mongodb+srv://"),
            "The fallback must be a URI the driver accepts, but it was: $uri"
        )
        Assertions.assertFalse(
            uri.contains("\\"),
            "The fallback must not carry properties-file escaping in its value — `Properties.store` " +
                    "escapes on write, so a backslash here is a literal backslash in the URI: $uri"
        )
    }
}
