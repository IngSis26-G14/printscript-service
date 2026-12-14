package com.snippetsearcher.printscript.printscript.execution

import common.io.writer.OutputWriter

/**
 * Collects what a program writes, telling println output apart from readInput prompts.
 *
 * The interpreter writes both through the same [OutputWriter]: `readInput("x")` writes the
 * prompt and immediately reads one input. So whenever an input is read, the last written value
 * is that prompt ([markLastAsPrompt], called by [ListInputReader]).
 *
 * Snippet tests compare outputs "in the order println is called", so prompts must not count.
 */
class CollectingOutputWriter : OutputWriter {

    private data class Entry(val value: String, var isPrompt: Boolean = false)

    private val entries = mutableListOf<Entry>()

    override fun write(input: Sequence<String>) {
        input.forEach { value ->
            entries.add(Entry(value))
        }
    }

    fun markLastAsPrompt() {
        entries.lastOrNull()?.isPrompt = true
    }

    /** println output only. */
    fun getOutput(): List<String> =
        entries.filterNot { it.isPrompt }.map { it.value }

    /** readInput prompts, in order. */
    fun getPrompts(): List<String> =
        entries.filter { it.isPrompt }.map { it.value }
}
