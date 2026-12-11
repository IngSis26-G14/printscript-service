package com.snippetsearcher.printscript.printscript.dto

data class LintResponse(
    val success: Boolean,
    val compliant: Boolean,
    val violations: List<ValidationError>,
    val errors: List<ValidationError>,
)