package com.snippetsearcher.printscript.service

import com.snippetsearcher.printscript.printscript.dto.ExecutionRequest
import com.snippetsearcher.printscript.printscript.service.PrintScriptExecutionService
import com.snippetsearcher.printscript.printscript.service.PrintScriptValidationService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PrintScriptExecutionServiceTest {

    private val service = PrintScriptExecutionService(PrintScriptValidationService())

    private fun run(code: String, vararg inputs: String) =
        service.execute(ExecutionRequest(version = "1.1", content = code, inputs = inputs.toList()))

    @Test
    fun `println output is returned in order`() {
        val result = run("let a: number = 5;\nlet b: number = 3;\nprintln(a + b);\nprintln(a * b);")

        assertTrue(result.success)
        assertEquals(listOf("8", "15"), result.output)
    }

    @Test
    fun `readInput prompt is not part of the output`() {
        val result = run(
            "let nombre: string = readInput(\"Nombre?\");\nprintln(\"Hola \" + nombre);",
            "Felipe",
        )

        assertTrue(result.success)
        assertEquals(listOf("Hola Felipe"), result.output)
    }

    @Test
    fun `empty prompts and several inputs are handled`() {
        val result = run(
            "let a: number = readInput(\"\");\nlet b: number = readInput(\"\");\nprintln(a + b);",
            "2", "3",
        )

        assertTrue(result.success)
        assertEquals(listOf("5"), result.output)
    }

    @Test
    fun `println between readInputs keeps its position`() {
        val result = run(
            "let a: number = readInput(\"first\");\nprintln(a);\nlet b: number = readInput(\"second\");\nprintln(b);",
            "1", "2",
        )

        assertEquals(listOf("1", "2"), result.output)
    }

    @Test
    fun `missing input fails without leaking the prompt`() {
        val result = run("let a: number = readInput(\"Number?\");\nprintln(a);")

        assertFalse(result.success)
        assertEquals(emptyList<String>(), result.output)
        assertEquals("runtime", result.errors.single().rule)
    }

    @Test
    fun `missing input preserves previous println output`() {
        val result = run(
            """
        println("Before input");
        let name: string = readInput("Name?");
        println(name);
        """.trimIndent(),
        )

        assertFalse(result.success)
        assertEquals(
            listOf("Before input"),
            result.output,
        )

        assertEquals("runtime", result.errors.single().rule)
    }
}
