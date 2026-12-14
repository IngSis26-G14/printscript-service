# printscript-service

Source: https://github.com/IngSisG10/printscript-service (commit `fa6d03d62978112e9971e34736d64461fe9803a7`).

Included: Result DTOs and Spring Boot application/health endpoint.

## Configure manually

1. Choose your own PrintScript lexer/parser/interpreter/common/formatter/linter artifacts and versions.
2. Configure the artifact repository and credentials if required.
3. Implement the engine service and wire execute/verify/format/rule-list controllers. The upstream service depends on Grupo10 library artifacts and was deliberately omitted.

No Docker, credentials, authentication configuration, deployment workflows or monitoring agents were copied.

Organization repository: https://github.com/IngSis26-G14/printscript-service

## V12 interactive execution

`PrintScriptExecutionService.executeProgram` runs one PrintScript program with supplied input and output interfaces. Batch `POST /api/printscript/execute` still uses predefined inputs and returns println output without readInput prompts. Interactive execution uses `InteractiveExecutionIO` to wait for input and emit ordered events; `InteractiveExecutionSessionManager` admits bounded interpreter workers, enforces deadlines, and cancels sessions. The interpreter resumes the same execution after each input.

The plain JSON WebSocket endpoint is `/internal/printscript/execution`. It is disabled by default and intended for internal service communication. An `X-API-Key` header matching `services.api-key` is required during the HTTP handshake. A missing or incorrect key is rejected before upgrade; enabling the endpoint with a blank configured key fails startup. Do not put the key in a URL or expose it to browser clients.

A connection owns at most one execution. Client commands are:

- `{"type":"START","version":"1.1","content":"println(1);"}` starts the program. Supported versions are `1.0` and `1.1`; source is limited to 100,000 characters.
- `{"type":"INPUT","requestId":1,"value":"answer"}` answers the current input request. Empty strings are accepted; input is limited to 4,096 characters and cannot contain a line break. Stale request IDs are rejected.
- `{"type":"CANCEL"}` cancels the execution.

The server streams `OUTPUT` events with `text`, `INPUT_REQUIRED` events with prompt `text` and `requestId`, then exactly one terminal event: `COMPLETED`, `FAILED`, `CANCELLED`, or `TIMED_OUT`. Failure events may include validation diagnostics in `errors`. Protocol violations close the connection. A terminal event is followed by connection closure. Disconnecting also cancels the associated execution.

| Property | Default | Purpose |
| --- | --- | --- |
| `app.execution.websocket.enabled` | `false` | Enables the internal endpoint |
| `app.execution.websocket.max-connections` | `16` | Maximum simultaneous WebSocket connections, including idle connections |
| `app.execution.websocket.start-timeout-ms` | `10000` | Time allowed to send START |
| `app.execution.interactive.max-sessions` | `8` | Maximum admitted interpreter sessions |
| `app.execution.interactive.input-timeout-ms` | `60000` | Deadline for each input request |
| `app.execution.interactive.max-duration-ms` | `300000` | Overall execution deadline |
| `services.api-key` | empty | Expected handshake key, supplied through `SERVICE_API_KEY` |

Incoming WebSocket messages are limited to 1 MiB. Connection and execution capacity are separate. Cancellation is cooperative: a worker retains interpreter capacity until it actually exits. The interpreter uses one output interface for prompts and println output, so the adapter briefly buffers the most recent write to identify a following readInput prompt. Sessions are in memory; distributed recovery and reconnection are not supported.

For the bundled Tomcat WebSocket transport, blocking sends and close handshakes are configured with five-second timeouts. A disconnected or slow client cancels its interpreter immediately; a connection slot remains occupied until its transport pump exits. The interactive adapter bounds queued events and output, while the transport uses a bounded worker queue. The Tomcat timeout behavior should be checked with the production connector, proxy and network conditions before enabling the endpoint; a different servlet container requires its own equivalent write-timeout configuration.
