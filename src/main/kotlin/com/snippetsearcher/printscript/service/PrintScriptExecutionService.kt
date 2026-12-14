package com.snippetsearcher.printscript.printscript.service

import com.snippetsearcher.printscript.printscript.dto.ExecutionRequest
import com.snippetsearcher.printscript.printscript.dto.ExecutionResponse
import com.snippetsearcher.printscript.printscript.dto.ValidationError
import com.snippetsearcher.printscript.printscript.execution.CollectingOutputWriter
import com.snippetsearcher.printscript.printscript.execution.IsolatedEnvReader
import com.snippetsearcher.printscript.printscript.execution.ListInputReader
import com.snippetsearcher.printscript.printscript.execution.MissingInputException
import common.error.ErrorFlag
import common.error.onError
import common.io.reader.input.InputReader
import common.io.writer.OutputWriter
import common.io.reporter.DiagnosticReporter
import common.model.diagnostic.Diagnostic
import common.model.diagnostic.severity.Error
import interpreter.DefaultPrintScriptInterpreter
import lexer.PrintScriptLexer
import parser.PrintScriptParser
import org.springframework.stereotype.Service

data class ProgramExecutionResult(
    val success: Boolean,
    val errors: List<ValidationError>,
)

@Service
class PrintScriptExecutionService(
    private val validationService: PrintScriptValidationService,
) {

    // Existing batch execution contract.
    // Used by manual execution and automated tests.

    fun execute(
        request: ExecutionRequest,
    ): ExecutionResponse {

        val output = CollectingOutputWriter()

        val input = ListInputReader(
            request.inputs,
            onRead = output::markLastAsPrompt,
        )

        val result = executeProgram(
            content = request.content,
            version = request.version,
            input = input,
            output = output,
        )

        return ExecutionResponse(
            success = result.success,
            output = output.getOutput(),
            errors = result.errors,
        )
    }

    // Shared execution engine.
    // Independent of the input and output transport.

    fun executeProgram(
        content: String,
        version: String,
        input: InputReader,
        output: OutputWriter,
    ): ProgramExecutionResult {

        val validation = validationService.validate(
            content = content,
            version = version,
        )

        if (!validation.valid) {

            return ProgramExecutionResult(
                success = false,
                errors = validation.errors,
            )
        }

        val errors = mutableListOf<ValidationError>()

        val environment = IsolatedEnvReader()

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

        val lexer = PrintScriptLexer()
        val parser = PrintScriptParser()
        val interpreter = DefaultPrintScriptInterpreter()

        val flag = ErrorFlag()

        try {

            val tokens = lexer
                .lex(version, content.asSequence())
                .onError(reporter, flag)

            val nodes = parser
                .parse(version, tokens)
                .takeWhile { !flag.hasError }
                .onError(reporter, flag)

            val diagnostics = interpreter.interpret(
                version = version,
                nodes = nodes.takeWhile { !flag.hasError },
                input = input,
                output = output,
                env = environment,
            )

            diagnostics.forEach(reporter::report)

        } catch (ex: MissingInputException) {

            errors.add(
                ValidationError(
                    message = ex.message
                        ?: "Missing program input",
                    line = null,
                    column = null,
                    rule = "runtime",
                )
            )
        }

        return ProgramExecutionResult(
            success = errors.isEmpty() && !flag.hasError,
            errors = errors.toList(),
        )
    }
}
