package com.nirima.pulumi.codegen.kotlin

import com.nirima.pulumi.codegen.schema.PulumiSchemaParser
import com.nirima.pulumi.codegen.schema.TypeDefinition
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verifies that the generator emits the correct DSL surface for each union shape.
 * See Decision 11 in KOTLIN_CODEGEN_DESIGN.md.
 */
class UnionTypeGenerationTest {

    // ─── Classifier ──────────────────────────────────────────────────────────

    @Test fun classifyUnionStringOrEnum() {
        val oneOf = listOf(TypeDefinition(type = "string"), TypeDefinition(type = "string"))
        assertTrue(classifyUnion(oneOf) == UnionShape.STRING_OR_ENUM)
    }

    @Test fun classifyUnionSingleOrList() {
        val oneOf = listOf(
            TypeDefinition(type = "string"),
            TypeDefinition(type = "array", items = TypeDefinition(type = "string")),
        )
        assertTrue(classifyUnion(oneOf) == UnionShape.SINGLE_OR_LIST)
    }

    @Test fun classifyUnionStructural() {
        val oneOf = listOf(
            TypeDefinition(type = "string"),
            TypeDefinition(ref = "#/types/t:Foo"),
        )
        assertTrue(classifyUnion(oneOf) == UnionShape.STRUCTURAL)
    }

    // ─── STRING_OR_ENUM ───────────────────────────────────────────────────────

    @Test fun stringOrEnumGeneratesPlainStringField() {
        val code = genJson("""{"name":"t","types":{},"resources":{"t:index:Widget":{"inputProperties":{"ipAddressType":{"oneOf":[{"type":"string"},{"type":"string"}]}},"properties":{}}},"functions":{}}""")
        assertTrue(code.contains("var ipAddressType: String? = null"))
        assertTrue(code.contains("private var _ipAddressTypeOutput: Output<String>? = null"))
        assertTrue(code.contains("fun ipAddressType(value: Output<String>)"))
        assertFalse(code.contains("sealed class OneOrMany"))
    }

    // ─── SINGLE_OR_LIST ───────────────────────────────────────────────────────

    @Test fun singleOrListEmitsOneOrManyPreamble() {
        val code = awsField()
        assertTrue(code.contains("sealed class OneOrMany"))
        assertTrue(code.contains("data class One"))
        assertTrue(code.contains("data class Many"))
    }

    @Test fun singleOrListGeneratesBackingFieldAndAnyProperty() {
        val code = awsField()
        assertTrue(code.contains("private var _aws: OneOrMany<String>?"))
        assertTrue(code.contains("var aws: Any?"))
        assertTrue(code.contains("is OneOrMany.One"))
        assertTrue(code.contains("is OneOrMany.Many"))
    }

    @Test fun singleOrListGeneratesThreeTypedFunctionOverloads() {
        val code = awsField()
        assertTrue(code.contains("fun aws(value: String)"))
        assertTrue(code.contains("fun aws(vararg values: String)"))
        assertTrue(code.contains("fun aws(values: List<String>)"))
        assertTrue(code.contains("fun aws(value: Output<String>)"))
        assertTrue(code.contains("fun aws(values: Output<List<String>>)") )
    }

    @Test fun singleOrListGeneratesExhaustiveWhenInBuildArgs() {
        val code = awsField()
        assertTrue(code.contains("when (val v = _aws)"))
        assertTrue(code.contains("is OneOrMany.One  -> b.aws(v.value)"))
        assertTrue(code.contains("is OneOrMany.Many -> b.aws(v.values)"))
        assertTrue(code.contains("is OneOrMany.OneOutput -> b.aws(v.value)"))
        assertTrue(code.contains("is OneOrMany.ManyOutput -> b.aws(v.values)"))
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private fun awsField(): String = genJson(
        """{"name":"t","types":{},"resources":{"t:index:Widget":{"inputProperties":{"aws":{"oneOf":[{"type":"string"},{"type":"array","items":{"type":"string"}}]}},"properties":{}}},"functions":{}}"""
    )

    private fun genJson(json: String): String =
        KotlinDslCodeGenerator(PulumiSchemaParser.parse(json)).generate().values.first()
}


