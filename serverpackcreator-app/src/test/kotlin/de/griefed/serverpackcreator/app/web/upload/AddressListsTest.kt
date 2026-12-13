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
package de.griefed.serverpackcreator.app.web.upload

import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.upload.AddressLists.Standing.BLACKLISTED
import de.griefed.serverpackcreator.app.web.upload.AddressLists.Standing.UNLISTED
import de.griefed.serverpackcreator.app.web.upload.AddressLists.Standing.WHITELISTED
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.Logger
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Collections

/**
 * Where an address stands on the whitelist and the blacklist: on the one that names it, the narrower entry deciding
 * when both do and the blacklist winning a tie, with the address read as [ClientKey] reads it. An entry that is no
 * address is left out and reported, naming itself and the property it is in.
 */
class AddressListsTest {
    private val logger = LogManager.getLogger(AddressLists::class.java) as Logger
    private val warnings: MutableList<LogEvent> = Collections.synchronizedList(mutableListOf())
    private val errors: MutableList<LogEvent> = Collections.synchronizedList(mutableListOf())
    private val appender = object : AbstractAppender("addressListsTest", null, null, true, Property.EMPTY_ARRAY) {
        override fun append(event: LogEvent) {
            when (event.level) {
                Level.WARN -> warnings.add(event.toImmutable())
                Level.ERROR -> errors.add(event.toImmutable())
                else -> {}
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

    private fun lists(whitelist: String = "", blacklist: String = ""): AddressLists =
        AddressLists.of(whitelist.split(',').filter { it.isNotBlank() }, blacklist.split(',').filter { it.isNotBlank() })

    private fun logged(): List<String> = warnings.map { it.message.formattedMessage }

    // Vacuous against a stub that lists nothing; it pins that empty lists stand nobody anywhere.
    @Test
    fun withoutEntriesEveryAddressIsUnlisted() {
        for (lists in listOf(AddressLists.NONE, lists())) {
            assertEquals(UNLISTED, lists.standingOf("203.0.113.7"))
            assertEquals(UNLISTED, lists.standingOf("2001:db8::1"))
        }
    }

    @Test
    fun anAddressOnOneListStandsWhereThatListPutsIt() {
        val lists = lists(whitelist = "172.9.0.1,192.168.178.1,10.8.0.0/16", blacklist = "80.234.0.0/16,2.95.255.126")

        for (whitelisted in listOf("172.9.0.1", "192.168.178.1", "10.8.0.1", "10.8.255.254")) {
            assertEquals(WHITELISTED, lists.standingOf(whitelisted), whitelisted)
        }
        for (blacklisted in listOf("80.234.0.1", "80.234.255.255", "2.95.255.126")) {
            assertEquals(BLACKLISTED, lists.standingOf(blacklisted), blacklisted)
        }
        for (unlisted in listOf("203.0.113.7", "172.9.0.2", "10.9.0.1", "80.235.0.1", "2.95.255.127")) {
            assertEquals(UNLISTED, lists.standingOf(unlisted), unlisted)
        }
        assertEquals(emptyList<String>(), logged(), "valid entries were reported")
    }

    @Test
    fun theNarrowerEntryDecidesWhenBothListsNameAnAddress() {
        val blockInsideAllowed = lists(whitelist = "10.8.0.0/16", blacklist = "10.8.5.0/24")
        assertEquals(BLACKLISTED, blockInsideAllowed.standingOf("10.8.5.1"))
        assertEquals(WHITELISTED, blockInsideAllowed.standingOf("10.8.6.1"))

        val allowedInsideBlocked = lists(whitelist = "80.234.1.2", blacklist = "80.234.0.0/16")
        assertEquals(WHITELISTED, allowedInsideBlocked.standingOf("80.234.1.2"))
        assertEquals(BLACKLISTED, allowedInsideBlocked.standingOf("80.234.1.3"))
    }

    @Test
    fun anEntryOnBothListsIsBlacklistedAndReported() {
        val lists = lists(whitelist = "203.0.113.0/24", blacklist = "203.0.113.0/24")

        assertEquals(BLACKLISTED, lists.standingOf("203.0.113.7"))
        assertEquals(1, warnings.size, "warnings: ${logged()}")
        assertTrue(logged().single().contains("203.0.113.0/24"), logged().single())
    }

    @Test
    fun theAddressIsReadAsTheClientKeyReadsIt() {
        val lists = lists(blacklist = "203.0.113.7,fe80::1")

        assertEquals(BLACKLISTED, lists.standingOf("::ffff:203.0.113.7"), "an IPv4-mapped address")
        assertEquals(BLACKLISTED, lists.standingOf(" 203.0.113.7 "), "an address with whitespace around it")
        assertEquals(BLACKLISTED, lists.standingOf("[fe80::1%1]"), "a bracketed link-local address with a zone")
        for (notAnAddress in listOf("", "unknown", "proxy.example.com")) {
            assertEquals(UNLISTED, lists.standingOf(notAnAddress), "'$notAnAddress'")
        }
    }

    /** An upload from IPv6 counts under its /64, but an entry names what it names: a single address stays single. */
    @Test
    fun anIpv6EntryIsMatchedAgainstTheWholeAddressNotItsSlash64() {
        val lists = lists(whitelist = "2001:db8:1:2::9")

        assertEquals(WHITELISTED, lists.standingOf("2001:db8:1:2::9"))
        assertEquals(UNLISTED, lists.standingOf("2001:db8:1:2::10"))
    }

    /**
     * An entry that is no address is left out while the rest still count, and reported naming itself and its property.
     * On the blacklist that is an error, since the address it was meant to bar can still upload; on the whitelist a
     * warning, since its address is merely treated like any other.
     */
    @Test
    fun anEntryThatIsNoAddressIsLeftOutAndReportedWhileTheRestStillCount() {
        val lists = lists(whitelist = "10.8/16,172.9.0.1", blacklist = "evil.example.com,80.234.0.0/16")

        assertEquals(WHITELISTED, lists.standingOf("172.9.0.1"))
        assertEquals(BLACKLISTED, lists.standingOf("80.234.1.1"))
        assertEquals(UNLISTED, lists.standingOf("10.0.0.8"), "'10.8/16' was read as the JDK reads '10.8'")
        assertEquals(1, warnings.size, "warnings: ${logged()}")
        assertTrue(logged().single().contains("'10.8/16'") && logged().single().contains(WebserviceConfig.IP_WHITELIST_KEY), logged().single())
        val errorTexts = errors.map { it.message.formattedMessage }
        assertEquals(1, errorTexts.size, "errors: $errorTexts, warnings: ${logged()}")
        val error = errorTexts.single()
        assertTrue(error.contains("'evil.example.com'") && error.contains(WebserviceConfig.IP_BLACKLIST_KEY), error)
        assertTrue(error.contains("ignored"), error)
    }

    @Test
    fun anEntryWithBitsPastItsPrefixIsReadWithoutThemAndReported() {
        val lists = lists(blacklist = "10.8.1.0/16")

        assertEquals(BLACKLISTED, lists.standingOf("10.8.200.1"))
        assertEquals(1, warnings.size, "warnings: ${logged()}")
        assertTrue(
            logged().single().contains("'10.8.1.0/16'") && logged().single().contains(WebserviceConfig.IP_BLACKLIST_KEY),
            logged().single()
        )
    }
}
