/* Copyright (C) 2026 Griefed
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 *
 * The full license can be found at https:github.com/Griefed/ServerPackCreator/blob/main/LICENSE
 */
package de.griefed.serverpackcreator.api.settings

import de.griefed.serverpackcreator.api.PropertyStore
import org.apache.logging.log4j.kotlin.cachedLoggerOf

/**
 * Settings-group for the web-service side of ServerPackCreator: the MongoDB database-URI with legacy-value
 * migration and scheme-normalization, the cron-schedules of the webservice's cleanup-, refresh- and reset-jobs, and
 * the per-address limits on uploads and on generation requests, the generation queue's capacity, the virus scan of
 * uploads and the lists of addresses never banned or always refused.
 * ApiProperties remains the facade through which consumers access these values.
 */
class WebserviceConfig(private val store: PropertyStore) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /** Property keys for the web backend: database URI and the cleanup schedules. */

    companion object {
        /**
         * Database-URI used when none is configured or a legacy non-MongoDB URI is encountered.
         *
         * **No backslashes.** Escaping colons belongs to the `.properties` file format, and
         * `Properties.store` applies it on write while `Properties.load` reverses it on read — so a
         * backslash here is a *literal* backslash in the URI, which `com.mongodb.ConnectionString`
         * rejects outright. Carrying it in the value is what made a generated home read
         * `mongodb\\\://…`: three backslashes for one colon, escaped twice. Pinned by
         * `WebserviceConfigTest.theFallbackIsItselfAUsableUri`.
         */
        const val FALLBACK_DATABASE_URI = "mongodb://user:password@localhost:27017/serverpackcreatordb"

        /**
         * Property-key holding the MongoDB database-URI.
         *
         * `spring.mongodb.uri` since Spring Boot 4.0.0 retired [LEGACY_DATABASE_URI_KEY]. Writing the old
         * key means Boot binds nothing and silently uses its own default, `mongodb://localhost/test` — so
         * this constant's *value* is load-bearing, not cosmetic. Pinned by `DatabaseUriPropertyTest`.
         */
        const val DATABASE_URI_KEY = "spring.mongodb.uri"

        /**
         * The pre-Spring-Boot-4 property-key, still read when [DATABASE_URI_KEY] is absent so an existing
         * installation keeps its configured database without anyone editing a file.
         *
         * Boot itself no longer binds it: its metadata carries `deprecation.level = "error"` since 4.0.0.
         * We read it, translate it, and write [DATABASE_URI_KEY] — Spring never sees this key again.
         */
        const val LEGACY_DATABASE_URI_KEY = "spring.data.mongodb.uri"

        /**
         * Property-key holding the cron-schedule for the webservice's cleanup-job.
         */
        const val CLEANUP_SCHEDULE_KEY = "de.griefed.serverpackcreator.spring.schedules.database.cleanup"

        /**
         * Property-key holding the cron-schedule for the webservice's version-refresh-job.
         */
        const val VERSION_SCHEDULE_KEY = "de.griefed.serverpackcreator.spring.schedules.versions.refresh"

        /**
         * Property-key holding the cron-schedule for the webservice's file-cleanup-job.
         */
        const val DATABASE_CLEANUP_SCHEDULE_KEY = "de.griefed.serverpackcreator.spring.schedules.files.cleanup"

        /**
         * Property-key switching the webservice's scheduled reset on. Only `true` enables it.
         */
        const val RESET_ENABLED_KEY = "de.griefed.serverpackcreator.spring.reset.enabled"

        /**
         * Property-key holding the cron-schedule of the webservice's reset, which runs only while [RESET_ENABLED_KEY]
         * is `true`.
         */
        const val RESET_SCHEDULE_KEY = "de.griefed.serverpackcreator.spring.schedules.reset"

        /**
         * Property-key switching the webservice's per-address upload limit off. Only `false` does; see
         * [uploadLimitEnabled].
         */
        const val UPLOAD_LIMIT_ENABLED_KEY = "de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled"

        /**
         * Property-key holding how many uploads one client address may make in any trailing hour.
         */
        const val UPLOAD_LIMIT_HOURLY_KEY = "de.griefed.serverpackcreator.spring.upload-ip-restriction.hourly-limit"

        /**
         * Property-key switching the webservice's per-address limit on generation requests off. Only `false` does; see
         * [generationLimitEnabled].
         */
        const val GENERATION_LIMIT_ENABLED_KEY = "de.griefed.serverpackcreator.spring.generation-ip-restriction.enabled"

        /** Property-key holding how many generations one client address may request in any trailing hour. */
        const val GENERATION_LIMIT_HOURLY_KEY = "de.griefed.serverpackcreator.spring.generation-ip-restriction.hourly-limit"

        /** Property-key holding how many builds the generation queue holds, queued or running. */
        const val GENERATION_QUEUE_CAPACITY_KEY = "de.griefed.serverpackcreator.spring.generation-queue.capacity"

        /** Property-key holding how many MiB the uploads waiting for their scan may hold together; 0 sets no budget. */
        const val QUARANTINE_BUDGET_KEY = "de.griefed.serverpackcreator.spring.quarantine.budget-mb"

        /** Property-key holding how many MiB must stay free on the quarantine's disk once an upload has landed. */
        const val QUARANTINE_FLOOR_KEY = "de.griefed.serverpackcreator.spring.quarantine.free-space-floor-mb"

        /** Property-key switching the ClamAV scan of every upload on. */
        const val SCAN_ENABLED_KEY = "de.griefed.serverpackcreator.spring.security.clamav.enabled"

        /** Property-key holding the host clamd listens on. */
        const val SCAN_HOST_KEY = "de.griefed.serverpackcreator.spring.security.clamav.host"

        /** Property-key holding the TCP port clamd listens on. */
        const val SCAN_PORT_KEY = "de.griefed.serverpackcreator.spring.security.clamav.port"

        /** Property-key holding how many seconds one scan may take in total, the transfer included. */
        const val SCAN_TIMEOUT_KEY = "de.griefed.serverpackcreator.spring.security.clamav.timeout-seconds"

        /** Property-key deciding whether an upload proceeds unscanned while clamd cannot be reached. */
        const val SCAN_FAIL_OPEN_KEY = "de.griefed.serverpackcreator.spring.security.clamav.fail-open"

        /** Property-key holding how many uploads are scanned at once, which must not exceed clamd's `MaxThreads`. */
        const val SCAN_CONCURRENCY_KEY = "de.griefed.serverpackcreator.spring.security.clamav.max-concurrent-scans"

        /**
         * The most uploads [SCAN_CONCURRENCY_KEY] may scan at once. Each scan is a thread and four more uploads may
         * wait per scan, so an unbounded count would start that many threads, or overflow the waiting room's size.
         */
        const val MAX_SCAN_CONCURRENCY = 64

        /** Property-key deciding whether an address that uploaded a threat is refused every API request for a day. */
        const val BAN_UPLOADER_KEY = "de.griefed.serverpackcreator.spring.security.ban-uploader-ip"

        /** Property-key holding the addresses and CIDR ranges whose uploads are never banned, comma-separated. */
        const val IP_WHITELIST_KEY = "de.griefed.serverpackcreator.spring.security.ip-whitelist"

        /** Property-key holding the addresses and CIDR ranges refused every API request, comma-separated. */
        const val IP_BLACKLIST_KEY = "de.griefed.serverpackcreator.spring.security.ip-blacklist"
    }

    /**
     * Fallback cron-schedule for the webservice's cleanup-job.
     */
    val fallbackCleanupSchedule = "0 0 0 * * *"

    /**
     * Fallback cron-schedule for the webservice's version-refresh-job.
     */
    val fallbackVersionSchedule = "0 0 0 * * *"

    /**
     * Fallback cron-schedule for the webservice's file-cleanup-job.
     */
    val fallbackDatabaseCleanupSchedule = "0 0 0 * * *"

    /**
     * Fallback for whether the webservice resets itself: off.
     */
    val fallbackResetEnabled = false

    /**
     * Fallback cron-schedule for the webservice's reset: midnight.
     */
    val fallbackResetSchedule = "0 0 0 * * *"

    /**
     * Fallback for whether the webservice limits uploads per client address: on.
     */
    val fallbackUploadLimitEnabled = true

    /**
     * Fallback number of uploads one client address may make in any trailing hour.
     */
    val fallbackUploadLimitHourly = 5

    /** Fallback for whether the webservice limits generation requests per client address: on. */
    val fallbackGenerationLimitEnabled = true

    /** Fallback number of generations one client address may request in any trailing hour. */
    val fallbackGenerationLimitHourly = 10

    /** Fallback number of builds the generation queue holds, queued or running. */
    val fallbackGenerationQueueCapacity = 50

    /** Fallback MiB the waiting uploads may hold together: no budget, so only the free-space floor bounds them. */
    val fallbackQuarantineBudgetMb = 0

    /** Fallback MiB that must stay free on the quarantine's disk: 5 GiB. */
    val fallbackQuarantineFloorMb = 5120

    /** Fallback for whether uploads are scanned: off. */
    val fallbackScanEnabled = false

    /** Fallback host clamd listens on. */
    val fallbackScanHost = "localhost"

    /** Fallback TCP port clamd listens on, clamd's own default. */
    val fallbackScanPort = 3310

    /** Fallback seconds one scan may take in total; more than the shipped clamd's ten-minute `MaxScanTime`. */
    val fallbackScanTimeoutSeconds = 900

    /** Fallback for whether an upload proceeds unscanned while clamd cannot be reached: no, it is refused. */
    val fallbackScanFailOpen = false

    /** Fallback number of uploads scanned at once, clamd's own default `MaxThreads`. */
    val fallbackScanMaxConcurrent = 10

    /** Fallback for whether an address that uploaded a threat is barred for a day: yes. */
    val fallbackBanUploaderIp = true

    /** Fallback whitelist: no address is exempt from a ban. */
    val fallbackIpWhitelist: List<String> = emptyList()

    /** Fallback blacklist: no address is barred for good. */
    val fallbackIpBlacklist: List<String> = emptyList()

    /**
     * URI of the MongoDB-database used by the webservice. Reading migrates legacy SQLite- or
     * PostgreSQL-URIs to [FALLBACK_DATABASE_URI]; writing prefixes the mongodb://-scheme when
     * missing.
     */
    var databaseUri: String = FALLBACK_DATABASE_URI
        get() {
            // The legacy key is the fallback, not an equal: an installation that predates Spring Boot 4
            // has only that one, and reading it here is what keeps its database configured. Anything found
            // under it is re-written under DATABASE_URI_KEY below, so Spring only ever sees the live key.
            var dbPath = store.properties.getProperty(DATABASE_URI_KEY)
                ?: store.properties.getProperty(LEGACY_DATABASE_URI_KEY, FALLBACK_DATABASE_URI)
            if (dbPath.isEmpty() ||
                dbPath.contains("sqlite") ||
                dbPath.contains("postgresql") ||
                // Not `startsWith("mongodb")`: that accepts the degenerate `mongodb:` a partially-configured
                // container produces, which then fails deep in the driver instead of here.
                !(dbPath.startsWith("mongodb://") || dbPath.startsWith("mongodb+srv://"))
            ) {
                log.warn("Your $DATABASE_URI_KEY-property didn't match a MongoDB-URL: $dbPath. It has been migrated to $FALLBACK_DATABASE_URI.")
                dbPath = FALLBACK_DATABASE_URI
            }
            store.define(DATABASE_URI_KEY, dbPath)
            field = dbPath
            return field
        }
        set(value) {
            if (!value.startsWith("mongodb://")) {
                store.define(DATABASE_URI_KEY, "mongodb://$value")
            } else {
                store.define(DATABASE_URI_KEY, value)
            }
            field = store.properties.getProperty(DATABASE_URI_KEY)
            log.info("Set database url to: $field.")
            log.warn("Restart ServerPackCreator for this change to take effect.")
        }

    /**
     * Whether a database-URI is still stored under the retired [LEGACY_DATABASE_URI_KEY].
     *
     * True only for an installation configured before the Spring Boot 4 rename — a fresh one writes
     * [DATABASE_URI_KEY]. Exists so the 9.0.0 migration can report the rename to exactly the operators it
     * affects instead of to everyone. Read-only: unlike [databaseUri] this touches nothing.
     */
    val hasLegacyDatabaseUri: Boolean
        get() = store.properties.getProperty(LEGACY_DATABASE_URI_KEY) != null

    /**
     * Cron-schedule of the webservice's cleanup-job, stored under [CLEANUP_SCHEDULE_KEY].
     */
    var cleanupSchedule: String
        get() = store.properties.getProperty(CLEANUP_SCHEDULE_KEY)
        set(value) {
            store.define(CLEANUP_SCHEDULE_KEY, value)
        }

    /**
     * Cron-schedule of the webservice's version-refresh-job, stored under [VERSION_SCHEDULE_KEY].
     */
    var versionSchedule: String
        get() = store.properties.getProperty(VERSION_SCHEDULE_KEY)
        set(value) {
            store.define(VERSION_SCHEDULE_KEY, value)
        }

    /**
     * Cron-schedule of the webservice's file-cleanup-job, stored under
     * [DATABASE_CLEANUP_SCHEDULE_KEY].
     */
    var databaseCleanupSchedule: String
        get() = store.properties.getProperty(DATABASE_CLEANUP_SCHEDULE_KEY)
        set(value) {
            store.define(DATABASE_CLEANUP_SCHEDULE_KEY, value)
        }

    /**
     * Whether the webservice resets itself on [resetSchedule], deleting every pack, configuration and record it holds.
     * Stored under [RESET_ENABLED_KEY].
     */
    var resetEnabled: Boolean
        get() = store.getBool(RESET_ENABLED_KEY, fallbackResetEnabled)
        set(value) {
            store.setBool(RESET_ENABLED_KEY, value)
        }

    /**
     * Cron-schedule of the webservice's reset, stored under [RESET_SCHEDULE_KEY].
     */
    var resetSchedule: String
        get() = store.acquire(RESET_SCHEDULE_KEY, fallbackResetSchedule)
        set(value) {
            store.define(RESET_SCHEDULE_KEY, value)
        }

    /**
     * Whether the webservice limits uploads per client address, stored under [UPLOAD_LIMIT_ENABLED_KEY]. Only `false`
     * switches it off: a typo must leave a security control on, so any other value keeps it on and is logged.
     */
    var uploadLimitEnabled: Boolean
        get() = exactBoolean(UPLOAD_LIMIT_ENABLED_KEY, fallbackUploadLimitEnabled, "Uploads stay limited.")
        set(value) {
            store.setBool(UPLOAD_LIMIT_ENABLED_KEY, value)
        }

    /**
     * How many uploads one client address may make in any trailing hour, stored under [UPLOAD_LIMIT_HOURLY_KEY]. A value
     * that is not a whole number of at least 1 falls back to [fallbackUploadLimitHourly] and is logged.
     */
    var uploadLimitHourly: Int
        get() = wholeNumber(
            UPLOAD_LIMIT_HOURLY_KEY, fallbackUploadLimitHourly, 1..Int.MAX_VALUE,
            "Allowing $fallbackUploadLimitHourly uploads per hour."
        )
        set(value) {
            store.setInt(UPLOAD_LIMIT_HOURLY_KEY, value)
        }

    /**
     * Whether the webservice limits generation requests per client address, stored under
     * [GENERATION_LIMIT_ENABLED_KEY]. Only `false` switches it off, as for [uploadLimitEnabled].
     */
    var generationLimitEnabled: Boolean
        get() = exactBoolean(
            GENERATION_LIMIT_ENABLED_KEY, fallbackGenerationLimitEnabled, "Generation requests stay limited."
        )
        set(value) {
            store.setBool(GENERATION_LIMIT_ENABLED_KEY, value)
        }

    /**
     * How many generations one client address may request in any trailing hour, stored under
     * [GENERATION_LIMIT_HOURLY_KEY]. A value that is not a whole number of at least 1 falls back to
     * [fallbackGenerationLimitHourly] and is logged.
     */
    var generationLimitHourly: Int
        get() = wholeNumber(
            GENERATION_LIMIT_HOURLY_KEY, fallbackGenerationLimitHourly, 1..Int.MAX_VALUE,
            "Allowing $fallbackGenerationLimitHourly generation requests per hour."
        )
        set(value) {
            store.setInt(GENERATION_LIMIT_HOURLY_KEY, value)
        }

    /**
     * How many builds the generation queue holds, queued or running, stored under [GENERATION_QUEUE_CAPACITY_KEY]. A
     * value that is not a whole number of at least 1 falls back to [fallbackGenerationQueueCapacity] and is logged.
     */
    var generationQueueCapacity: Int
        get() = wholeNumber(
            GENERATION_QUEUE_CAPACITY_KEY, fallbackGenerationQueueCapacity, 1..Int.MAX_VALUE,
            "Holding $fallbackGenerationQueueCapacity builds in the generation queue."
        )
        set(value) {
            store.setInt(GENERATION_QUEUE_CAPACITY_KEY, value)
        }

    /**
     * How many MiB the uploads waiting for their scan may hold together, 0 for no budget, stored under
     * [QUARANTINE_BUDGET_KEY]. A value that is not a whole number of at least 0 falls back to
     * [fallbackQuarantineBudgetMb] and is logged.
     */
    var quarantineBudgetMb: Int
        get() = wholeNumber(
            QUARANTINE_BUDGET_KEY, fallbackQuarantineBudgetMb, 0..Int.MAX_VALUE,
            "Setting no budget on the uploads waiting for their scan."
        )
        set(value) {
            store.setInt(QUARANTINE_BUDGET_KEY, value)
        }

    /**
     * How many MiB must stay free on the quarantine's disk once an upload has landed, stored under
     * [QUARANTINE_FLOOR_KEY]. A value that is not a whole number of at least 0 falls back to
     * [fallbackQuarantineFloorMb] and is logged.
     */
    var quarantineFloorMb: Int
        get() = wholeNumber(
            QUARANTINE_FLOOR_KEY, fallbackQuarantineFloorMb, 0..Int.MAX_VALUE,
            "Keeping $fallbackQuarantineFloorMb MiB free on the quarantine's disk."
        )
        set(value) {
            store.setInt(QUARANTINE_FLOOR_KEY, value)
        }

    /** Whether every upload is scanned by ClamAV before it is stored, stored under [SCAN_ENABLED_KEY]. */
    var scanEnabled: Boolean
        get() = exactBoolean(SCAN_ENABLED_KEY, fallbackScanEnabled, "Uploads stay unscanned.")
        set(value) {
            store.setBool(SCAN_ENABLED_KEY, value)
        }

    /** The host clamd listens on, stored under [SCAN_HOST_KEY]. */
    var scanHost: String
        get() = store.acquire(SCAN_HOST_KEY, fallbackScanHost).trim()
        set(value) {
            store.define(SCAN_HOST_KEY, value)
        }

    /** The TCP port clamd listens on, stored under [SCAN_PORT_KEY]. */
    var scanPort: Int
        get() = wholeNumber(SCAN_PORT_KEY, fallbackScanPort, 1..65535, "Using port $fallbackScanPort.")
        set(value) {
            store.setInt(SCAN_PORT_KEY, value)
        }

    /** How many seconds one scan may take in total, the transfer included, stored under [SCAN_TIMEOUT_KEY]. */
    var scanTimeoutSeconds: Int
        get() = wholeNumber(
            SCAN_TIMEOUT_KEY, fallbackScanTimeoutSeconds, 1..Int.MAX_VALUE,
            "Allowing $fallbackScanTimeoutSeconds seconds per scan."
        )
        set(value) {
            store.setInt(SCAN_TIMEOUT_KEY, value)
        }

    /** Whether an upload proceeds unscanned while clamd cannot be reached, stored under [SCAN_FAIL_OPEN_KEY]. */
    var scanFailOpen: Boolean
        get() = exactBoolean(
            SCAN_FAIL_OPEN_KEY, fallbackScanFailOpen, "Uploads are refused while clamd cannot be reached."
        )
        set(value) {
            store.setBool(SCAN_FAIL_OPEN_KEY, value)
        }

    /** How many uploads are scanned at once, from 1 to [MAX_SCAN_CONCURRENCY], stored under [SCAN_CONCURRENCY_KEY]. */
    var scanMaxConcurrent: Int
        get() = wholeNumber(
            SCAN_CONCURRENCY_KEY, fallbackScanMaxConcurrent, 1..MAX_SCAN_CONCURRENCY,
            "Scanning $fallbackScanMaxConcurrent uploads at once."
        )
        set(value) {
            store.setInt(SCAN_CONCURRENCY_KEY, value)
        }

    /** Whether an address that uploaded a threat is barred for a day, stored under [BAN_UPLOADER_KEY]. */
    var banUploaderIp: Boolean
        get() = exactBoolean(
            BAN_UPLOADER_KEY, fallbackBanUploaderIp, "An address that uploads a threat is barred for a day."
        )
        set(value) {
            store.setBool(BAN_UPLOADER_KEY, value)
        }

    /**
     * The addresses and CIDR ranges whose uploads are never banned, stored comma-separated under [IP_WHITELIST_KEY] and
     * read entry by entry. Whether an entry is an address is for the webservice to judge, which reads them.
     */
    var ipWhitelist: List<String>
        get() = entries(IP_WHITELIST_KEY)
        set(value) {
            store.setList(IP_WHITELIST_KEY, value, ",")
        }

    /**
     * The addresses and CIDR ranges refused every API request, stored comma-separated under [IP_BLACKLIST_KEY] and read as
     * [ipWhitelist] is.
     */
    var ipBlacklist: List<String>
        get() = entries(IP_BLACKLIST_KEY)
        set(value) {
            store.setList(IP_BLACKLIST_KEY, value, ",")
        }

    /**
     * The default database-URI, for resetting the configuration to factory-state.
     */
    fun defaultDatabase(): String = FALLBACK_DATABASE_URI

    /**
     * [key] read as `true` or `false`, ignoring case and surrounding whitespace. Anything else is logged with
     * [consequence] and read as [fallback], so a typo in a security setting leaves it as shipped instead of flipping it.
     */
    private fun exactBoolean(key: String, fallback: Boolean, consequence: String): Boolean {
        val value = store.acquire(key, fallback.toString()).trim()
        return when {
            value.equals("true", ignoreCase = true) -> true
            value.equals("false", ignoreCase = true) -> false
            else -> {
                log.warn("$key is neither true nor false: '$value'. $consequence")
                fallback
            }
        }
    }

    /** [key]'s comma-separated entries, each without the whitespace around it; blank ones are left out. */
    private fun entries(key: String): List<String> = store.getList(key, "").map { it.trim() }

    /** [key] read as a whole number within [range]. Anything else is logged with [consequence] and read as [fallback]. */
    private fun wholeNumber(key: String, fallback: Int, range: IntRange, consequence: String): Int {
        val value = store.acquire(key, fallback.toString()).trim()
        val number = value.toIntOrNull()
        if (number == null || number !in range) {
            val expected = if (range.last == Int.MAX_VALUE) {
                "of at least ${range.first}"
            } else {
                "from ${range.first} to ${range.last}"
            }
            log.warn("$key must be a whole number $expected, not '$value'. $consequence")
            return fallback
        }
        return number
    }
}
