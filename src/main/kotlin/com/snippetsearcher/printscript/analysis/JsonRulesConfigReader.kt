package com.snippetsearcher.printscript.printscript.analysis

import common.io.reader.config.ConfigReader
import common.model.diagnostic.Diagnostic
import common.model.rule.BooleanRuleValue
import common.model.rule.IntegerRuleValue
import common.model.rule.StringRuleValue
import common.model.rule.Rule
import common.model.rule.RuleValue
import common.type.outcome.Outcome
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.JsonNode

class JsonRulesConfigReader(
    private val rules: Map<String, JsonNode>,
) : ConfigReader {

    override fun read(): Outcome<Collection<Rule>, Diagnostic> {

        val convertedRules = rules.map { (signature, value) ->

            Rule(
                signature = signature,
                value = convertValue(signature, value),
            )
        }

        return Outcome.Ok(convertedRules)
    }

    private fun convertValue(
        signature: String,
        value: JsonNode,
    ): RuleValue {

        return when {

            value.isBoolean ->
                BooleanRuleValue(value.asBoolean())

            value.isIntegralNumber &&
                    value.canConvertToInt() ->
                IntegerRuleValue(value.asInt())

            value.isTextual ->
                StringRuleValue(value.asString())

            else ->
                throw ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported value for rule '$signature'"
                )
        }
    }
}