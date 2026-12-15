package com.snippetsearcher.printscript.controller

import com.snippetsearcher.printscript.service.EngineVersion
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/printscript")
class EngineVersionController(
    private val engineVersion: EngineVersion,
) {

    @GetMapping("/version")
    fun version(): Map<String, String> =
        mapOf("engineVersion" to engineVersion.value)
}
