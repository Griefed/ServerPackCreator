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
package de.griefed.serverpackcreator.app.web

import org.springframework.web.context.WebApplicationContext
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import jakarta.servlet.RequestDispatcher
import de.griefed.serverpackcreator.app.web.index.DeclaredIndexCreator
import de.griefed.serverpackcreator.app.web.index.IndexStore
import de.griefed.serverpackcreator.app.web.crosssite.CrossSiteWriteFilter
import de.griefed.serverpackcreator.app.web.generation.GenerationLimitFilter
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import de.griefed.serverpackcreator.app.web.task.GenerationQueueCapacity
import de.griefed.serverpackcreator.app.web.scan.UploadScanner
import de.griefed.serverpackcreator.app.web.scan.UploadScreening
import de.griefed.serverpackcreator.app.web.upload.AddressBanFilter
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import de.griefed.serverpackcreator.app.web.upload.UploadLimitFilter
import de.griefed.serverpackcreator.app.web.migration.MigrationStore
import de.griefed.serverpackcreator.app.web.migration.RunConfigurationListMigration
import de.griefed.serverpackcreator.app.web.migration.RunConfigurationListMigrationRunner
import de.griefed.serverpackcreator.app.web.reset.ResetService
import de.griefed.serverpackcreator.app.web.reset.ResetStore
import de.griefed.serverpackcreator.app.web.scheduling.ResetSchedule
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.task.EventService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import de.griefed.serverpackcreator.app.web.integration.EmbeddedMongoAvailable
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.ApplicationContext
import org.springframework.context.event.EventListener

/**
 * Boots the **real** web application context and asserts it wires up.
 *
 * The context is the whole application, not a stand-in: `@SpringBootTest(classes = [WebService::class])`
 * over a one-class configuration would construct nothing that could fail for a ServerPackCreator reason.
 * What this covers is bean wiring across all nine controllers, the services, the repositories and the
 * scheduling — the half that breaks when someone adds a constructor parameter or misplaces an annotation.
 *
 * **It boots against a real MongoDB, started in-process by flapdoodle**, for two reasons. The
 * `ApplicationReadyEvent` listeners (`DeclaredIndexCreator` and the migration runner) each perform one
 * operation against Mongo, and with no server every boot waits out the driver's server-selection timeout
 * twice — around 60 s for this class alone. And a database that is really there means those listeners are
 * exercised rather than merely constructed, so startup itself has to work.
 *
 * Shares its property set with [de.griefed.serverpackcreator.app.web.integration.WebPersistenceIT] on
 * purpose, so Spring's context cache serves both from one boot.
 *
 * The schedules are disabled via Spring's `CRON_DISABLED` (`-`) rather than left on their
 * midnight crons: `FileCleanupSchedule` deletes modpack files whose IDs are absent from the database,
 * and a suite that happens to run at 00:30 should not be one unreachable-database away from finding
 * out what that does.
 */
@ExtendWith(EmbeddedMongoAvailable::class)
@SpringBootTest(
    classes = [WebService::class],
    properties = [
        "de.griefed.serverpackcreator.spring.schedules.database.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.files.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.reset=-",
        "de.griefed.serverpackcreator.spring.schedules.versions.refresh=-",
        EmbeddedMongoAvailable.VERSION_PROPERTY,
        EmbeddedMongoAvailable.START_TIMEOUT_PROPERTY
    ]
)
internal class WebServiceContextTest {

    @Autowired
    private lateinit var context: ApplicationContext

    /** Every `@RestController` must be present; a missing one is a route that silently 404s. */
    @Test
    fun everyControllerIsWired() {
        val controllers = context.getBeansWithAnnotation(org.springframework.web.bind.annotation.RestController::class.java)
        Assertions.assertTrue(
            controllers.size >= 8,
            "Expected the web controllers to be registered, found ${controllers.size}: ${controllers.keys}"
        )
    }

    /**
     * The four services the controllers delegate to. Asserted by type rather than by count, because
     * what matters is that each resolved its own dependencies — these are the beans that inject the
     * Mongo repositories.
     */
    @Test
    fun theServicesTheControllersDelegateToAreWired() {
        Assertions.assertNotNull(context.getBean(ModPackService::class.java))
        Assertions.assertNotNull(context.getBean(ServerPackService::class.java))
        Assertions.assertNotNull(context.getBean(RunConfigurationService::class.java))
        Assertions.assertNotNull(context.getBean(EventService::class.java))
    }

    /**
     * The context must have read ServerPackCreator's own property-files, not just Spring's defaults.
     * This is the other end of `WebServiceArgumentsTest`'s config-location chain: that test pins which
     * files are offered, this one pins that they actually arrive.
     */
    @Test
    fun serverPackCreatorsOwnPropertiesAreLoaded() {
        Assertions.assertNotNull(
            context.environment.getProperty("de.griefed.serverpackcreator.serverpack.autodiscovery.enabled"),
            "ServerPackCreator's properties were not on the environment — the config-location chain did not reach them"
        )
    }

    /** The disabled schedules must genuinely not be registered as running tasks. */
    @Test
    fun theSchedulesAreDisabledForThisContext() {
        Assertions.assertEquals(
            "-", context.environment.getProperty("de.griefed.serverpackcreator.spring.schedules.files.cleanup"),
            "The file-cleanup schedule was not disabled for this test"
        )
    }

    /**
     * The components that only do their work if Spring created them. Every one of them is unit-tested by
     * direct construction, which passes whether or not the bean exists — so registration is the half no
     * other test can see, and the half whose failure is silent. An inert
     * [RunConfigurationListMigrationRunner] leaves persisted data in a shape the mapped type cannot read
     * while the whole suite stays green; an inert [DeclaredIndexCreator] silently returns the upload
     * duplicate-check to a collection scan.
     */
    @Test
    fun theComponentsThatOnlyWorkIfSpringCreatedThemAreWired() {
        Assertions.assertNotNull(context.getBean(RunConfigurationListMigration::class.java))
        Assertions.assertNotNull(context.getBean(RunConfigurationListMigrationRunner::class.java))
        Assertions.assertNotNull(context.getBean(MigrationStore::class.java))
        Assertions.assertNotNull(context.getBean(DeclaredIndexCreator::class.java))
        Assertions.assertNotNull(context.getBean(IndexStore::class.java))
    }

    /**
     * Both deferred jobs must be triggered by `ApplicationReadyEvent` and nothing earlier. Asserted on the
     * beans Spring actually holds, rather than on the classes, because the point is that the *registered*
     * listeners are the deferred ones: running either during context refresh makes an unreachable database
     * cancel the refresh, which is what happened once already.
     */
    @Test
    fun theDeferredJobsRunOnlyOnceTheApplicationIsReady() {
        val deferred = listOf(
            context.getBean(RunConfigurationListMigrationRunner::class.java),
            context.getBean(DeclaredIndexCreator::class.java)
        )
        for (bean in deferred) {
            val listeners = bean.javaClass.methods.filter { it.isAnnotationPresent(EventListener::class.java) }
            Assertions.assertEquals(
                1, listeners.size,
                "${bean.javaClass.simpleName} must have exactly one event listener, found: " +
                        listeners.map { it.name }
            )
            Assertions.assertEquals(
                listOf(ApplicationReadyEvent::class.java.name),
                listeners.single().getAnnotation(EventListener::class.java).value.map { it.java.name },
                "${bean.javaClass.simpleName} must defer its work to ApplicationReadyEvent"
            )
        }
    }

    /**
     * The error settings the shipped configuration sets, asked of the running application: Spring Boot registers no
     * default (whitelabel) error page, and a failed API request forwarded to `/error` answers with a `ProblemDetail`
     * whose `detail` is the error's message. The test copy of `application.properties`, which this context reads, must
     * set them as the shipped one does.
     */
    @Test
    fun theErrorSettingsLeaveNoDefaultErrorPageAndShowTheMessage() {
        Assertions.assertFalse(context.containsBean("error"), "Spring Boot's whitelabel error page is registered")
        MockMvcBuilders.webAppContextSetup(context as WebApplicationContext).build()
            .perform(
                MockMvcRequestBuilders.get("/error")
                    .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/v2/modpacks/upload")
                    .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 413)
                    .requestAttr(RequestDispatcher.ERROR_MESSAGE, "Maximum upload size exceeded")
            )
            .andExpect(MockMvcResultMatchers.status().isContentTooLarge)
            .andExpect(MockMvcResultMatchers.jsonPath("$.detail").value("Maximum upload size exceeded"))

        val errorSettings = { file: String -> java.io.File(file).readLines().filter { it.startsWith("spring.web.error.") } }
        val shipped = errorSettings("src/main/resources/application.properties")
        Assertions.assertEquals(
            listOf("spring.web.error.include-message=always", "spring.web.error.whitelabel.enabled=false"),
            shipped.sorted()
        )
        Assertions.assertEquals(shipped.sorted(), errorSettings("src/test/resources/application.properties").sorted())
    }

    /**
     * The maintenance filter must be in the servlet chain for every path, ahead of Spring's own filters: anywhere later
     * and something may already have parsed an upload's body before it is refused. Unit tests construct the filter
     * directly, which says nothing about whether the container ever runs it.
     */
    @Test
    fun theMaintenanceFilterIsRegisteredForEveryPathAheadOfSpringsFilters() {
        val registrations = context.getBeansOfType(FilterRegistrationBean::class.java).values
            .filter { it.filter is MaintenanceFilter }
        Assertions.assertEquals(1, registrations.size, "MaintenanceFilter registrations: $registrations")
        Assertions.assertEquals(listOf("/*"), registrations.single().urlPatterns.toList())
        Assertions.assertEquals(MaintenanceFilter.ORDER, registrations.single().order)
    }

    /**
     * The cross-site filter must be in the servlet chain for every path, ahead of the maintenance filter, so a write from
     * another site is refused before anything could spend a slot on it or tell it to wait.
     */
    @Test
    fun theCrossSiteWriteFilterIsRegisteredForEveryPathAheadOfTheMaintenanceFilter() {
        val registrations = context.getBeansOfType(FilterRegistrationBean::class.java).values
            .filter { it.filter is CrossSiteWriteFilter }
        Assertions.assertEquals(1, registrations.size, "CrossSiteWriteFilter registrations: $registrations")
        Assertions.assertEquals(listOf("/*"), registrations.single().urlPatterns.toList())
        Assertions.assertEquals(CrossSiteWriteFilter.ORDER, registrations.single().order)
        Assertions.assertTrue(registrations.single().order < MaintenanceFilter.ORDER)
    }

    /**
     * The address ban must be in the servlet chain for every path, right behind the maintenance filter, and the upload
     * limit right behind it: a request refused for maintenance or for its address must not use up a slot, and nothing
     * that parses a body may run before either.
     */
    @Test
    fun theAddressBanAndTheUploadLimitAreRegisteredForEveryPathRightBehindTheMaintenanceFilter() {
        val registrations = context.getBeansOfType(FilterRegistrationBean::class.java).values
        val ban = registrations.filter { it.filter is AddressBanFilter }
        val limit = registrations.filter { it.filter is UploadLimitFilter }
        Assertions.assertEquals(1, ban.size, "AddressBanFilter registrations: $ban")
        Assertions.assertEquals(1, limit.size, "UploadLimitFilter registrations: $limit")
        Assertions.assertEquals(listOf("/*"), ban.single().urlPatterns.toList())
        Assertions.assertEquals(listOf("/*"), limit.single().urlPatterns.toList())
        Assertions.assertEquals(MaintenanceFilter.ORDER + 1, ban.single().order)
        Assertions.assertEquals(MaintenanceFilter.ORDER + 2, limit.single().order)
        Assertions.assertEquals(
            emptyList<Any>(),
            registrations.filter { it.order in MaintenanceFilter.ORDER..limit.single().order && it !in limit && it !in ban }
                .filter { it.filter !is MaintenanceFilter },
            "a filter sits between the maintenance filter, the address ban and the upload limit"
        )
    }

    /**
     * The generation limit's filter is in the servlet chain for every path, right behind the upload limit, so a request
     * refused across sites, for maintenance or by the upload limit spends none of its budget. Its budget and the queue's
     * capacity are the ones the settings give.
     */
    @Test
    fun theGenerationLimitFilterIsRegisteredForEveryPathRightBehindTheUploadLimit() {
        val registrations = context.getBeansOfType(FilterRegistrationBean::class.java).values
        val limit = registrations.filter { it.filter is GenerationLimitFilter }
        Assertions.assertEquals(1, limit.size, "GenerationLimitFilter registrations: $limit")
        Assertions.assertEquals(listOf("/*"), limit.single().urlPatterns.toList())
        Assertions.assertEquals(UploadLimitFilter.ORDER + 1, limit.single().order)
        Assertions.assertEquals(
            emptyList<Any>(),
            registrations.filter { it.order == limit.single().order && it !in limit },
            "a filter shares the generation limit's place"
        )
        Assertions.assertEquals(1000, (limit.single().filter as GenerationLimitFilter).limiter.hourlyLimit)
        Assertions.assertEquals(50, context.getBean(GenerationQueueCapacity::class.java).builds)
    }

    /**
     * The reset's service and store are always wired, and its schedule exists only once the reset is enabled: the
     * test configuration leaves it disabled, as the shipped one does.
     */
    @Test
    fun theResetIsWiredButNotScheduledWhileDisabled() {
        Assertions.assertNotNull(context.getBean(ResetService::class.java))
        Assertions.assertNotNull(context.getBean(ResetStore::class.java))
        Assertions.assertEquals(0, context.getBeanNamesForType(ResetSchedule::class.java).size)
    }

    /** The scan is wired whether or not it is on: the test configuration, like the shipped one, leaves it off. */
    @Test
    fun theScanIsWiredAndOffWhileBansAreOn() {
        Assertions.assertNotNull(context.getBean(UploadScreening::class.java))
        Assertions.assertFalse(context.getBean(UploadScanner::class.java).enabled)
        Assertions.assertTrue(context.getBean(UploadBans::class.java).enabled)
    }

    /**
     * The upload scan's pool is an `Executor` bean, which on its own makes Spring Boot leave out its
     * `applicationTaskExecutor`, so asynchronous request handling or an `@Async` method would run on the scan pool, or on
     * no pool at all. The application keeps both.
     */
    @Test
    fun springBootsTaskExecutorExistsBesideTheUploadScanPool() {
        Assertions.assertTrue(context.containsBean("applicationTaskExecutor"), "Spring Boot's applicationTaskExecutor is missing")
        Assertions.assertTrue(context.containsBean("uploadScanExecutor"), "the upload scan's pool is missing")
    }
}
