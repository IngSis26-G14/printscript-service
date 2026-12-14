package com.snippetsearcher.printscript.service

import com.snippetsearcher.printscript.printscript.execution.InteractiveEventType
import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionEvent
import com.snippetsearcher.printscript.printscript.service.InteractiveExecutionSession
import com.snippetsearcher.printscript.printscript.service.InteractiveExecutionSessionManager
import com.snippetsearcher.printscript.printscript.service.InteractiveExecutionUnavailable
import com.snippetsearcher.printscript.printscript.service.PrintScriptExecutionService
import com.snippetsearcher.printscript.printscript.service.PrintScriptValidationService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InteractiveExecutionSessionManagerTest {
    private val engine = PrintScriptExecutionService(PrintScriptValidationService())
    private val interactiveCode = """
        let name: string = readInput("Name?");
        println("Hello " + name);
    """.trimIndent()

    @Test
    fun `session completes and releases its worker`() {
        manager().use { manager ->
            val session = manager.start(interactiveCode, "1.1")
            val request = until(session, InteractiveEventType.INPUT_REQUIRED).last()
            assertTrue(session.submitInput(requireNotNull(request.requestId), "Valen"))
            val end = until(session, InteractiveEventType.COMPLETED)
            assertEquals(listOf("Hello Valen"), end.filter { it.type == InteractiveEventType.OUTPUT }.map { it.text })
            assertTrue(session.isTerminal())
            assertFalse(session.cancel())
            awaitEmpty(manager)
        }
    }

    @Test
    fun `capacity rejects new work until the admitted worker exits`() {
        manager(maxSessions = 1).use { manager ->
            val session = manager.start(interactiveCode, "1.1")
            until(session, InteractiveEventType.INPUT_REQUIRED)
            assertEquals(1, manager.activeCount())
            assertThrows(InteractiveExecutionUnavailable::class.java) { manager.start(interactiveCode, "1.1") }
            assertTrue(session.cancel())
            until(session, InteractiveEventType.CANCELLED)
            awaitEmpty(manager)
            val next = manager.start("println(42);", "1.1")
            assertEquals("42", until(next, InteractiveEventType.COMPLETED).first().text)
            awaitEmpty(manager)
        }
    }

    @Test
    fun `simultaneous sessions isolate input and output`() {
        manager().use { manager ->
            val first = manager.start(interactiveCode, "1.1")
            val second = manager.start(interactiveCode, "1.1")
            assertNotEquals(first.id, second.id)
            val request1 = requireNotNull(until(first, InteractiveEventType.INPUT_REQUIRED).last().requestId)
            val request2 = requireNotNull(until(second, InteractiveEventType.INPUT_REQUIRED).last().requestId)
            assertTrue(second.submitInput(request2, "Second"))
            assertEquals("Hello Second", until(second, InteractiveEventType.COMPLETED).first().text)
            assertFalse(first.isTerminal())
            assertTrue(first.submitInput(request1, "First"))
            assertEquals("Hello First", until(first, InteractiveEventType.COMPLETED).first().text)
            awaitEmpty(manager)
        }
    }

    @Test
    fun `absolute deadline terminates a waiting program`() {
        manager(maxDurationMillis = 300).use { manager ->
            val session = manager.start(interactiveCode, "1.1")
            val events = until(session, InteractiveEventType.TIMED_OUT)
            assertEquals("Execution deadline exceeded", events.last().text)
            assertTrue(session.isTerminal())
            assertFalse(session.submitInput(1, "late"))
            assertFalse(session.cancel())
            awaitEmpty(manager)
        }
    }

    @Test
    fun `input deadline is independent of the overall deadline`() {
        manager(inputTimeoutMillis = 100).use { manager ->
            val session = manager.start(interactiveCode, "1.1")
            val events = until(session, InteractiveEventType.TIMED_OUT)
            assertEquals("Input deadline exceeded", events.last().text)
            awaitEmpty(manager)
        }
    }

    @Test
    fun `validation failure emits diagnostics and releases capacity`() {
        manager(maxSessions = 1).use { manager ->
            val session = manager.start("let a: number = ;", "1.1")
            assertTrue(until(session, InteractiveEventType.FAILED).last().errors.isNotEmpty())
            awaitEmpty(manager)
            assertThrows(IllegalArgumentException::class.java) { manager.start(" ", "1.1") }
            assertEquals(0, manager.activeCount())
        }
    }

    @Test
    fun `shutdown cancels active sessions and rejects further starts`() {
        manager().use { manager ->
            val session = manager.start(interactiveCode, "1.1")
            until(session, InteractiveEventType.INPUT_REQUIRED)
            manager.close()
            until(session, InteractiveEventType.CANCELLED)
            assertThrows(InteractiveExecutionUnavailable::class.java) { manager.start(interactiveCode, "1.1") }
            awaitEmpty(manager)
        }
    }

    @Test
    fun `concurrent starts cannot exceed the admission limit`() {
        manager(maxSessions = 2).use { manager ->
            val callers = Executors.newFixedThreadPool(8)
            val gate = CountDownLatch(1)
            try {
                val attempts = List(8) {
                    callers.submit<InteractiveExecutionSession?> {
                        gate.await()
                        try { manager.start(interactiveCode, "1.1") }
                        catch (_: InteractiveExecutionUnavailable) { null }
                    }
                }
                gate.countDown()
                val accepted = attempts.mapNotNull { it.get(5, TimeUnit.SECONDS) }
                assertEquals(2, accepted.size)
                assertEquals(2, manager.activeCount())
                accepted.forEach { it.cancel() }
                awaitEmpty(manager)
            } finally {
                gate.countDown()
                callers.shutdownNow()
            }
        }
    }

    private fun manager(
        maxSessions: Int = 2,
        inputTimeoutMillis: Long = 10_000,
        maxDurationMillis: Long = 30_000,
    ) = InteractiveExecutionSessionManager(engine, maxSessions, inputTimeoutMillis, maxDurationMillis)

    private fun until(session: InteractiveExecutionSession, target: InteractiveEventType): List<InteractiveExecutionEvent> {
        val events = mutableListOf<InteractiveExecutionEvent>()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < end) {
            events.addAll(session.drainEvents(100))
            if (events.any { it.type == target }) return events
            if (session.isTerminal()) {
                events.addAll(session.drainEvents())
                if (events.any { it.type == target }) return events
                error("Unexpected terminal events: $events")
            }
        }
        error("Timed out waiting for $target: $events")
    }

    private fun awaitEmpty(manager: InteractiveExecutionSessionManager) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (manager.activeCount() != 0 && System.nanoTime() < end) Thread.sleep(5)
        assertEquals(0, manager.activeCount())
    }
}
