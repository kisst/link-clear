package app.linkclear.core

import app.linkclear.core.RedirectRule.Operation
import app.linkclear.core.RedirectRule.Preprocessor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Reads `redirectRules` entries with the add-on's rules
 * (`compileRedirectRule` in decodeRedirectTarget.js): unknown fields, an
 * unknown operation or a bad value make the whole entry unusable. The regex
 * itself is compiled later, by the engine or by validation.
 */
internal object RedirectRuleReader {
    private val ID = Regex("^[a-z0-9_-]+$")
    private val RULE_FIELDS = setOf("id", "match", "preprocessors", "replacePattern", "defaultScheme")
    private val MATCH_FIELDS = setOf("regex", "caseSensitive")
    private val PREPROCESSOR_FIELDS = setOf("type", "inputs")
    private const val MAX_PREPROCESSORS = 16

    private class Unusable(message: String) : IllegalArgumentException(message)

    private fun unusable(reason: String): Nothing = throw Unusable(reason)

    /** The rule, or a failure whose message says why the entry can't be used. */
    fun read(element: JsonElement): Result<RedirectRule> =
        try {
            Result.success(readRule(element))
        } catch (e: Unusable) {
            Result.failure(e)
        }

    private fun readRule(element: JsonElement): RedirectRule {
        val obj = element as? JsonObject ?: unusable("must be an object")
        onlyFields(obj, RULE_FIELDS, "")
        val id = obj.string("id")?.takeIf { ID.matches(it) } ?: unusable("needs an \"id\" of a-z, 0-9, _ and -")
        val match = obj["match"] as? JsonObject ?: unusable("\"$id\" needs a \"match\" object")
        onlyFields(match, MATCH_FIELDS, "\"$id\": match ")
        return RedirectRule(
            id = id,
            regex = match.string("regex")?.takeIf { it.isNotEmpty() } ?: unusable("\"$id\" needs a match \"regex\""),
            caseSensitive = caseSensitive(match["caseSensitive"], id),
            preprocessors = preprocessors(obj["preprocessors"], id),
            replacePattern = replacePattern(obj["replacePattern"], id),
            defaultScheme = defaultScheme(obj["defaultScheme"], id),
        )
    }

    private fun onlyFields(
        obj: JsonObject,
        allowed: Set<String>,
        prefix: String,
    ) {
        (obj.keys - allowed).firstOrNull()?.let { unusable("${prefix}has unknown field \"$it\"") }
    }

    private fun caseSensitive(
        element: JsonElement?,
        id: String,
    ): Boolean {
        if (element == null) return true
        return (element as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
            ?: unusable("\"$id\": caseSensitive must be true or false")
    }

    private fun preprocessors(
        element: JsonElement?,
        id: String,
    ): List<Preprocessor> {
        if (element == null) return emptyList()
        val list = element as? JsonArray ?: unusable("\"$id\": preprocessors must be a list")
        if (list.size > MAX_PREPROCESSORS) unusable("\"$id\" has more than $MAX_PREPROCESSORS preprocessors")
        return list.map { step ->
            val obj = step as? JsonObject ?: unusable("\"$id\": a preprocessor must be an object")
            onlyFields(obj, PREPROCESSOR_FIELDS, "\"$id\": preprocessor ")
            val typeName = obj.string("type")
            val type =
                typeName?.let(Operation::fromJson) ?: unusable("\"$id\": unknown preprocessor type \"$typeName\"")
            Preprocessor(type, inputs(obj["inputs"], id))
        }
    }

    /** "all" -> null; otherwise distinct capture numbers from 1. */
    private fun inputs(
        element: JsonElement?,
        id: String,
    ): List<Int>? {
        if (element is JsonPrimitive && element.isString && element.content == "all") return null

        fun bad(): Nothing = unusable("\"$id\": inputs must be \"all\" or capture numbers from 1")
        val list = element as? JsonArray ?: bad()
        val numbers = list.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull ?: bad() }
        val indexes = numbers.map { it.toInt() }
        if (numbers.indices.any {
                indexes[it].toDouble() != numbers[it] || indexes[it] < 1
            } || indexes.toSet().size != indexes.size
        ) {
            bad()
        }
        return indexes
    }

    private fun replacePattern(
        element: JsonElement?,
        id: String,
    ): String {
        if (element == null) return "§1§"
        val template =
            (element as? JsonPrimitive)?.takeIf {
                it.isString
            }?.content ?: unusable("\"$id\": replacePattern must be text")
        if (!RedirectDecoder.isValidInput(
                template,
            )
        ) {
            unusable("\"$id\": replacePattern is empty or has control characters")
        }
        if (RedirectRule.PLACEHOLDER.findAll(template).any { (it.groupValues[1].toIntOrNull() ?: 0) < 1 }) {
            unusable("\"$id\": replacePattern placeholders count from §1§")
        }
        return template
    }

    private fun defaultScheme(
        element: JsonElement?,
        id: String,
    ): String? {
        if (element == null) return null
        return (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it == "http" || it == "https" }
            ?: unusable("\"$id\": defaultScheme must be \"http\" or \"https\"")
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
