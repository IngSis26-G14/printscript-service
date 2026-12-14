
package com.snippetsearcher.printscript.printscript.execution

import com.snippetsearcher.printscript.printscript.dto.ValidationError
import com.snippetsearcher.printscript.printscript.service.ProgramExecutionResult
import common.io.reader.input.InputReader
import common.io.writer.OutputWriter
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

enum class InteractiveEventType {
    OUTPUT, INPUT_REQUIRED, COMPLETED, FAILED, CANCELLED, TIMED_OUT,
}

data class InteractiveExecutionEvent(
    val type: InteractiveEventType,
    val text: String? = null,
    val requestId: Long? = null,
    val errors: List<ValidationError> = emptyList(),
)

class InteractiveExecutionStopped :
    RuntimeException("Interactive execution stopped")

/** One instance per execution; one interpreter thread and one event consumer. */
class InteractiveExecutionIO(
    private val inputTimeoutMillis: Long = 60_000,
    private val maxEvents: Int = 1_000,
    private val maxOutputCharacters: Int = 100_000,
    private val maxInputCharacters: Int = 4_096,
) {
    init {
        require(inputTimeoutMillis in 1..300_000)
        require(maxEvents in 1..10_000)
        require(maxOutputCharacters in 1..1_000_000)
        require(maxInputCharacters in 1..100_000)
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val events = ArrayDeque<InteractiveExecutionEvent>()

    private var terminal = false
    private var pendingPrompt: String? = null
    private var waitingRequest: Long? = null
    private var acceptedInput: String? = null
    private var nextRequestId = 0L
    private var emitted = 0
    private var outputCharacters = 0L

    val input: InputReader = object : InputReader {
        override fun read(): Sequence<Char> =
            readLine().asSequence()
    }

    val output: OutputWriter = object : OutputWriter {

        override fun write(input: Sequence<String>) {
            input.forEach { value ->
                lock.withLock {
                    ensureRunning()
                    accountCharacters(value)

                    emit(
                        InteractiveExecutionEvent(
                            InteractiveEventType.OUTPUT,
                            value,
                        )
                    )
                }
            }
        }

        override fun writePrompt(prompt: String) {
            lock.withLock {
                ensureRunning()

                check(
                    pendingPrompt == null &&
                            waitingRequest == null &&
                            acceptedInput == null
                ) {
                    "Another input request is already pending"
                }

                accountCharacters(prompt)
                pendingPrompt = prompt
            }
        }
    }

    fun submitInput(requestId: Long, value: String): Boolean =
        lock.withLock {
            if (
                terminal ||
                waitingRequest != requestId ||
                value.length > maxInputCharacters ||
                '\n' in value ||
                '\r' in value
            ) return@withLock false

            acceptedInput = value
            waitingRequest = null

            changed.signalAll()
            true
        }

    fun drainEvents(
        waitMillis: Long = 0,
    ): List<InteractiveExecutionEvent> = lock.withLock {
        require(waitMillis in 0..30_000)

        var remaining = TimeUnit.MILLISECONDS.toNanos(waitMillis)

        while (events.isEmpty() && !terminal && remaining > 0) {
            remaining = changed.awaitNanos(remaining)
        }

        val drained = events.toList()
        events.clear()
        drained
    }

    fun isTerminal(): Boolean =
        lock.withLock { terminal }

    fun finish(result: ProgramExecutionResult) =
        lock.withLock {
            if (terminal) return@withLock

            stop(
                InteractiveExecutionEvent(
                    type = if (result.success) {
                        InteractiveEventType.COMPLETED
                    } else {
                        InteractiveEventType.FAILED
                    },
                    errors = result.errors.take(100),
                )
            )
        }

    fun cancel(): Boolean = lock.withLock {
        if (terminal) return@withLock false

        stop(
            InteractiveExecutionEvent(
                InteractiveEventType.CANCELLED,
            )
        )

        true
    }

    fun expire(): Boolean = lock.withLock {
        if (terminal) return@withLock false

        stop(
            InteractiveExecutionEvent(
                InteractiveEventType.TIMED_OUT,
                "Execution deadline exceeded",
            )
        )

        true
    }

    fun fail(): Boolean = lock.withLock {
        if (terminal) return@withLock false

        stop(
            InteractiveExecutionEvent(
                InteractiveEventType.FAILED,
                "Execution failed",
            )
        )

        true
    }

    private fun readLine(): String = lock.withLock {
        ensureRunning()

        check(
            waitingRequest == null &&
                    acceptedInput == null
        )

        val prompt = checkNotNull(pendingPrompt) {
            "Input requested without a prompt"
        }

        pendingPrompt = null

        val requestId = ++nextRequestId
        waitingRequest = requestId

        emit(
            InteractiveExecutionEvent(
                InteractiveEventType.INPUT_REQUIRED,
                prompt,
                requestId,
            )
        )

        var remaining =
            TimeUnit.MILLISECONDS.toNanos(inputTimeoutMillis)

        try {
            while (
                !terminal &&
                acceptedInput == null &&
                remaining > 0
            ) {
                remaining = changed.awaitNanos(remaining)
            }
        } catch (_: InterruptedException) {
            if (!terminal) {
                stop(
                    InteractiveExecutionEvent(
                        InteractiveEventType.CANCELLED,
                    )
                )
            }

            Thread.currentThread().interrupt()
            throw InteractiveExecutionStopped()
        }

        ensureRunning()

        if (acceptedInput == null) {
            stop(
                InteractiveExecutionEvent(
                    InteractiveEventType.TIMED_OUT,
                    "Input deadline exceeded",
                )
            )

            throw InteractiveExecutionStopped()
        }

        checkNotNull(acceptedInput).also {
            acceptedInput = null
        }
    }

    private fun accountCharacters(value: String) {
        if (outputCharacters + value.length > maxOutputCharacters) {
            failLimit("Output character limit exceeded")
        }

        outputCharacters += value.length
    }

    private fun emit(event: InteractiveExecutionEvent) {
        if (emitted >= maxEvents) {
            failLimit("Output event limit exceeded")
        }

        emitted++
        events.addLast(event)
        changed.signalAll()
    }

    private fun failLimit(message: String): Nothing {
        stop(
            InteractiveExecutionEvent(
                InteractiveEventType.FAILED,
                message,
            )
        )

        throw InteractiveExecutionStopped()
    }

    private fun ensureRunning() {
        if (terminal) {
            throw InteractiveExecutionStopped()
        }
    }

    // Caller holds the lock. Terminal events have a reserved slot.
    private fun stop(event: InteractiveExecutionEvent) {
        terminal = true
        pendingPrompt = null
        waitingRequest = null
        acceptedInput = null

        events.addLast(event)
        changed.signalAll()
    }
}
