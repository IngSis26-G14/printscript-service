package com.snippetsearcher.printscript.printscript.execution

import common.io.writer.OutputWriter

class CollectingOutputWriter : OutputWriter {

    private val values = mutableListOf<String>()

    override fun write(input: Sequence<String>) {

        input.forEach { value ->
            values.add(value)
        }
    }

    fun getOutput(): List<String> {
        return values.toList()
    }
}