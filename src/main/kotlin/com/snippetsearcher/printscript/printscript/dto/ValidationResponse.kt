package com.snippetsearcher.printscript.printscript.dto

data class ValidationResponse(
    val valid: Boolean,
    val errors: List<ValidationError>,
)