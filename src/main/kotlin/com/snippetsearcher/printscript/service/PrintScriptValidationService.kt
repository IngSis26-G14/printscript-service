package com.snippetsearcher.printscript.printscript.service

import com.snippetsearcher.printscript.printscript.dto.ValidationError
import com.snippetsearcher.printscript.printscript.dto.ValidationResponse
import common.io.reader.input.InputReader
import common.io.reporter.DiagnosticReporter
import common.model.diagnostic.Diagnostic
import common.model.diagnostic.severity.Error
import lexer.PrintScriptLexer
import parser.PrintScriptParser
import validator.PrintScriptValidator
import validator.ValidatorRunner
import org.springframework.stereotype.Service

@Service
class PrintScriptValidationService {

    fun validate(
        content: String,
        version: String,
    ): ValidationResponse {

        val errors = mutableListOf<ValidationError>()

        val source = object : InputReader {

            override fun read(): Sequence<Char> {
                return content.asSequence()
            }
        }

        val reporter = object : DiagnosticReporter {

            override fun report(diagnostic: Diagnostic) {

                if (diagnostic.severity == Error) {

                    errors.add(
                        ValidationError(
                            message = diagnostic.message,
                            line = diagnostic.span?.start?.line,
                            column = diagnostic.span?.start?.column,
                            rule = diagnostic.category.name,
                        )
                    )
                }
            }
        }

        val runner = ValidatorRunner(
            PrintScriptLexer(),
            PrintScriptParser(),
            PrintScriptValidator(),
        )

        runner.run(
            version,
            source,
            reporter,
        )

        return ValidationResponse(
            valid = errors.isEmpty(),
            errors = errors.toList(),
        )
    }
}