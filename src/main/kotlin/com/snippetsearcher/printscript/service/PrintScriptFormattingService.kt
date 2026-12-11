package com.snippetsearcher.printscript.printscript.service

import com.snippetsearcher.printscript.printscript.analysis.CollectingDiagnosticReporter
import com.snippetsearcher.printscript.printscript.analysis.JsonRulesConfigReader
import com.snippetsearcher.printscript.printscript.dto.CodeAnalysisRequest
import com.snippetsearcher.printscript.printscript.dto.FormatResponse
import common.io.reader.input.InputReader
import common.io.writer.OutputWriter
import common.model.diagnostic.severity.Error
import formatter.FormatterRunner
import formatter.PrintScriptFormatter
import lexer.PrintScriptLexer
import parser.PrintScriptParser
import org.springframework.stereotype.Service

@Service
class PrintScriptFormattingService(
    private val validationService: PrintScriptValidationService,
) {

    fun format(
        request: CodeAnalysisRequest,
    ): FormatResponse {

        // 1. Validate the original source code
        val validation = validationService.validate(
            content = request.content,
            version = request.version,
        )

        if (!validation.valid) {

            return FormatResponse(
                success = false,
                formattedCode = null,
                errors = validation.errors,
            )
        }

        // 2. Provide source code
        val source = object : InputReader {

            override fun read(): Sequence<Char> {

                return request.content.asSequence()
            }
        }

        // 3. Prepare formatted output
        val formattedCode = StringBuilder()

        val target = object : OutputWriter {

            override fun write(input: Sequence<String>) {

                input.forEach { fragment ->

                    formattedCode.append(fragment)
                }
            }
        }

        // 4. Prepare configuration and diagnostics
        val config = JsonRulesConfigReader(
            request.rules
        )

        val reporter = CollectingDiagnosticReporter()

        // 5. Create the formatter runner
        val runner = FormatterRunner(
            PrintScriptLexer(),
            PrintScriptParser(),
            PrintScriptFormatter(),
        )

        // 6. Format the source code
        runner.run(
            version = request.version,
            source = source,
            target = target,
            config = config,
            reporter = reporter,
        )

        // 7. Retrieve diagnostics
        val errors = reporter
            .getDiagnostics()
            .filter { it.severity == Error }
            .map { reporter.toDto(it) }

        // 8. Return the result
        return FormatResponse(
            success = errors.isEmpty(),
            formattedCode = if (errors.isEmpty()) {
                formattedCode.toString()
            } else {
                null
            },
            errors = errors,
        )
    }
}