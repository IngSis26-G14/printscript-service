package com.snippetsearcher.printscript.printscript.service

import com.snippetsearcher.printscript.printscript.analysis.CollectingDiagnosticReporter
import com.snippetsearcher.printscript.printscript.analysis.JsonRulesConfigReader
import com.snippetsearcher.printscript.printscript.dto.CodeAnalysisRequest
import com.snippetsearcher.printscript.printscript.dto.LintResponse
import common.io.reader.input.InputReader
import common.model.diagnostic.category.Configuration
import lexer.PrintScriptLexer
import linter.LinterRunner
import linter.PrintScriptLinter
import parser.PrintScriptParser
import validator.PrintScriptValidator
import org.springframework.stereotype.Service

@Service
class PrintScriptLintingService(
    private val validationService: PrintScriptValidationService,
) {

    fun lint(
        request: CodeAnalysisRequest,
    ): LintResponse {

        // 1. Validate the source code
        val validation = validationService.validate(
            content = request.content,
            version = request.version,
        )

        if (!validation.valid) {

            return LintResponse(
                success = false,
                compliant = false,
                violations = emptyList(),
                errors = validation.errors,
            )
        }

        // 2. Provide source code
        val source = object : InputReader {

            override fun read(): Sequence<Char> {

                return request.content.asSequence()
            }
        }

        // 3. Prepare configuration
        val config = JsonRulesConfigReader(
            request.rules
        )

        // 4. Prepare diagnostic reporter
        val reporter = CollectingDiagnosticReporter()

        // 5. Create linter runner
        val runner = LinterRunner(
            PrintScriptLexer(),
            PrintScriptParser(),
            PrintScriptValidator(),
            PrintScriptLinter(),
        )

        // 6. Execute linting
        runner.run(
            version = request.version,
            source = source,
            config = config,
            reporter = reporter,
        )

        // 7. Separate configuration errors
        // from coding-rule violations
        val diagnostics = reporter.getDiagnostics()

        val errors = diagnostics
            .filter { it.category == Configuration }
            .map { reporter.toDto(it) }

        val violations = diagnostics
            .filter { it.category != Configuration }
            .map { reporter.toDto(it) }

        // 8. Return analysis result
        return LintResponse(
            success = errors.isEmpty(),
            compliant = errors.isEmpty() &&
                    violations.isEmpty(),
            violations = violations,
            errors = errors,
        )
    }
}