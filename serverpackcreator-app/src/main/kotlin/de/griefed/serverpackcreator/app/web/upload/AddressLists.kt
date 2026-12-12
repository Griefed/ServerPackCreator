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
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.net.InetAddress

/**
 * The whitelist and the blacklist of upload addresses: a whitelisted address is never banned, a blacklisted one may
 * never upload. Where both lists name an address, the narrower entry decides and the blacklist wins a tie. An address
 * is read as [ClientKey] reads it, but matched whole: an IPv6 entry is not widened to the /64 its uploads count under.
 */
class AddressLists(
    private val whitelist: List<AddressRange>,
    private val blacklist: List<AddressRange>
) {

    /** Where an address stands on the two lists. */
    enum class Standing { WHITELISTED, BLACKLISTED, UNLISTED }

    /**
     * Where [remoteAddress] stands. A value that is no address literal, which a servlet container never hands over, is
     * unlisted.
     */
    fun standingOf(remoteAddress: String): Standing {
        val address = ClientKey.addressOf(remoteAddress) ?: return Standing.UNLISTED
        val whitelisted = whitelist.narrowestMatch(address)
        val blacklisted = blacklist.narrowestMatch(address)
        return when {
            blacklisted != null && (whitelisted == null || blacklisted >= whitelisted) -> Standing.BLACKLISTED
            whitelisted != null -> Standing.WHITELISTED
            else -> Standing.UNLISTED
        }
    }

    /** The prefix length of the narrowest entry holding [address], or `null` when none does. */
    private fun List<AddressRange>.narrowestMatch(address: InetAddress): Int? =
        filter { it.contains(address) }.maxOfOrNull { it.prefixLength }

    /** Reading the lists from the webservice's settings. */
    companion object {
        private val log by lazy { cachedLoggerOf(AddressLists::class.java) }

        /** No address on either list. */
        val NONE = AddressLists(emptyList(), emptyList())

        /**
         * The lists [whitelist] and [blacklist] spell, entry by entry. An entry that is no address is left out, one
         * with bits set past its prefix is read without them, and one on both lists counts as blacklisted; each is
         * logged, naming the property to fix, and a malformed blacklist entry as an error, since it bars nobody.
         * None of them stops the webservice starting.
         */
        fun of(whitelist: List<String>, blacklist: List<String>): AddressLists {
            val allowed = rangesOf(whitelist, WebserviceConfig.IP_WHITELIST_KEY)
            val barred = rangesOf(blacklist, WebserviceConfig.IP_BLACKLIST_KEY)
            for (range in allowed.intersect(barred.toSet())) {
                log.warn(
                    "$range is in both ${WebserviceConfig.IP_WHITELIST_KEY} and " +
                            "${WebserviceConfig.IP_BLACKLIST_KEY}, so it counts as blacklisted."
                )
            }
            if (allowed.isNotEmpty() || barred.isNotEmpty()) {
                log.info(
                    "Uploads are never banned from ${allowed.joinToString().ifEmpty { "no address" }}, " +
                            "and always refused from ${barred.joinToString().ifEmpty { "no address" }}."
                )
            }
            return AddressLists(allowed, barred)
        }

        /** The ranges [entries] spell, under the property [key]; what is no range is left out and logged. */
        private fun rangesOf(entries: List<String>, key: String): List<AddressRange> =
            entries.mapNotNull { entry ->
                val range = AddressRange.parse(entry)
                if (range == null && key == WebserviceConfig.IP_BLACKLIST_KEY) {
                    log.error(
                        "'$entry' in $key is neither an IP address nor a CIDR range, so it is ignored: the address it " +
                                "was meant to bar may still upload."
                    )
                } else if (range == null) {
                    log.warn("'$entry' in $key is neither an IP address nor a CIDR range, so it is ignored.")
                } else if (range.hostBitsIgnored) {
                    log.warn("'$entry' in $key has bits set past its prefix, which are ignored: it is read as $range.")
                }
                range
            }
    }
}
