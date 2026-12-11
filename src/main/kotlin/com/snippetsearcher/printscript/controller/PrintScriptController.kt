package com.snippetsearcher.printscript.printscript.controller

import com.snippetsearcher.printscript.printscript.dto.ValidationRequest
import com.snippetsearcher.printscript.printscript.dto.ValidationResponse
import com.snippetsearcher.printscript.printscript.service.PrintScriptValidationService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/printscript")
class PrintScriptController(
    private val validationService: PrintScriptValidationService,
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
}