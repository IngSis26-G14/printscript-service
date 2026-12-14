package com.snippetsearcher.printscript.printscript.execution

import common.io.writer.OutputWriter

/**
 * Collects ordinary program output separately from input prompts.
 * Only println output participates in test result comparisons.
 */
class CollectingOutputWriter : OutputWriter {

    private val outputs = mutableListOf<String>()
    private val prompts = mutableListOf<String>()

    override fun write(input: Sequence<String>) {
        outputs.addAll(input.toList())
    }

    override fun writePrompt(prompt: String) {
        prompts.add(prompt)
    }

    fun getOutput(): List<String> = outputs.toList()

    fun getPrompts(): List<String> = prompts.toList()
}