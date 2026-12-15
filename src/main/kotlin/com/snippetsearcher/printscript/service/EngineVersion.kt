package com.snippetsearcher.printscript.service

import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import java.util.Properties

@Component
class EngineVersion {

    val value: String = Properties().apply {
        ClassPathResource("printscript-engine.properties")
            .inputStream.use { load(it) }
    }.getProperty("engine.version")
        ?.trim()
        ?.takeIf {
            it.isNotEmpty() && !it.contains('$')
        }
        ?: error("PrintScript engine version is missing")
}
