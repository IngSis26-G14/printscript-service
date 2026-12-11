package com.snippetsearcher.printscript.controller

import com.snippetsearcher.printscript.printscript.dto.ValidationRequest
import com.snippetsearcher.printscript.printscript.dto.ValidationResponse
import com.snippetsearcher.printscript.printscript.service.PrintScriptValidationService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import com.snippetsearcher.printscript.printscript.dto.ExecutionRequest
import com.snippetsearcher.printscript.printscript.dto.ExecutionResponse
import com.snippetsearcher.printscript.printscript.service.PrintScriptExecutionService
import com.snippetsearcher.printscript.printscript.dto.CodeAnalysisRequest
import com.snippetsearcher.printscript.printscript.dto.FormatResponse
import com.snippetsearcher.printscript.printscript.dto.LintResponse
import com.snippetsearcher.printscript.printscript.service.PrintScriptFormattingService
import com.snippetsearcher.printscript.printscript.service.PrintScriptLintingService

@RestController
@RequestMapping("/api/printscript")
class PrintScriptController(
    private val validationService: PrintScriptValidationService,
    private val executionService: PrintScriptExecutionService,
    private val formattingService: PrintScriptFormattingService,
    private val lintingService: PrintScriptLintingService,

    ) {

    @PostMapping("/validate")
    fun validate(
        @Valid @RequestBody request: ValidationRequest,
    ): ValidationResponse {

        return validationService.validate(
            content = request.content,
            version = request.version,
        )
    }

    @PostMapping("/execute")
    fun execute(
        @Valid @RequestBody request: ExecutionRequest,
    ): ExecutionResponse {

        return executionService.execute(request)
    }

    @PostMapping("/format")
    fun format(
        @Valid @RequestBody request: CodeAnalysisRequest,
    ): FormatResponse {

        return formattingService.format(request)
    }

    @PostMapping("/lint")
    fun lint(
        @Valid @RequestBody request: CodeAnalysisRequest,
    ): LintResponse {

        return lintingService.lint(request)
    }
}