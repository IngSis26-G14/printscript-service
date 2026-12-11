package com.snippetsearcher.printscript.printscript.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class ExecutionRequest(

    @field:NotBlank
    val version: String,

    @field:NotBlank
    @field:Size(max = 100_000)
    val content: String,

    @field:Size(max = 1000)
    val inputs: List<String> = emptyList(),
)