package dev.natiyoni.tena

import dev.natiyoni.tena.core.AuthException
import dev.natiyoni.tena.data.AskEvent
import dev.natiyoni.tena.data.ServerClient
import dev.natiyoni.tena.ui.AnswerState
import dev.natiyoni.tena.ui.next
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ServerClientTest {
    private val server = MockWebServer()

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.close()

    private suspend fun ask(body: String, code: Int = 200): List<AskEvent> {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
        return ServerClient(server.url("/").toString(), "code").ask("fever?", "am").toList()
    }

    private val passages = """{"passages":[{"id":"fever","title":"Fever","text":"37.5","page":4,"source":{"title":"Booklet","url":"https://example.org"}}]}"""

    @Test
    fun `reads a streamed answer`() = runTest {
        val events = ask("event: danger\ndata: {}\n\nevent: text\ndata: {\"text\":\"ትኩሳት \"}\n\nevent: text\ndata: {\"text\":\"37.5\"}\n\nevent: done\ndata: $passages\n\n")
        assertEquals(AskEvent.Danger, events.first())
        val state = events.fold(AnswerState(running = true)) { s, e -> s.next(e) }
        assertEquals("ትኩሳት 37.5", state.text)
        assertEquals("fever", state.passages?.single()?.id)
        assertEquals(false, state.running)
    }

    @Test
    fun `a withdrawn answer clears the text already shown`() = runTest {
        val events = ask("event: text\ndata: {\"text\":\"Give 5 ml\"}\n\nevent: extracts\ndata: ${passages.dropLast(1)},\"reason\":\"no_citation\"}\n\n")
        val state = events.fold(AnswerState(running = true)) { s, e -> s.next(e) }
        assertEquals("", state.text)
        assertNotNull(state.message)
        assertEquals(1, state.passages?.size)
    }

    @Test
    fun `a refused code is not treated as a bad connection`() = runTest {
        assertTrue(runCatching { ask("", 401) }.exceptionOrNull() is AuthException)
    }
}
