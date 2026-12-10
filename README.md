# printscript-service

Source: https://github.com/IngSisG10/printscript-service (commit `fa6d03d62978112e9971e34736d64461fe9803a7`).

Included: Result DTOs and Spring Boot application/health endpoint.

## Configure manually

1. Choose your own PrintScript lexer/parser/interpreter/common/formatter/linter artifacts and versions.
2. Configure the artifact repository and credentials if required.
3. Implement the engine service and wire execute/verify/format/rule-list controllers. The upstream service depends on Grupo10 library artifacts and was deliberately omitted.

No Docker, credentials, authentication configuration, deployment workflows or monitoring agents were copied.

Organization repository: https://github.com/IngSis26-G14/printscript-service
