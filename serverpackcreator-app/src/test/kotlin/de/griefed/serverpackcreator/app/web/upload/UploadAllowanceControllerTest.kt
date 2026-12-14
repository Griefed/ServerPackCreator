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

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Instant

/**
 * The allowance route answers the asking address under the key its uploads count against, with the JSON the upload page
 * reads, and uses none of the allowance. A whitelisted address is never told of a ban; a blacklisted one is told it
 * may not upload at all.
 */
class UploadAllowanceControllerTest {
    private val clock = MutableClock(on27th("12:00:00"))
    private val store = InMemoryAdmissionStore()
    private val banStore = InMemoryBanStore()

    private fun mockMvc(addresses: AddressLists): MockMvc = MockMvcBuilders.standaloneSetup(
        UploadAllowanceController(HourlyLimiter(true, 5, store, clock), UploadBans(true, banStore, clock, addresses))
    ).build()

    private fun askFrom(remoteAddress: String, addresses: AddressLists = AddressLists.NONE): Map<*, *> {
        val response = mockMvc(addresses).perform(
            MockMvcRequestBuilders.get("/api/v2/modpacks/upload/allowance").with { request ->
                request.remoteAddr = remoteAddress
                request
            }
        ).andReturn().response
        assertEquals(200, response.status, response.contentAsString)
        return ObjectMapper().readValue(response.contentAsString, Map::class.java)
    }

    @Test
    fun theAskingAddressIsAnsweredUnderTheKeyItsUploadsCountAgainst() {
        repeat(2) { store.record("2001:db8:1:2::/64", on27th("11:30:00")) }

        val allowance = askFrom("2001:db8:1:2::9")

        assertEquals(
            mapOf(
                "enabled" to true, "limit" to 5, "remaining" to 3,
                "resetsAt" to "2027-03-27T12:30:00Z", "retryAfterSeconds" to null,
                "banned" to false, "bannedUntil" to null, "blacklisted" to false
            ),
            allowance
        )
        assertEquals(2, store.records.size, "asking for the allowance used some of it")
    }

    @Test
    fun aBannedAddressIsToldUntilWhen() {
        banStore.ban("2001:db8:1:2::/64", on27th("18:00:00"))

        val allowance = askFrom("2001:db8:1:2::9")

        assertEquals(true, allowance["banned"])
        assertEquals("2027-03-27T18:00:00Z", allowance["bannedUntil"])
    }

    @Test
    fun aBlacklistedAddressIsToldItMayNotUpload() {
        val addresses = AddressLists.of(emptyList(), listOf("80.234.0.0/16"))

        assertEquals(true, askFrom("80.234.1.2", addresses)["blacklisted"])
        assertEquals(false, askFrom("203.0.113.7", addresses)["blacklisted"])
    }

    @Test
    fun aWhitelistedAddressIsNeverToldOfABan() {
        banStore.ban("2001:db8:1:2::/64", on27th("18:00:00"))

        val allowance = askFrom("2001:db8:1:2::9", AddressLists.of(listOf("2001:db8:1:2::9"), emptyList()))

        assertEquals(false, allowance["banned"])
        assertEquals(null, allowance["bannedUntil"])
    }

    /**
     * While the database cannot be read, the allowance route answers 503, as the upload filter does for the same
     * reason, rather than failing with a 500.
     */
    @Test
    fun anUnreadableDatabaseIsAServiceUnavailable() {
        val unreadable = object : UploadBanStore by banStore {
            override fun bannedUntil(clientKey: String, now: Instant): Instant? =
                throw DataAccessResourceFailureException("Timed out while waiting for a server")
        }
        val mockMvc = MockMvcBuilders.standaloneSetup(
            UploadAllowanceController(HourlyLimiter(true, 5, store, clock), UploadBans(true, unreadable, clock, AddressLists.NONE))
        ).build()

        val response = mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/upload/allowance")).andReturn().response

        assertEquals(503, response.status)
    }
}
