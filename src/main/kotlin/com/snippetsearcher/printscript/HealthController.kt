package com.snippetsearcher.printscript

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class HealthController {
    @GetMapping("/")
    fun health(): String = "I'm alive!"
}
