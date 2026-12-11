package com.snippetsearcher.printscript.printscript.dto

data class ExecutionResponse(
    val success: Boolean,
    val output: List<String>,
    val errors: List<ValidationError>,
)