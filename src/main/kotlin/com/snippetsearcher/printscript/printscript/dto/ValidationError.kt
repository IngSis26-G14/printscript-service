package com.snippetsearcher.printscript.printscript.dto

data class ValidationError(
    val message: String,
    val line: Int?,
    val column: Int?,
    val rule: String,
)