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
import common.io.reporter.DiagnosticReporter
import common.model.diagnostic.Diagnostic
import common.model.diagnostic.severity.Error
import interpreter.DefaultPrintScriptInterpreter
import lexer.PrintScriptLexer
import parser.PrintScriptParser
import org.springframework.stereotype.Service

@Service
class PrintScriptExecutionService(
    private val validationService: PrintScriptValidationService,
) {

    fun execute(
        request: ExecutionRequest,
    ): ExecutionResponse {

        // 1. Validate source code before execution
        val validation = validationService.validate(
            content = request.content,
            version = request.version,
        )

        if (!validation.valid) {
            return ExecutionResponse(
                success = false,
                output = emptyList(),
                errors = validation.errors,
            )
        }

        // 2. Prepare execution state
        val errors = mutableListOf<ValidationError>()

        val source = object : InputReader {
            override fun read(): Sequence<Char> {
                return request.content.asSequence()
            }
        }

        // readInput prompts are kept out of the output (see CollectingOutputWriter)
        val output = CollectingOutputWriter()
        val input = ListInputReader(request.inputs, onRead = output::markLastAsPrompt)
        val environment = IsolatedEnvReader()

        // 3. Prepare diagnostic reporter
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

        // 4. Create the language components
        val lexer = PrintScriptLexer()
        val parser = PrintScriptParser()
        val interpreter = DefaultPrintScriptInterpreter()

        val flag = ErrorFlag()

        try {

            // 5. Lexical analysis
            val tokens = lexer
                .lex(request.version, source.read())
                .onError(reporter, flag)

            // 6. Syntactic analysis
            val nodes = parser
                .parse(request.version, tokens)
                .takeWhile { !flag.hasError }
                .onError(reporter, flag)

            // 7. Execute the program
            val diagnostics = interpreter.interpret(
                version = request.version,
                nodes = nodes.takeWhile { !flag.hasError },
                input = input,
                output = output,
                env = environment,
            )

            // 8. Consume execution results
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

        // 9. Build response
        return ExecutionResponse(
            success = errors.isEmpty() && !flag.hasError,
            output = output.getOutput(),
            errors = errors.toList(),
        )
    }
}