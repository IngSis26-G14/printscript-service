package com.snippetsearcher.printscript.printscript.execution

import common.io.reader.input.InputReader

/**
 * Feeds the given inputs to `readInput`, in order. [onRead] runs before each read, which is when
 * the prompt of that readInput has just been written (see [CollectingOutputWriter]).
 */
class ListInputReader(
    inputs: List<String>,
    private val onRead: () -> Unit = {},
) : InputReader {

    private val remainingInputs = ArrayDeque(inputs)

    override fun read(): Sequence<Char> {

        onRead()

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
