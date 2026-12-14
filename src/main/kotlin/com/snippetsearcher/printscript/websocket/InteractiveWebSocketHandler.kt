package com.snippetsearcher.printscript.websocket

import com.snippetsearcher.printscript.printscript.service.InteractiveExecutionSession
import com.snippetsearcher.printscript.printscript.service.InteractiveExecutionSessionManager
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.TextWebSocketHandler
import tools.jackson.databind.ObjectMapper
import jakarta.annotation.PreDestroy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ScheduledFuture
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession
import org.apache.tomcat.websocket.Constants

@Component
@ConditionalOnProperty(name = ["app.execution.websocket.enabled"], havingValue = "true")
class InteractiveWebSocketHandler(
    private val manager: InteractiveExecutionSessionManager,
    private val mapper: ObjectMapper,
    @Value("\${app.execution.websocket.max-connections:16}") private val maxConnections: Int,
    @Value("\${app.execution.websocket.start-timeout-ms:10000}") private val startTimeoutMs: Long,
) : TextWebSocketHandler() {
    init { require(maxConnections in 1..256); require(startTimeoutMs in 1..300_000) }
    private class Connection(val socket: WebSocketSession) {
        val closed = AtomicBoolean()
        @Volatile var execution: InteractiveExecutionSession? = null
        val writeLock = Any()
        val stateLock = Any()
        var startDeadline: ScheduledFuture<*>? = null
        var pumpScheduled = false
    }
    private val connections = ConcurrentHashMap<String, Connection>()
    private val gate = Any()
    private val pumps = ThreadPoolExecutor(maxConnections, maxConnections, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(maxConnections)) { task -> Thread(task, "websocket-events").apply { isDaemon = true } }
    private val timers = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }

    override fun afterConnectionEstablished(session: WebSocketSession) {
        session.textMessageSizeLimit = 1024 * 1024
        (session as? StandardWebSocketSession)?.nativeSession?.userProperties?.apply {
            put(Constants.BLOCKING_SEND_TIMEOUT_PROPERTY, 5_000L)
            put(Constants.SESSION_CLOSE_TIMEOUT_PROPERTY, 5_000L)
        }
        val connection = Connection(session)
        synchronized(gate) {
            if (connections.size >= maxConnections) { session.close(CloseStatus.SERVICE_OVERLOAD); return }
            connections[session.id] = connection
        }
        synchronized(connection.stateLock) {
            if (!connection.closed.get()) {
                try {
                    connection.startDeadline = timers.schedule({
                        synchronized(connection.stateLock) {
                            if (connection.execution == null) cleanup(connection)
                        }
                    }, startTimeoutMs, TimeUnit.MILLISECONDS)
                } catch (failure: RuntimeException) { cleanup(connection) }
            }
        }
    }

    override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
        val connection = connections[session.id] ?: return
        if (message.payloadLength > 1024 * 1024) { cleanup(connection); return }
        try {
            val node = mapper.readTree(message.payload)
            when (node.path("type").asText()) {
                "START" -> {
                    if (connection.execution != null) throw IllegalArgumentException()
                    val content = node.path("content").asText()
                    val version = node.path("version").asText()
                    if (content.isBlank() || content.length > 100_000 || version != "1.0" && version != "1.1") throw IllegalArgumentException()
                    synchronized(connection.stateLock) {
                        if (connection.closed.get() || connection.execution != null) throw IllegalArgumentException()
                        val execution = manager.start(content, version)
                        connection.execution = execution
                        connection.startDeadline?.cancel(false)
                        connection.startDeadline = null
                        try { connection.pumpScheduled = true; pumps.execute { pump(connection, execution) } }
                        catch (failure: RuntimeException) { connection.pumpScheduled = false; cleanup(connection); throw failure }
                    }
                }
                "INPUT" -> {
                    val id = node.path("requestId")
                    val value = node.path("value")
                    if (!id.isIntegralNumber || !value.isTextual || !checkNotNull(connection.execution).submitInput(id.longValue(), value.asText())) throw IllegalArgumentException()
                }
                "CANCEL" -> checkNotNull(connection.execution).cancel()
                else -> throw IllegalArgumentException()
            }
        } catch (_: Exception) { cleanup(connection) }
    }

    private fun pump(connection: Connection, execution: InteractiveExecutionSession) {
        try {
            while (!connection.closed.get()) {
                for (event in execution.drainEvents(1000)) {
                    synchronized(connection.writeLock) {
                        if (connection.closed.get()) return
                        connection.socket.sendMessage(TextMessage(mapper.writeValueAsString(event)))
                    }
                    if (event.type.name in setOf("COMPLETED", "FAILED", "CANCELLED", "TIMED_OUT")) { cleanup(connection); return }
                }
            }
        } catch (_: Exception) { cleanup(connection) }
        finally { connections.remove(connection.socket.id, connection); runCatching { connection.socket.close() } }
    }

    private fun cleanup(connection: Connection) {
        if (!connection.closed.compareAndSet(false, true)) return
        synchronized(connection.stateLock) {
            connection.startDeadline?.cancel(false)
            connection.startDeadline = null
            connection.execution?.cancel()
            if (!connection.pumpScheduled) {
                connections.remove(connection.socket.id, connection)
                runCatching { connection.socket.close() }
            }
        }
    }

    override fun afterConnectionClosed(session: WebSocketSession, status: CloseStatus) { connections[session.id]?.let(::cleanup) }
    override fun handleTransportError(session: WebSocketSession, exception: Throwable) { connections[session.id]?.let(::cleanup) }
    @PreDestroy fun shutdown() { connections.values.toList().forEach(::cleanup); timers.shutdownNow(); pumps.shutdownNow() }
}
