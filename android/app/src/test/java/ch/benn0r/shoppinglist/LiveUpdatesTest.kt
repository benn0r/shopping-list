package ch.benn0r.shoppinglist

import ch.benn0r.shoppinglist.data.ServerEvent
import ch.benn0r.shoppinglist.data.ServerEventParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUpdatesTest {
    private fun parse(stream: String): Pair<List<ServerEvent>, ServerEventParser> {
        val parser = ServerEventParser()
        val events = stream.split("\n").map { it.removeSuffix("\r") }.mapNotNull(parser::consume)
        return events to parser
    }

    @Test
    fun parsesTheServersEvents() {
        val stream = """
            retry: 5000

            id: 1
            event: ready
            data: {"tenantId":"t1"}

            : ping

            id: 2
            event: item.created
            data: {"item":{"id":"i1","listId":"l1","label":"Milk","iconStatus":"pending"}}

            id: 3
            event: item.deleted
            data: {"id":"i1","listId":"l1"}

            id: 4
            event: list.deleted
            data: {"id":"l2"}

            id: 5
            event: list.updated
            data: {"list":{"id":"l3","name":"Party"}}


        """.trimIndent()
        val (events, parser) = parse(stream)
        assertEquals(listOf("ready", "item.created", "item.deleted", "list.deleted", "list.updated"), events.map { it.name })
        assertEquals(listOf(null, "l1", "l1", "l2", "l3"), events.map { it.listID })
        assertEquals("Party", events.last().listName)
        assertEquals("5", parser.lastEventID)
        assertEquals(5000L, parser.retryMillis)
    }

    @Test
    fun joinsDataLinesAndDefaultsTheEventName() {
        val (events, _) = parse("data: first\r\ndata:second\r\n\r\n")
        assertEquals(listOf(ServerEvent("message", "first\nsecond")), events)
    }

    @Test
    fun ignoresEventsWithoutData() {
        val (events, parser) = parse("id: 7\nevent: ping\n\n")
        assertTrue(events.isEmpty())
        assertEquals("7", parser.lastEventID)
    }
}
