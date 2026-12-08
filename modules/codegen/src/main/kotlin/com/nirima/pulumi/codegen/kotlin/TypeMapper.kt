package com.nirima.pulumi.codegen.kotlin

import com.nirima.pulumi.codegen.schema.TypeDefinition

// ─── Union classification ─────────────────────────────────────────────────────

/**
 * The three shapes a `oneOf` field can take (see Decision 11 in KOTLIN_CODEGEN_DESIGN.md).
 */
enum class UnionShape {
    /** `String | Enum` — both arms are ultimately strings; collapses to `String?` + constants object. */
    STRING_OR_ENUM,

    /** `T | T[]` — accepts a single value or a list; uses `OneOrMany<T>` sealed backing. */
    SINGLE_OR_LIST,

    /** `RefA | RefB | ... | String` — distinct object types; uses a per-property private sealed class. */
    STRUCTURAL,
}

/**
 * Classifies a `oneOf` list into one of [UnionShape].
 */
fun classifyUnion(oneOf: List<TypeDefinition>): UnionShape = when {
    // All branches are plain strings (possibly with a ref that resolves to a string enum)
    oneOf.all { it.type == "string" } ->
        UnionShape.STRING_OR_ENUM

    // Exactly two branches: one string, one array (of strings)
    oneOf.size == 2
        && oneOf.any { it.type == "string" }
        && oneOf.any { it.type == "array" && (it.items?.type == "string" || it.items?.type == null) } ->
        UnionShape.SINGLE_OR_LIST

    // Anything else: structurally distinct object variants
    else -> UnionShape.STRUCTURAL
}

// ─── Type mapping ─────────────────────────────────────────────────────────────

class KotlinTypeMapper {
    /** Map a simple (non-union) [TypeDefinition] to a nullable Kotlin type string. */
    fun mapType(typeDef: TypeDefinition): String = when {
        typeDef.ref != null          -> extractSpecName(typeDef.ref) + "?"
        typeDef.type == "string"     -> "String?"
        typeDef.type == "integer"    -> "Int?"
        typeDef.type == "number"     -> "Double?"
        typeDef.type == "boolean"    -> "Boolean?"
        typeDef.type == "array"      -> "List<${mapItemType(typeDef.items)}>?"
        typeDef.type == "object"
            && typeDef.additionalProperties != null ->
                "Map<String, ${mapType(typeDef.additionalProperties!!).trimEnd('?')}>?"
        typeDef.type == "object"     -> "Map<String, Any>?"
        else                         -> "Any?"
    }

    private fun mapItemType(items: TypeDefinition?): String = when {
        items == null            -> "Any"
        items.ref != null        -> extractSpecName(items.ref)
        items.type == "string"   -> "String"
        items.type == "integer"  -> "Int"
        items.type == "number"   -> "Double"
        items.type == "boolean"  -> "Boolean"
        else                     -> "Any"
    }

    /** Extract the last colon-delimited segment of a `$ref` string as a spec class name. */
    fun extractSpecName(ref: String): String = ref.split(":").last()

    fun toArgsClassName(specClassName: String): String =
        specClassName.removeSuffix("Spec") + "Args"
}

// ─── Accumulator detection ────────────────────────────────────────────────────

class AccumulatorDetector {
    private val patterns = setOf("tags", "keys", "labels", "annotations", "headers", "variables")

    /** Returns true when a list-typed field should accumulate (merge) rather than replace. */
    fun isAccumulator(fieldName: String, typeDef: TypeDefinition): Boolean =
        typeDef.type == "array" && patterns.any { fieldName.contains(it, ignoreCase = true) }
}


