package com.snippetsearcher.printscript.service

import com.snippetsearcher.printscript.controller.EngineVersionController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EngineVersionTest {

    @Test
    fun `engine version is resolved at build time`() {
        val version = EngineVersion().value

        assertTrue(
            version.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+.*"))
        )
    }

    @Test
    fun `version endpoint returns packaged engine version`() {
        val engine = EngineVersion()
        val controller = EngineVersionController(engine)

        assertEquals(
            mapOf("engineVersion" to engine.value),
            controller.version(),
        )
    }
}
