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
package de.griefed.serverpackcreator.app.web.scheduling

import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.reset.ResetService
import de.griefed.serverpackcreator.app.web.reset.ResetTimer
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.Banner
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.config.CronTask
import org.springframework.scheduling.config.ScheduledTaskHolder
import org.springframework.scheduling.support.SimpleTriggerContext
import java.io.File
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import kotlin.io.path.writeText

/**
 * How [ResetSchedule] comes to exist, asked of a real Spring application over the property files the webservice reads.
 *
 * The condition decides whether the bean exists before anything runs, so a condition that cannot see a property
 * source silently means a reset that never happens. These boot only the schedule and its condition, through
 * [WebService.configLocationArgument], and check that the condition and the `@Scheduled` placeholder see the same
 * values: the shipped default, and a user's override.
 */
class ResetScheduleWiringTest {

    @TempDir
    lateinit var tempDir: Path

    /** The schedule, its condition, the timer and the scheduler, and nothing else of the application. */
    @Configuration
    @EnableScheduling
    @Import(ResetSchedule::class, ResetTimer::class)
    class ScheduleOnly {
        @Bean
        fun resetService(): ResetService = mockk(relaxed = true)
    }

    private fun start(vararg args: String): ConfigurableApplicationContext =
        SpringApplicationBuilder(ScheduleOnly::class.java)
            .web(WebApplicationType.NONE)
            .bannerMode(Banner.Mode.OFF)
            .logStartupInfo(false)
            .run(*args)

    private fun hasSchedule(context: ConfigurableApplicationContext) =
        context.getBeanNamesForType(ResetSchedule::class.java).isNotEmpty()

    /** The cron expressions the scheduler registered. */
    private fun scheduledCrons(context: ConfigurableApplicationContext): List<String> =
        context.getBeansOfType(ScheduledTaskHolder::class.java).values
            .flatMap { holder -> holder.scheduledTasks }
            .map { scheduled -> scheduled.task }
            .filterIsInstance<CronTask>()
            .map { task -> task.expression }

    /**
     * The shipped `serverpackcreator.properties`, copied out of the classpath. `-api`'s jar and its other artefacts can
     * each carry a copy; they must agree, or there is no single shipped default to test against.
     */
    private fun shippedProperties(): File {
        val shipped = javaClass.classLoader.getResources("serverpackcreator.properties").toList()
            .filter { url -> !url.toString().contains("/resources/test/") }
        val contents = shipped.map { url -> url.openStream().use { it.readBytes() } }
        assertTrue(contents.isNotEmpty(), "no shipped serverpackcreator.properties on the classpath")
        assertTrue(contents.all { it.contentEquals(contents.first()) }, "the shipped copies differ: $shipped")
        return tempDir.resolve("shipped-serverpackcreator.properties").toFile().apply { writeBytes(contents.first()) }
    }

    @Test
    fun aDisabledResetIsNeitherCreatedNorValidated() {
        start(
            "--${WebserviceConfig.RESET_ENABLED_KEY}=false",
            "--${WebserviceConfig.RESET_SCHEDULE_KEY}=not a cron"
        ).use { context ->
            assertTrue(!hasSchedule(context), "a disabled reset was created")
        }
    }

    @Test
    fun anEnabledResetWithAnInvalidCronFailsAtStartupNamingTheKey() {
        val failure = assertThrows<Exception> {
            start(
                "--${WebserviceConfig.RESET_ENABLED_KEY}=true",
                "--${WebserviceConfig.RESET_SCHEDULE_KEY}=not a cron"
            ).close()
        }

        val messages = generateSequence(failure as Throwable) { it.cause }.mapNotNull { it.message }.toList()
        assertTrue(
            messages.any { it.contains(WebserviceConfig.RESET_SCHEDULE_KEY) },
            "the startup failure does not name the property to fix: $messages"
        )
    }

    @Test
    fun anEnabledResetOnSpringsDisabledCronStartsAndSchedulesNothing() {
        start(
            "--${WebserviceConfig.RESET_ENABLED_KEY}=true",
            "--${WebserviceConfig.RESET_SCHEDULE_KEY}=-"
        ).use { context ->
            assertTrue(hasSchedule(context))
            assertEquals(emptyList<String>(), scheduledCrons(context))
        }
    }

    @Test
    fun theConditionSeesTheShippedDefault() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }
        val locations = WebService.configLocationArgument(
            shippedProperties(), tempDir.resolve("overrides.properties").toFile(), userHome
        )

        start(locations).use { context ->
            assertEquals("false", context.environment.getProperty(WebserviceConfig.RESET_ENABLED_KEY))
            assertEquals("0 0 0 * * *", context.environment.getProperty(WebserviceConfig.RESET_SCHEDULE_KEY))
            assertTrue(!hasSchedule(context), "the shipped default enabled the reset")
            assertEquals(emptyList<String>(), scheduledCrons(context))
        }
    }

    @Test
    fun theConditionAndTheScheduleSeeAUsersOverride() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }
        File(userHome, "serverpackcreator.properties").toPath().writeText(
            "${WebserviceConfig.RESET_ENABLED_KEY}=true\n${WebserviceConfig.RESET_SCHEDULE_KEY}=0 15 3 * * *\n"
        )
        val locations = WebService.configLocationArgument(
            shippedProperties(), tempDir.resolve("overrides.properties").toFile(), userHome
        )

        start(locations).use { context ->
            assertTrue(hasSchedule(context), "the override enabled the reset, but the condition did not see it")
            assertEquals(listOf("0 15 3 * * *"), scheduledCrons(context))
        }
    }

    /**
     * The countdown's next reset and the scheduler's own trigger must name the same instant, including on the days the
     * clocks change. The trigger takes its zone from the clock it is asked with, and the scheduler's clock is in the
     * JVM's default zone, so this sets that to Europe/Berlin and uses 02:30, a time that does not exist on the day the
     * clocks go forward.
     */
    @Test
    fun theTimerAgreesWithTheSchedulersOwnTriggerAcrossDaylightSavingTime() {
        val defaultZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            start(
                "--${WebserviceConfig.RESET_ENABLED_KEY}=true",
                "--${WebserviceConfig.RESET_SCHEDULE_KEY}=0 30 2 * * *"
            ).use { context ->
                val trigger = context.getBeansOfType(ScheduledTaskHolder::class.java).values
                    .flatMap { holder -> holder.scheduledTasks }
                    .map { scheduled -> scheduled.task }
                    .filterIsInstance<CronTask>()
                    .single().trigger
                for (at in listOf(
                    "2027-03-27T12:00:00Z", "2027-03-28T00:45:00Z", "2027-03-28T12:00:00Z",
                    "2027-10-30T12:00:00Z", "2027-10-31T00:45:00Z", "2027-10-31T12:00:00Z"
                )) {
                    val clock = Clock.fixed(Instant.parse(at), ZoneId.systemDefault())
                    val timer = ResetTimer(true, "0 30 2 * * *", clock)
                    assertEquals(trigger.nextExecution(SimpleTriggerContext(clock)), timer.nextReset(), "at $at")
                }
                val systemClock = Clock.systemDefaultZone()
                assertEquals(
                    trigger.nextExecution(SimpleTriggerContext(systemClock)),
                    context.getBean(ResetTimer::class.java).nextReset(),
                    "the timer Spring built does not read the property and zone the scheduler does"
                )
            }
        } finally {
            TimeZone.setDefault(defaultZone)
        }
    }
}
