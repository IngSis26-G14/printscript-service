package com.snippetsearcher.printscript.service

import com.snippetsearcher.printscript.printscript.execution.InteractiveEventType
import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionEvent
import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionIO
import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionStopped
import com.snippetsearcher.printscript.printscript.service.PrintScriptExecutionService
import com.snippetsearcher.printscript.printscript.service.PrintScriptValidationService
import com.snippetsearcher.printscript.printscript.service.ProgramExecutionResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InteractiveExecutionIOTest {
    private val engine = PrintScriptExecutionService(PrintScriptValidationService())

    @Test
    fun `interpreter resumes the same execution for two inputs`() {
        val io = InteractiveExecutionIO(inputTimeoutMillis = 10_000)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val code = """
                println("Welcome!");
                let a: number = readInput("First?");
                println(a);
                let b: number = readInput("Second?");
                println(a + b);
            """.trimIndent()
            val future = executor.submit {
                io.finish(engine.executeProgram(code, "1.1", io.input, io.output))
            }
            val first = collectUntil(io, InteractiveEventType.INPUT_REQUIRED)
            assertEquals(listOf("Welcome!", "First?"), first.map { it.text })
            assertEquals(InteractiveEventType.OUTPUT, first.first().type)
            val firstId = requireNotNull(first.last().requestId)
            assertFalse(io.submitInput(firstId + 1, "9"))
            assertTrue(io.submitInput(firstId, "2"))
            assertFalse(io.submitInput(firstId, "99"))

            val second = collectUntil(io, InteractiveEventType.INPUT_REQUIRED)
            assertEquals(listOf("2", "Second?"), second.map { it.text })
            val secondId = requireNotNull(second.last().requestId)
            assertTrue(secondId > firstId)
            assertFalse(io.submitInput(firstId, "99"))
            assertTrue(io.submitInput(secondId, "3"))

            val end = collectUntil(io, InteractiveEventType.COMPLETED)
            assertEquals(listOf(InteractiveEventType.OUTPUT, InteractiveEventType.COMPLETED), end.map { it.type })
            assertEquals("5", end.first().text)
            future.get(5, TimeUnit.SECONDS)
            assertTrue(io.isTerminal())
            assertFalse(io.submitInput(secondId, "4"))
        } finally {
            io.cancel()
            executor.shutdownNow()
        }
    }

    @Test
    fun `empty input is accepted but unsolicited oversized and multiline input are rejected`() {
        val io = InteractiveExecutionIO(inputTimeoutMillis = 10_000, maxInputCharacters = 3)
        val executor = Executors.newSingleThreadExecutor()
        try {
            assertFalse(io.submitInput(1, "x"))
            val future = executor.submit<String> {
                io.output.writePrompt("")
                io.input.read().joinToString("")
            }
            val prompt = collectUntil(io, InteractiveEventType.INPUT_REQUIRED).single()
            val id = requireNotNull(prompt.requestId)
            assertEquals("", prompt.text)
            assertFalse(io.submitInput(id, "abcd"))
            assertFalse(io.submitInput(id, "a\nb"))
            assertTrue(io.submitInput(id, ""))
            assertEquals("", future.get(5, TimeUnit.SECONDS))
        } finally {
            io.cancel()
            executor.shutdownNow()
        }
    }

    @Test
    fun `input timeout emits exactly one terminal event`() {
        val io = InteractiveExecutionIO(inputTimeoutMillis = 50)
        io.output.writePrompt("Input?")
        assertThrows(InteractiveExecutionStopped::class.java) { io.input.read() }
        assertEquals(
            listOf(InteractiveEventType.INPUT_REQUIRED, InteractiveEventType.TIMED_OUT),
            io.drainEvents().map { it.type },
        )
        io.finish(ProgramExecutionResult(true, emptyList()))
        assertFalse(io.cancel())
        assertTrue(io.drainEvents().isEmpty())
    }

    @Test
    fun `cancellation wakes the blocked reader`() {
        val io = InteractiveExecutionIO(inputTimeoutMillis = 10_000)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit<Boolean> {
                io.output.writePrompt("Input?")
                try {
                    io.input.read()
                    false
                } catch (_: InteractiveExecutionStopped) {
                    true
                }
            }
            val request = collectUntil(io, InteractiveEventType.INPUT_REQUIRED).single()
            assertTrue(io.cancel())
            assertTrue(future.get(5, TimeUnit.SECONDS))
            assertEquals(InteractiveEventType.CANCELLED, io.drainEvents().single().type)
            assertFalse(io.submitInput(requireNotNull(request.requestId), "late"))
            assertFalse(io.cancel())
        } finally {
            io.cancel()
            executor.shutdownNow()
        }
    }

    @Test
    fun `character limit stops output and reserves a terminal event`() {
        val io = InteractiveExecutionIO(maxOutputCharacters = 4)
        assertThrows(InteractiveExecutionStopped::class.java) { io.output.write(sequenceOf("12345")) }
        assertEquals(InteractiveEventType.FAILED, io.drainEvents().single().type)
        assertTrue(io.isTerminal())
    }

    @Test
    fun `event limit is cumulative even when events are drained`() {
        val io = InteractiveExecutionIO(maxEvents = 1)

        io.output.write(sequenceOf("one"))

        assertEquals(
            "one",
            io.drainEvents().single().text,
        )

        assertThrows(InteractiveExecutionStopped::class.java) {
            io.output.write(sequenceOf("two"))
        }

        assertEquals(
            InteractiveEventType.FAILED,
            io.drainEvents().single().type,
        )
    }

    @Test
    fun `normal completion preserves emitted output and cannot be repeated`() {
        val io = InteractiveExecutionIO()
        io.output.write(sequenceOf("last"))
        io.finish(ProgramExecutionResult(true, emptyList()))
        io.finish(ProgramExecutionResult(true, emptyList()))
        assertEquals(
            listOf(InteractiveEventType.OUTPUT, InteractiveEventType.COMPLETED),
            io.drainEvents().map { it.type },
        )
        assertTrue(io.drainEvents().isEmpty())
    }

    @Test
    fun `invalid source produces a terminal failure with diagnostics`() {
        val io = InteractiveExecutionIO()
        io.finish(engine.executeProgram("let x: number = ;", "1.1", io.input, io.output))
        val event = io.drainEvents().single()
        assertEquals(InteractiveEventType.FAILED, event.type)
        assertTrue(event.errors.isNotEmpty())
    }

    private fun collectUntil(io: InteractiveExecutionIO, type: InteractiveEventType): List<InteractiveExecutionEvent> {
        val result = mutableListOf<InteractiveExecutionEvent>()
        repeat(5) {
            result += io.drainEvents(1_000)
            if (result.any { it.type == type }) return result
            if (result.any { it.type in setOf(
                    InteractiveEventType.COMPLETED, InteractiveEventType.FAILED,
                    InteractiveEventType.CANCELLED, InteractiveEventType.TIMED_OUT,
                ) }) error("Unexpected terminal events: $result")
        }
        error("Did not receive $type: $result")
    }

    @Test
    fun `output is available immediately before completion`() {
        val io = InteractiveExecutionIO()

        io.output.write(sequenceOf("Hello"))

        val event = io.drainEvents().single()

        assertEquals(InteractiveEventType.OUTPUT, event.type)
        assertEquals("Hello", event.text)
        assertFalse(io.isTerminal())

        io.cancel()
    }

    @Test
    fun `several outputs are immediately available in order`() {
        val io = InteractiveExecutionIO()

        io.output.write(sequenceOf("one", "two", "three"))

        val events = io.drainEvents()

        assertEquals(
            listOf("one", "two", "three"),
            events.map { it.text },
        )

        assertTrue(
            events.all { it.type == InteractiveEventType.OUTPUT }
        )

        io.cancel()
    }

    @Test
    fun `cancellation preserves already emitted output`() {
        val io = InteractiveExecutionIO()

        io.output.write(sequenceOf("Before cancellation"))
        io.cancel()

        val events = io.drainEvents()

        assertEquals(
            listOf(
                InteractiveEventType.OUTPUT,
                InteractiveEventType.CANCELLED,
            ),
            events.map { it.type },
        )

        assertEquals("Before cancellation", events.first().text)
    }

    @Test
    fun `prompt respects output character limit`() {
        val io = InteractiveExecutionIO(
            maxOutputCharacters = 4,
        )

        assertThrows(InteractiveExecutionStopped::class.java) {
            io.output.writePrompt("12345")
        }

        assertEquals(
            InteractiveEventType.FAILED,
            io.drainEvents().single().type,
        )
    }

    @Test
    fun `prompt is not emitted as ordinary output`() {
        val io = InteractiveExecutionIO()

        io.output.writePrompt("Name?")

        assertTrue(io.drainEvents().isEmpty())
        assertFalse(io.submitInput(1, "Ada"))

        io.cancel()
    }
}
