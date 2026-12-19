package de.griefed.serverpackcreator.app.web.task

import de.griefed.serverpackcreator.app.web.Scroll
import de.griefed.serverpackcreator.app.web.assertListRoute
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.pageOf
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * Characterization tests pinning the request-mappings and response-shapes of [EventController]
 * with a mocked event-service, using a standalone MockMvc — no Spring context, no MongoDB.
 */
internal class EventControllerTest {
    private val eventService: EventService = mockk()
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(EventController(eventService))
        .build()

    /**
     * Builds a minimal queue-event for stubbing service-responses.
     */
    private fun queueEvent(modPackId: String, status: ModPackStatus): QueueEvent {
        val event = QueueEvent()
        event.modPackId = modPackId
        event.status = status
        event.message = "Test event"
        return event
    }

    /**
     * Pins that all events are served as a JSON-list.
     */
    @Test
    fun allEventsAreServedAsList() {
        every { eventService.loadPage(any()) } answers { pageOf(firstArg(), 1) { queueEvent("modpack1", ModPackStatus.QUEUED) } }
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/events/all"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$[0].modPackId").value("modpack1"))
            .andExpect(MockMvcResultMatchers.jsonPath("$[0].status").value("QUEUED"))
    }

    /** Every event list route, filtered or not, answers one page at a time, newest first, and never reads its events whole. */
    @Test
    fun everyEventListRouteIsPaged() {
        val asked = mutableListOf<Scroll>()
        every { eventService.loadPage(capture(asked)) } answers { pageOf(firstArg(), 250) { queueEvent("m$it", ModPackStatus.QUEUED) } }
        every { eventService.loadPageByModPackId("modpack1", capture(asked)) } answers
                { pageOf(secondArg(), 250) { queueEvent("modpack1", ModPackStatus.QUEUED) } }
        every { eventService.loadPageByServerPackId("serverpack1", capture(asked)) } answers
                { pageOf(secondArg(), 250) { queueEvent("modpack1", ModPackStatus.QUEUED) } }
        every { eventService.loadPageByStatus(ModPackStatus.ERROR, capture(asked)) } answers
                { pageOf(secondArg(), 250) { queueEvent("modpack1", ModPackStatus.ERROR) } }

        for (path in listOf(
            "/api/v2/events/all", "/api/v2/events/allpaginated", "/api/v2/events/modpack/modpack1",
            "/api/v2/events/serverpack/serverpack1", "/api/v2/events/status/ERROR"
        )) {
            mockMvc.assertListRoute(path, asked, EventService.ORDER)
        }
    }

    /**
     * Pins that events are filterable by modpack- and by serverpack-ID.
     */
    @Test
    fun eventsAreServedByModPackAndServerPackId() {
        every { eventService.loadPageByModPackId("modpack1", any()) } answers
                { pageOf(secondArg(), 1) { queueEvent("modpack1", ModPackStatus.CHECKING) } }
        every { eventService.loadPageByServerPackId("serverpack1", any()) } answers
                { pageOf(secondArg(), 0) { queueEvent("modpack1", ModPackStatus.CHECKING) } }
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/events/modpack/modpack1"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$[0].modPackId").value("modpack1"))
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/events/serverpack/serverpack1"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$").isEmpty)
    }

    /**
     * Pins that the status-path-variable is converted to the ModPackStatus-enum for filtering.
     */
    @Test
    fun eventsAreServedByStatus() {
        every { eventService.loadPageByStatus(ModPackStatus.GENERATED, any()) } answers
                { pageOf(secondArg(), 1) { queueEvent("modpack1", ModPackStatus.GENERATED) } }
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/events/status/GENERATED"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$[0].status").value("GENERATED"))
    }
}
