package com.snippetsearcher.printscript.printscript.service

import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionEvent
import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionIO
import com.snippetsearcher.printscript.printscript.execution.InteractiveExecutionStopped
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class InteractiveExecutionUnavailable : RuntimeException("Interactive execution capacity unavailable")

/** A connection owns this handle. No global lookup or cross-session input routing. */
class InteractiveExecutionSession internal constructor(
    val id: UUID,
    internal val io: InteractiveExecutionIO,
) {
    private val workerLock = Any()
    private var worker: Thread? = null

    fun submitInput(requestId: Long, value: String): Boolean = io.submitInput(requestId, value)
    fun drainEvents(waitMillis: Long = 0): List<InteractiveExecutionEvent> = io.drainEvents(waitMillis)
    fun isTerminal(): Boolean = io.isTerminal()

    fun cancel(): Boolean = stop(io::cancel)

    internal fun expire(): Boolean = stop(io::expire)

    private fun stop(action: () -> Boolean): Boolean {
        if (!action()) return false
        // Only interrupt a thread while it still belongs to this session.
        synchronized(workerLock) { worker?.interrupt() }
        return true
    }

    internal fun attachWorker() {
        synchronized(workerLock) {
            check(worker == null)
            worker = Thread.currentThread()
        }
    }

    internal fun detachWorker() {
        synchronized(workerLock) { worker = null }
    }
}

@Service
class InteractiveExecutionSessionManager(
    private val engine: PrintScriptExecutionService,
    @Value("\${app.execution.interactive.max-sessions:8}")
    private val maxSessions: Int = 8,
    @Value("\${app.execution.interactive.input-timeout-ms:60000}")
    private val inputTimeoutMillis: Long = 60_000,
    @Value("\${app.execution.interactive.max-duration-ms:300000}")
    private val maxDurationMillis: Long = 300_000,
) : AutoCloseable {
    init {
        require(maxSessions in 1..64)
        require(inputTimeoutMillis in 1..300_000)
        require(maxDurationMillis in 1..900_000)
    }

    private val logger = LoggerFactory.getLogger(javaClass)
    private val gate = Any()
    private val active = mutableSetOf<InteractiveExecutionSession>()
    private var closed = false

    // Admission is separately bounded by active.size. The bounded queue only
    // bridges the short interval between a worker's cleanup and its next task.
    private val workers = ThreadPoolExecutor(
        maxSessions, maxSessions, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(maxSessions),
        namedThreads("interactive-worker"),
    )
    private val deadlines = ScheduledThreadPoolExecutor(1, namedThreads("interactive-deadline")).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }

    fun activeCount(): Int = synchronized(gate) { active.size }

    /** Starts a new interpreter with its own input/output state and absolute deadline. */
    fun start(content: String, version: String): InteractiveExecutionSession {
        require(content.isNotBlank() && content.length <= 100_000)
        require(version.isNotBlank() && version.length <= 32)

        return synchronized(gate) {
            if (closed || active.size >= maxSessions) throw InteractiveExecutionUnavailable()

            val session = InteractiveExecutionSession(
                UUID.randomUUID(), InteractiveExecutionIO(inputTimeoutMillis = inputTimeoutMillis),
            )
            active.add(session)
            var deadline: java.util.concurrent.ScheduledFuture<*>? = null
            try {
                val timer = deadlines.schedule(
                    { session.expire() }, maxDurationMillis, TimeUnit.MILLISECONDS,
                )
                deadline = timer
                workers.execute {
                    session.attachWorker()
                    try {
                        if (!session.isTerminal()) {
                            val result = engine.executeProgram(content, version, session.io.input, session.io.output)
                            session.io.finish(result)
                        }
                    } catch (_: InteractiveExecutionStopped) {
                        // The adapter has already emitted a terminal event.
                    } catch (failure: Exception) {
                        logger.warn("Interactive execution {} failed: {}", session.id, failure.javaClass.simpleName)
                        session.io.fail()
                    } finally {
                        // Even unexpected errors must not leave a client waiting forever.
                        session.detachWorker()
                        timer.cancel(false)
                        session.io.fail() // no-op after any terminal event
                        synchronized(gate) { active.remove(session) }
                    }
                }
                session
            } catch (failure: RuntimeException) {
                deadline?.cancel(false)
                session.io.fail()
                active.remove(session)
                throw failure
            }
        }
    }

    @PreDestroy
    override fun close() {
        val sessions = synchronized(gate) {
            if (closed) return
            closed = true
            active.toList()
        }
        sessions.forEach { it.cancel() }
        // Let admitted tasks reach their finally blocks, even if cancelled
        // before starting. No new work can be admitted after closed=true.
        workers.shutdown()
        deadlines.shutdownNow()
    }

    private fun namedThreads(prefix: String): ThreadFactory {
        val sequence = AtomicInteger()
        return ThreadFactory { task ->
            Thread(task, "$prefix-${sequence.incrementAndGet()}").apply { isDaemon = true }
        }
    }
}
