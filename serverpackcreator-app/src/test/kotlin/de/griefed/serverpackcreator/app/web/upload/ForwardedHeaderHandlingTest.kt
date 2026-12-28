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

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.env.MockEnvironment

/**
 * [ForwardedHeaderHandling] answers as Spring Boot 4.2 decides: the strategy property, then the deprecated one, then
 * the cloud platform. A [MockEnvironment] carries no system environment, so a CI host on Kubernetes cannot leak in.
 */
class ForwardedHeaderHandlingTest {

    private fun isOn(vararg properties: Pair<String, String>): Boolean =
        ForwardedHeaderHandling.isOn(MockEnvironment().apply { properties.forEach { setProperty(it.first, it.second) } })

    @Test
    fun offWhenNothingIsConfiguredAndNoCloudPlatformIsDetected() {
        assertFalse(isOn())
    }

    @Test
    fun theConfiguredStrategyDecides() {
        for (strategy in listOf("web-server", "WEB_SERVER", "framework", "FRAMEWORK")) {
            assertTrue(isOn(ForwardedHeaderHandling.STRATEGY_KEY to strategy), strategy)
        }
        for (strategy in listOf("none", "NONE")) {
            assertFalse(isOn(ForwardedHeaderHandling.STRATEGY_KEY to strategy), strategy)
        }
    }

    @Test
    fun theDeprecatedStrategyStillCounts() {
        assertTrue(isOn(ForwardedHeaderHandling.DEPRECATED_STRATEGY_KEY to "native"))
        assertTrue(isOn(ForwardedHeaderHandling.DEPRECATED_STRATEGY_KEY to "framework"))
        assertFalse(isOn(ForwardedHeaderHandling.DEPRECATED_STRATEGY_KEY to "none"))
    }

    @Test
    fun aCloudPlatformTurnsItOnUnlessAStrategySaysOtherwise() {
        assertTrue(isOn("spring.main.cloud-platform" to "kubernetes"))
        assertFalse(isOn("spring.main.cloud-platform" to "kubernetes", ForwardedHeaderHandling.STRATEGY_KEY to "none"))
        assertFalse(isOn("spring.main.cloud-platform" to "none"))
    }

    /** The deprecated property is read as text, so `framework` is refused however it is spelled there. */
    @Test
    fun theFrameworkStrategyIsRefusedUnderTheDeprecatedPropertyHoweverItIsSpelled() {
        val environment = MockEnvironment().withProperty(ForwardedHeaderHandling.DEPRECATED_STRATEGY_KEY, " Framework ")

        val failure = assertThrows(IllegalStateException::class.java) { ForwardedHeaderHandling.refuseFramework(environment) }

        assertTrue(failure.message.orEmpty().startsWith("${ForwardedHeaderHandling.DEPRECATED_STRATEGY_KEY}=framework"))
    }

    /** As in Spring Boot, the strategy property outranks the deprecated one, so a safe strategy there is not refused. */
    @Test
    fun theStrategyPropertyOutranksADeprecatedFramework() {
        val environment = MockEnvironment()
            .withProperty(ForwardedHeaderHandling.STRATEGY_KEY, "web-server")
            .withProperty(ForwardedHeaderHandling.DEPRECATED_STRATEGY_KEY, "framework")

        assertDoesNotThrow { ForwardedHeaderHandling.refuseFramework(environment) }
    }
}
