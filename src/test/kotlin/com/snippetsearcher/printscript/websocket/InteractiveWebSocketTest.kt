package com.snippetsearcher.printscript.websocket

import com.snippetsearcher.printscript.printscript.service.InteractiveExecutionSessionManager
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.mockito.Mockito
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketSession
import tools.jackson.databind.ObjectMapper

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = ["app.execution.websocket.enabled=true", "services.api-key=test-secret", "app.execution.websocket.start-timeout-ms=500", "app.execution.websocket.max-connections=2"])
class InteractiveWebSocketTest {
    @LocalServerPort var port = 0
    @Autowired lateinit var manager: InteractiveExecutionSessionManager
    @Autowired lateinit var mapper: ObjectMapper
    private val client = HttpClient.newHttpClient()
    private val code = "let name: string = readInput(\"Name?\"); println(\"Hello \" + name); let other: string = readInput(\"Other?\"); println(other);"
    private val terminal = listOf("COMPLETED", "FAILED", "CANCELLED", "TIMED_OUT")
    private class Receiver : WebSocket.Listener {
        val messages = LinkedBlockingQueue<String>()
        val closed = java.util.concurrent.CountDownLatch(1)
        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            messages.add(data.toString()); webSocket.request(1); return null
        }
        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? { closed.countDown(); return null }
        override fun onError(webSocket: WebSocket, error: Throwable) { closed.countDown() }
    }
    private fun connect(key: String? = "test-secret"): Pair<WebSocket, Receiver> {
        val listener = Receiver()
        val builder = client.newWebSocketBuilder()
        if (key != null) builder.header("X-API-Key", key)
        val ws = builder.buildAsync(URI("ws://127.0.0.1:$port/internal/printscript/execution"), listener).get(3, TimeUnit.SECONDS)
        ws.request(1)
        return ws to listener
    }
    private fun send(ws: WebSocket, json: String) { ws.sendText(json, true).get(3, TimeUnit.SECONDS) }
    private fun start(ws: WebSocket, source: String = code) = send(ws, """{"type":"START","version":"1.1","content":${json(source)}}""")
    private fun json(value: String) = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(value)
    private fun next(receiver: Receiver): String = receiver.messages.poll(5, TimeUnit.SECONDS) ?: error("Timed out waiting for event")
    private fun awaitIdle() { val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); while (manager.activeCount() != 0 && System.nanoTime() < end) Thread.sleep(10); assertEquals(0, manager.activeCount()) }
    private fun id(message: String) = Regex("\"requestId\":(\\d+)").find(message)!!.groupValues[1].toLong()

    @Test fun authentication() {
        assertThrows(Exception::class.java) { connect(null) }
        assertThrows(Exception::class.java) { connect("wrong") }
        val (ws, _) = connect(); ws.abort()
    }
    @Test fun interactiveExecution() {
        val source = """println("Welcome!"); let name: string = readInput("Name?"); println("Hello " + name); let age: number = readInput("Age?"); println(age + 1);"""
        val (ws, rx) = connect(); start(ws, source)
        val events = mutableListOf<String>()
        events += next(rx); assertTrue(events.last().contains("Welcome!"))
        events += next(rx); assertTrue(events.last().contains("Name?")); val a = id(events.last())
        send(ws, """{"type":"INPUT","requestId":$a,"value":"Valentin"}""")
        events += next(rx); assertTrue(events.last().contains("Hello Valentin"))
        events += next(rx); assertTrue(events.last().contains("Age?")); val b = id(events.last()); assertNotEquals(a, b)
        send(ws, """{"type":"INPUT","requestId":$b,"value":"25"}""")
        events += next(rx); assertTrue(events.last().contains("26"))
        events += next(rx); assertTrue(events.last().contains("COMPLETED"))
        assertEquals(1, events.count { message -> terminal.any { message.contains("\"$it\"") } })
        assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); assertTrue(rx.messages.isEmpty()); awaitIdle()
    }
    @Test fun cancellation() {
        val (ws, rx) = connect(); start(ws); next(rx); send(ws, """{"type":"CANCEL"}""")
        assertTrue(next(rx).contains("CANCELLED")); assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); assertTrue(rx.messages.isEmpty()); awaitIdle()
    }
    @Test fun malformedJson() {
        val (ws, rx) = connect(); send(ws, "{"); assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); assertTrue(rx.messages.isEmpty()); awaitIdle()
    }
    @Test fun staleIdentifier() {
        val (ws, rx) = connect(); start(ws); val a = id(next(rx)); send(ws, """{"type":"INPUT","requestId":$a,"value":"A"}"""); next(rx); val b = id(next(rx)); assertNotEquals(a,b)
        send(ws, """{"type":"INPUT","requestId":$a,"value":"stale"}"""); assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); awaitIdle()
    }
    @Test fun disconnectCancelsWorker() {
        val (ws, rx) = connect(); start(ws); next(rx); ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(3, TimeUnit.SECONDS); assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); awaitIdle()
    }
    @Test fun startDeadline() {
        val (_, rx) = connect(); assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); awaitIdle()
    }
    @Test fun connectionLimit() {
        val (a, _) = connect(); val (b, _) = connect(); val (c, rx) = connect(); assertTrue(rx.closed.await(5, TimeUnit.SECONDS)); c.abort(); a.abort(); b.abort()
    }
    @Test fun disconnectDuringStartDoesNotOrphanExecution() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val proxy = Mockito.mock(InteractiveExecutionSessionManager::class.java)
        Mockito.`when`(proxy.start(Mockito.anyString(), Mockito.anyString())).thenAnswer { invocation ->
            entered.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            manager.start(invocation.getArgument(0), invocation.getArgument(1))
        }
        val handler = InteractiveWebSocketHandler(proxy, mapper, 1, 10_000)
        val socket = Mockito.mock(WebSocketSession::class.java)
        Mockito.`when`(socket.id).thenReturn("race-socket")
        val caller = Executors.newFixedThreadPool(2)
        try {
            handler.afterConnectionEstablished(socket)
            val startCall = caller.submit { handler.handleMessage(socket, TextMessage("""{"type":"START","version":"1.1","content":${json(code)}}""")) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val closer = caller.submit { handler.afterConnectionClosed(socket, CloseStatus.NORMAL) }
            val field = InteractiveWebSocketHandler::class.java.getDeclaredField("connections").apply { isAccessible = true }
            val connections = field.get(handler) as java.util.concurrent.ConcurrentHashMap<*, *>
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            val state = connections["race-socket"]!!
            val closedField = state.javaClass.getDeclaredField("closed").apply { isAccessible = true }
            val closed = closedField.get(state) as java.util.concurrent.atomic.AtomicBoolean
            while (!closed.get() && System.nanoTime() < deadline) Thread.onSpinWait()
            assertTrue(closed.get())
            release.countDown()
            closer.get(5, TimeUnit.SECONDS)
            startCall.get(5, TimeUnit.SECONDS)
            awaitIdle()
        } finally {
            release.countDown()
            caller.shutdownNow()
            handler.shutdown()
        }
    }

    @Test fun startDeadlineIsCancelledAfterStartAndCleanup() {
        val handler = InteractiveWebSocketHandler(manager, mapper, 1, 10_000)
        val socket = Mockito.mock(WebSocketSession::class.java)
        Mockito.`when`(socket.id).thenReturn("deadline-socket")
        try {
            handler.afterConnectionEstablished(socket)
            val timersField = InteractiveWebSocketHandler::class.java.getDeclaredField("timers").apply { isAccessible = true }
            val timers = timersField.get(handler) as java.util.concurrent.ScheduledThreadPoolExecutor
            assertEquals(1, timers.queue.size)
            handler.handleMessage(socket, TextMessage("""{"type":"START","version":"1.1","content":${json(code)}}"""))
            assertEquals(0, timers.queue.size)
            handler.afterConnectionClosed(socket, CloseStatus.NORMAL)
            awaitIdle()
        } finally { handler.shutdown() }
    }

    @Test fun rejectedPumpCancelsExecution() {
        val handler = InteractiveWebSocketHandler(manager, mapper, 1, 10_000)
        val socket = Mockito.mock(WebSocketSession::class.java)
        Mockito.`when`(socket.id).thenReturn("rejected-pump")
        try {
            handler.afterConnectionEstablished(socket)
            val field = InteractiveWebSocketHandler::class.java.getDeclaredField("pumps").apply { isAccessible = true }
            (field.get(handler) as java.util.concurrent.ThreadPoolExecutor).shutdownNow()
            handler.handleMessage(socket, TextMessage("""{"type":"START","version":"1.1","content":${json(code)}}"""))
            awaitIdle()
            Mockito.verify(socket).close()
        } finally { handler.shutdown() }
    }

}
