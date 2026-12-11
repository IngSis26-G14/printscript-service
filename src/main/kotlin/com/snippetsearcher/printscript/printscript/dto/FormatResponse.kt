package com.snippetsearcher.printscript.printscript.dto

data class FormatResponse(
    val success: Boolean,
    val formattedCode: String?,
    val errors: List<ValidationError>,
)