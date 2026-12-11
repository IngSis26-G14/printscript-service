package com.snippetsearcher.printscript.printscript.analysis

import com.snippetsearcher.printscript.printscript.dto.ValidationError
import common.io.reporter.DiagnosticReporter
import common.model.diagnostic.Diagnostic

class CollectingDiagnosticReporter : DiagnosticReporter {

    private val diagnostics = mutableListOf<Diagnostic>()

    override fun report(diagnostic: Diagnostic) {

        diagnostics.add(diagnostic)
    }

    fun getDiagnostics(): List<Diagnostic> {

        return diagnostics.toList()
    }

    fun toDto(diagnostic: Diagnostic): ValidationError {

        return ValidationError(
            message = diagnostic.message,
            line = diagnostic.span?.start?.line,
            column = diagnostic.span?.start?.column,
            rule = diagnostic.category.name,
        )
    }
}