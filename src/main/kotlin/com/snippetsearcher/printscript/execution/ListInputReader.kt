package com.snippetsearcher.printscript.printscript.execution

import common.io.reader.input.InputReader

/**
 * Feeds stored inputs to readInput in their original order.
 */
class ListInputReader(
    inputs: List<String>,
) : InputReader {

    private val remainingInputs = ArrayDeque(inputs)

    override fun read(): Sequence<Char> {
        if (remainingInputs.isEmpty()) {
            throw MissingInputException()
        }

        return remainingInputs
            .removeFirst()
            .asSequence()
    }
}

class MissingInputException :
    RuntimeException("The program requires additional input")