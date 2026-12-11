package com.snippetsearcher.printscript.printscript.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import tools.jackson.databind.JsonNode

data class CodeAnalysisRequest(

    @field:NotBlank
    val version: String,

    @field:NotBlank
    @field:Size(max = 100_000)
    val content: String,

    @field:Size(max = 50)
    val rules: Map<String, JsonNode> = emptyMap(),
)