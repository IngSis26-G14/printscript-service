package com.snippetsearcher.printscript.websocket

import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry
import org.springframework.web.socket.server.HandshakeInterceptor
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.http.HttpStatus
import java.security.MessageDigest

@Configuration
@EnableWebSocket
@ConditionalOnProperty(name = ["app.execution.websocket.enabled"], havingValue = "true")
class InteractiveWebSocketConfiguration(
    private val handler: InteractiveWebSocketHandler,
    @Value("\${services.api-key:}") private val apiKey: String,
) : WebSocketConfigurer {
    init { require(apiKey.isNotBlank()) { "Internal WebSocket API key must be configured" } }

    override fun registerWebSocketHandlers(registry: WebSocketHandlerRegistry) {
        registry.addHandler(handler, "/internal/printscript/execution").addInterceptors(object : HandshakeInterceptor {
            override fun beforeHandshake(request: ServerHttpRequest, response: ServerHttpResponse, wsHandler: org.springframework.web.socket.WebSocketHandler, attributes: MutableMap<String, Any>): Boolean {
                val supplied = request.headers.getFirst("X-API-Key")
                val valid = supplied != null && MessageDigest.isEqual(apiKey.toByteArray(Charsets.UTF_8), supplied.toByteArray(Charsets.UTF_8))
                if (!valid) response.setStatusCode(HttpStatus.UNAUTHORIZED)
                return valid
            }
            override fun afterHandshake(request: ServerHttpRequest, response: ServerHttpResponse, wsHandler: org.springframework.web.socket.WebSocketHandler, exception: Exception?) = Unit
        })
    }
}
