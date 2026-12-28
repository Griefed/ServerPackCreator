package de.griefed.serverpackcreator.api.settings

import de.griefed.serverpackcreator.api.PropertyStore
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.Logger
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Collections

/**
 * Tests for [WebserviceConfig], the web-service settings-group. Pins the MongoDB-URI migration- and
 * normalization-behavior and the schedule-properties' pass-through to the property-store.
 */
internal class WebserviceConfigTest {

    private val logger = LogManager.getLogger(WebserviceConfig::class.java) as Logger
    private val warnings: MutableList<LogEvent> = Collections.synchronizedList(mutableListOf())
    private val appender = object : AbstractAppender("webserviceConfigTest", null, null, true, Property.EMPTY_ARRAY) {
        override fun append(event: LogEvent) {
            if (event.level == Level.WARN) {
                warnings.add(event.toImmutable())
            }
        }
    }

    @BeforeEach
    fun attach() {
        appender.start()
        logger.addAppender(appender)
    }

    @AfterEach
    fun detach() {
        logger.removeAppender(appender)
        appender.stop()
    }

    private fun assertOneWarningNaming(key: String, value: String) {
        Assertions.assertEquals(1, warnings.size, "'$value' should be reported once, got: ${warnings.map { it.message.formattedMessage }}")
        Assertions.assertTrue(
            warnings.single().message.formattedMessage.contains(key),
            "the warning about '$value' does not name the key to fix: ${warnings.single().message.formattedMessage}"
        )
    }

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

    /**
     * Pins the upload limit's two settings: on at five uploads per hour when absent, and read and written through the
     * property-store under the keys Spring resolves.
     */
    @Test
    fun theUploadLimitIsOnAtFivePerHourUntilConfigured() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        Assertions.assertTrue(webserviceConfig.uploadLimitEnabled)
        Assertions.assertEquals(5, webserviceConfig.uploadLimitHourly)

        webserviceConfig.uploadLimitEnabled = false
        webserviceConfig.uploadLimitHourly = 12

        Assertions.assertFalse(webserviceConfig.uploadLimitEnabled)
        Assertions.assertEquals(12, webserviceConfig.uploadLimitHourly)
        Assertions.assertEquals(
            "false",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled")
        )
        Assertions.assertEquals(
            "12",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.upload-ip-restriction.hourly-limit")
        )
        Assertions.assertTrue(warnings.isEmpty(), "valid values were reported: ${warnings.map { it.message.formattedMessage }}")
    }

    /**
     * Only `false` switches the upload limit off: a typo must leave a security control on, and say so.
     */
    @Test
    fun onlyFalseSwitchesTheUploadLimitOff() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        for (value in listOf("false", "FALSE", " false ")) {
            store.define(WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY, value)
            Assertions.assertFalse(webserviceConfig.uploadLimitEnabled, "'$value' left the upload limit on")
        }
        for (value in listOf("true", "TRUE")) {
            store.define(WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY, value)
            Assertions.assertTrue(webserviceConfig.uploadLimitEnabled, "'$value' switched the upload limit off")
        }
        Assertions.assertTrue(warnings.isEmpty(), "valid values were reported: ${warnings.map { it.message.formattedMessage }}")

        for (value in listOf("ture", "no", "0", "off")) {
            warnings.clear()
            store.define(WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY, value)
            Assertions.assertTrue(webserviceConfig.uploadLimitEnabled, "'$value' switched the upload limit off")
            assertOneWarningNaming(WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY, value)
        }
    }

    /**
     * An hourly limit that is not a whole number of at least one falls back to five uploads per hour and is reported.
     */
    @Test
    fun anHourlyLimitThatIsNotAWholeNumberOfAtLeastOneFallsBackToFiveAndIsReported() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        for (value in listOf("0", "-3", "abc", "5.5", "NaN", "99999999999")) {
            warnings.clear()
            store.define(WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY, value)
            Assertions.assertEquals(5, webserviceConfig.uploadLimitHourly, "'$value'")
            assertOneWarningNaming(WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY, value)
        }
    }

    /**
     * A valid hourly limit is used as it is, surrounding whitespace aside, and reported nowhere.
     */
    @Test
    fun aValidHourlyLimitIsUsedAsItIs() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        for ((value, expected) in listOf("1" to 1, "12" to 12, " 30 " to 30)) {
            store.define(WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY, value)
            Assertions.assertEquals(expected, webserviceConfig.uploadLimitHourly, "'$value'")
        }
        Assertions.assertTrue(warnings.isEmpty(), "valid values were reported: ${warnings.map { it.message.formattedMessage }}")
    }

    /**
     * Pins the generation limit's three settings: on at ten requests per hour per address, with a queue holding fifty
     * builds, when absent; and read and written through the property-store under the keys Spring resolves.
     */
    @Test
    fun theGenerationLimitIsOnAtTenPerHourAndTheQueueHoldsFiftyUntilConfigured() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        Assertions.assertTrue(webserviceConfig.generationLimitEnabled)
        Assertions.assertEquals(10, webserviceConfig.generationLimitHourly)
        Assertions.assertEquals(50, webserviceConfig.generationQueueCapacity)

        webserviceConfig.generationLimitEnabled = false
        webserviceConfig.generationLimitHourly = 20
        webserviceConfig.generationQueueCapacity = 80

        Assertions.assertFalse(webserviceConfig.generationLimitEnabled)
        Assertions.assertEquals(20, webserviceConfig.generationLimitHourly)
        Assertions.assertEquals(80, webserviceConfig.generationQueueCapacity)
        Assertions.assertEquals(
            "false",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.generation-ip-restriction.enabled")
        )
        Assertions.assertEquals(
            "20",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.generation-ip-restriction.hourly-limit")
        )
        Assertions.assertEquals(
            "80",
            store.properties.getProperty("de.griefed.serverpackcreator.spring.generation-queue.capacity")
        )
        Assertions.assertTrue(warnings.isEmpty(), "valid values were reported: ${warnings.map { it.message.formattedMessage }}")
    }

    /** Only `false` switches the generation limit off, as it does the upload limit's. */
    @Test
    fun onlyFalseSwitchesTheGenerationLimitOff() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.GENERATION_LIMIT_ENABLED_KEY, " FALSE ")
        Assertions.assertFalse(webserviceConfig.generationLimitEnabled)
        Assertions.assertTrue(warnings.isEmpty(), "a valid value was reported: ${warnings.map { it.message.formattedMessage }}")

        for (value in listOf("ture", "no", "0", "off")) {
            warnings.clear()
            store.define(WebserviceConfig.GENERATION_LIMIT_ENABLED_KEY, value)
            Assertions.assertTrue(webserviceConfig.generationLimitEnabled, "'$value' switched the generation limit off")
            assertOneWarningNaming(WebserviceConfig.GENERATION_LIMIT_ENABLED_KEY, value)
        }
    }

    /**
     * A generation number that is not a whole number of at least one falls back to its shipped value and is reported;
     * a valid one is used as it is.
     */
    @Test
    fun aGenerationNumberThatIsNotAWholeNumberOfAtLeastOneFallsBackAndIsReported() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        val numbers = listOf(
            Triple(WebserviceConfig.GENERATION_LIMIT_HOURLY_KEY, 10) { webserviceConfig.generationLimitHourly },
            Triple(WebserviceConfig.GENERATION_QUEUE_CAPACITY_KEY, 50) { webserviceConfig.generationQueueCapacity }
        )
        for ((key, shipped, read) in numbers) {
            for (value in listOf("0", "-3", "abc", "5.5", "99999999999")) {
                warnings.clear()
                store.define(key, value)
                Assertions.assertEquals(shipped, read(), "$key '$value'")
                assertOneWarningNaming(key, value)
            }
            warnings.clear()
            store.define(key, " 7 ")
            Assertions.assertEquals(7, read(), key)
            Assertions.assertTrue(warnings.isEmpty(), "a valid $key was reported")
        }
    }

    /**
     * Pins the virus scan's settings: off, against clamd on localhost:3310, fifteen minutes per scan, refusing uploads
     * while clamd is down, ten scans at once and a ban on a threat, until configured; and each read and written
     * through the property-store under the keys Spring resolves.
     */
    @Test
    fun theScanIsOffUntilConfiguredAndItsSettingsPassThroughToTheStore() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        Assertions.assertFalse(webserviceConfig.scanEnabled)
        Assertions.assertEquals("localhost", webserviceConfig.scanHost)
        Assertions.assertEquals(3310, webserviceConfig.scanPort)
        Assertions.assertEquals(900, webserviceConfig.scanTimeoutSeconds)
        Assertions.assertFalse(webserviceConfig.scanFailOpen)
        Assertions.assertEquals(10, webserviceConfig.scanMaxConcurrent)
        Assertions.assertTrue(webserviceConfig.banUploaderIp)

        webserviceConfig.scanEnabled = true
        webserviceConfig.scanHost = "clamav"
        webserviceConfig.scanPort = 13310
        webserviceConfig.scanTimeoutSeconds = 120
        webserviceConfig.scanFailOpen = true
        webserviceConfig.scanMaxConcurrent = 4
        webserviceConfig.banUploaderIp = false

        Assertions.assertTrue(webserviceConfig.scanEnabled)
        Assertions.assertEquals("clamav", webserviceConfig.scanHost)
        Assertions.assertEquals(13310, webserviceConfig.scanPort)
        Assertions.assertEquals(120, webserviceConfig.scanTimeoutSeconds)
        Assertions.assertTrue(webserviceConfig.scanFailOpen)
        Assertions.assertEquals(4, webserviceConfig.scanMaxConcurrent)
        Assertions.assertFalse(webserviceConfig.banUploaderIp)
        val prefix = "de.griefed.serverpackcreator.spring.security."
        for ((key, value) in listOf(
            "clamav.enabled" to "true", "clamav.host" to "clamav", "clamav.port" to "13310",
            "clamav.timeout-seconds" to "120", "clamav.fail-open" to "true", "clamav.max-concurrent-scans" to "4",
            "ban-uploader-ip" to "false"
        )) {
            Assertions.assertEquals(value, store.properties.getProperty(prefix + key), key)
        }
        Assertions.assertTrue(warnings.isEmpty(), "valid values were reported: ${warnings.map { it.message.formattedMessage }}")
    }

    /**
     * A switch of the virus scan that is neither `true` nor `false` keeps its shipped value and is reported: the scan
     * stays off, a down clamd still refuses uploads, and a threat still bans its address.
     */
    @Test
    fun anUnrecognisedScanSwitchKeepsItsShippedValueAndIsReported() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        val cases = listOf(
            Triple(WebserviceConfig.SCAN_ENABLED_KEY, { webserviceConfig.scanEnabled }, false),
            Triple(WebserviceConfig.SCAN_FAIL_OPEN_KEY, { webserviceConfig.scanFailOpen }, false),
            Triple(WebserviceConfig.BAN_UPLOADER_KEY, { webserviceConfig.banUploaderIp }, true)
        )
        for ((key, read, shipped) in cases) {
            for (value in listOf("yes", "1", "on")) {
                warnings.clear()
                store.define(key, value)
                Assertions.assertEquals(shipped, read(), "'$value' for $key")
                assertOneWarningNaming(key, value)
            }
            store.define(key, (!shipped).toString())
            Assertions.assertEquals(!shipped, read(), "'${!shipped}' for $key was not read")
        }
    }

    /**
     * A port, timeout or scan count outside its range falls back to its default and is reported. The scan count's
     * range ends at 64: each scan is a thread and four more uploads may wait per scan, so a huge count would start
     * that many threads, or overflow the waiting room's size and stop the application from starting.
     */
    @Test
    fun aScanNumberOutsideItsRangeFallsBackAndIsReported() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        val cases = listOf(
            Triple(WebserviceConfig.SCAN_PORT_KEY, { webserviceConfig.scanPort }, listOf("0", "65536", "-1", "abc")) to 3310,
            Triple(WebserviceConfig.SCAN_TIMEOUT_KEY, { webserviceConfig.scanTimeoutSeconds }, listOf("0", "-5", "1.5", "x")) to 900,
            Triple(WebserviceConfig.SCAN_CONCURRENCY_KEY, { webserviceConfig.scanMaxConcurrent }, listOf("0", "-1", "ten", "65", "1000000000")) to 10
        )
        for ((case, fallback) in cases) {
            val (key, read, invalid) = case
            for (value in invalid) {
                warnings.clear()
                store.define(key, value)
                Assertions.assertEquals(fallback, read(), "'$value' for $key")
                assertOneWarningNaming(key, value)
            }
        }
        warnings.clear()
        store.define(WebserviceConfig.SCAN_PORT_KEY, "65535")
        Assertions.assertEquals(65535, webserviceConfig.scanPort)
        store.define(WebserviceConfig.SCAN_CONCURRENCY_KEY, "64")
        Assertions.assertEquals(64, webserviceConfig.scanMaxConcurrent)
        Assertions.assertTrue(warnings.isEmpty(), "a valid port or scan count was reported")
    }

    /** A blank host means the default one, not an empty name nothing can connect to. */
    @Test
    fun aBlankScanHostIsTheDefaultHost() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        store.define(WebserviceConfig.SCAN_HOST_KEY, "  ")

        Assertions.assertEquals("localhost", webserviceConfig.scanHost)

        store.define(WebserviceConfig.SCAN_HOST_KEY, " clamav ")
        Assertions.assertEquals("clamav", webserviceConfig.scanHost)
    }

    /**
     * Pins the two address lists: empty until configured, read as their comma-separated entries without blank ones or
     * the whitespace around them, and written back under the keys the documentation names. Whether an entry is an
     * address is the webservice's to judge, so nothing here reports one.
     */
    @Test
    fun theAddressListsAreEmptyUntilConfiguredAndReadEntryByEntry() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        Assertions.assertEquals(emptyList<String>(), webserviceConfig.ipWhitelist)
        Assertions.assertEquals(emptyList<String>(), webserviceConfig.ipBlacklist)

        store.define(WebserviceConfig.IP_WHITELIST_KEY, " 172.9.0.1, 192.168.178.1 ,,10.8.0.0/16,")
        store.define(WebserviceConfig.IP_BLACKLIST_KEY, "80.234.0.0/16,2.95.255.126, 2001:db8::/32,not-an-address")

        Assertions.assertEquals(listOf("172.9.0.1", "192.168.178.1", "10.8.0.0/16"), webserviceConfig.ipWhitelist)
        Assertions.assertEquals(
            listOf("80.234.0.0/16", "2.95.255.126", "2001:db8::/32", "not-an-address"), webserviceConfig.ipBlacklist
        )

        webserviceConfig.ipWhitelist = listOf("10.0.0.1", "10.8.0.0/16")
        webserviceConfig.ipBlacklist = emptyList()

        val prefix = "de.griefed.serverpackcreator.spring.security."
        Assertions.assertEquals("10.0.0.1,10.8.0.0/16", store.properties.getProperty(prefix + "ip-whitelist"))
        Assertions.assertEquals("", store.properties.getProperty(prefix + "ip-blacklist"))
        Assertions.assertEquals(listOf("10.0.0.1", "10.8.0.0/16"), webserviceConfig.ipWhitelist)
        Assertions.assertEquals(emptyList<String>(), webserviceConfig.ipBlacklist)
        Assertions.assertTrue(warnings.isEmpty(), "the lists were reported: ${warnings.map { it.message.formattedMessage }}")
    }

    /** The quarantine's budget and floor default to no budget and 5 GiB, store what is set, and fall back on nonsense. */
    @Test
    fun theQuarantineSettingsDefaultStoreAndFallBack() {
        val store = PropertyStore()
        val webserviceConfig = WebserviceConfig(store)
        Assertions.assertEquals(0, webserviceConfig.quarantineBudgetMb)
        Assertions.assertEquals(5120, webserviceConfig.quarantineFloorMb)

        webserviceConfig.quarantineBudgetMb = 2048
        webserviceConfig.quarantineFloorMb = 0
        Assertions.assertEquals(2048, webserviceConfig.quarantineBudgetMb)
        Assertions.assertEquals(0, webserviceConfig.quarantineFloorMb)

        val cases = listOf(
            WebserviceConfig.QUARANTINE_BUDGET_KEY to webserviceConfig.fallbackQuarantineBudgetMb,
            WebserviceConfig.QUARANTINE_FLOOR_KEY to webserviceConfig.fallbackQuarantineFloorMb
        )
        for ((key, fallback) in cases) {
            for (value in listOf("-1", "abc", "1.5")) {
                store.define(key, value)
                warnings.clear()
                val read = if (key == WebserviceConfig.QUARANTINE_BUDGET_KEY) {
                    webserviceConfig.quarantineBudgetMb
                } else {
                    webserviceConfig.quarantineFloorMb
                }
                Assertions.assertEquals(fallback, read, "reading '$value' under $key must fall back")
                assertOneWarningNaming(key, value)
            }
        }
    }
}
