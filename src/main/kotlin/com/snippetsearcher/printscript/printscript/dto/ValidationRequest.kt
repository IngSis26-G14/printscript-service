package com.snippetsearcher.printscript.printscript.dto

import jakarta.validation.constraints.NotBlank

data class ValidationRequest(
    @field:NotBlank
    val version: String,

    val content: String,
)