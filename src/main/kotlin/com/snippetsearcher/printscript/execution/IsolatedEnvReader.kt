package com.snippetsearcher.printscript.printscript.execution

import common.io.reader.env.EnvReader
import common.model.value.Value
import common.type.option.Option

class IsolatedEnvReader : EnvReader {

    override fun read(key: String): Option<Value> {
        return Option.None
    }
}