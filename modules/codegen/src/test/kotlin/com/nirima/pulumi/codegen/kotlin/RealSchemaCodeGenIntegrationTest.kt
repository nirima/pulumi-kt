package com.nirima.pulumi.codegen.kotlin

import com.nirima.pulumi.codegen.schema.PulumiSchemaParser
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Integration tests that generate Kotlin DSL from real Pulumi schema files and
 * validate the output against expected patterns.
 *
 * These tests exercise the full pipeline:
 *   schema.json → PulumiSchemaParser → PulumiPackageSchema → KotlinDslCodeGenerator → Kotlin DSL
 */
class RealSchemaCodeGenIntegrationTest {

    private fun getSchemaPath(filename: String) = Paths.get("src/test/resources", filename)

    // ─── proxmoxve schema ────────────────────────────────────────────────────

    @Test
    fun `generate from proxmoxve schema succeeds without errors`() {
        val schema = PulumiSchemaParser.parseFile(getSchemaPath("proxmoxve.json"))
        val generator = KotlinDslCodeGenerator(schema)

        // Should not throw
        val files = generator.generate()
        assertTrue(files.isNotEmpty(), "Should produce at least one output file")
    }

    @Test
    fun `proxmoxve ContainerLegacy spec class is emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("class ContainerLegacySpec"),
            "Expected 'class ContainerLegacySpec' but not found.\nGenerated:\n${code.take(2000)}"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy has nodeName field`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("var nodeName"),
            "Expected 'var nodeName' in ContainerLegacySpec"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy tags field is accumulator`() {
        val code = Schema.PROXMOXVE.generate()
        // Accumulators use MutableList, not var … = null
        assertTrue(
            code.contains("val tags: MutableList") || code.contains("val tags ="),
            "Expected accumulator declaration for 'tags'"
        )
        // Must NOT be a nullable var
        assertFalse(
            code.contains("var tags: String?"),
            "tags should be an accumulator, not a nullable String"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy mergeOver function is emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("internal fun mergeOver(base: ContainerLegacySpec?)"),
            "Expected 'mergeOver' function for ContainerLegacySpec"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy buildArgs function is emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("internal fun buildArgs(): ContainerLegacyArgs") ||
                code.contains("internal fun buildArgs(): io.muehlbachler.pulumi.proxmoxve.ContainerLegacyArgs"),
            "Expected 'buildArgs' returning ContainerLegacyArgs (short or fully qualified)"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy buildArgs uses builder pattern`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("ContainerLegacyArgs.builder()"),
            "Expected ContainerLegacyArgs.builder() call in buildArgs"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy nodeName has requireNotNull because it is required`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("requireNotNull(nodeName)"),
            "Expected requireNotNull check for required field 'nodeName'"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy direct creation function is emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("fun ContainerLegacy("),
            "Expected top-level 'fun ContainerLegacy(' direct-creation function"
        )
    }

    @Test
    fun `proxmoxve ContainerLegacy template function is emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("fun ContainerLegacy_Template("),
            "Expected 'ContainerLegacy_Template' template factory function"
        )
    }

    @Test
    fun `proxmoxve provider DSL helpers are emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(code.contains("class ProviderSpec"), "Expected ProviderSpec in generated DSL")
        assertTrue(code.contains("fun proxmoxveProvider("), "Expected proxmoxveProvider helper")
        assertTrue(code.contains("fun proxmoxProvider("), "Expected proxmoxProvider alias helper")
    }

    @Test
    fun `proxmoxve ContainerLegacy mixin support is emitted`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("fun mixin(vararg blocks: ContainerLegacySpec.() -> Unit)"),
            "Expected mixin() function in ContainerLegacySpec"
        )
    }

    // ---- cloudflare schema --
    @Test
    fun `generate from cloudflare schema succeeds`() {
        val code = Schema.CLOUDFLARE.generate()

        assertTrue(code.isNotEmpty(), "Expected non-empty generated code for cloudflare schema")
        assertTrue(
            code.contains("var anyValidServiceToken: com.pulumi.cloudflare.inputs.AccessApplicationPolicyExcludeAnyValidServiceTokenArgs?"),
            "Empty-object refs must use the Java Args type, not Map<String, Any>"
        )
        val dupes = Regex("^(?:private |internal )?(?:sealed |data )?class (\\w+)", RegexOption.MULTILINE)
            .findAll(code).map { it.groupValues[1] }.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue(dupes.isEmpty(), "Duplicate class declarations: $dupes")
    }


    // ─── command schema ───────────────────────────────────────────────────────

    @Test
    fun `generate from command schema succeeds`() {
        val schema = PulumiSchemaParser.parseFile(getSchemaPath("command.json"))
        val generator = KotlinDslCodeGenerator(schema)
        val files = generator.generate()
        assertTrue(files.isNotEmpty())
    }

    @Test
    fun `command schema generates Command spec class`() {
        val code = Schema.COMMAND.generate()
        assertTrue(
            code.contains("class CommandSpec") || code.contains("class LocalCommandSpec"),
            "Expected a 'CommandSpec' or 'LocalCommandSpec' class to be generated"
        )
    }

    @Test
    fun `generated file has correct package declaration`() {
        val schema = PulumiSchemaParser.parseFile(getSchemaPath("command.json"))
        val files = KotlinDslCodeGenerator(schema).generate()
        val code = files.values.first()
        assertTrue(
            code.removePrefix("@file:Suppress(\"UNCHECKED_CAST\")\n\n").startsWith("package "),
            "Generated file should start with a package declaration"
        )
    }

    // ─── Output quality checks ────────────────────────────────────────────────

    @Test
    fun `generated code does not contain TODO markers`() {
        val code = Schema.PROXMOXVE.generate()
        assertFalse(
            code.contains("TODO("),
            "Generated code must not contain TODO() placeholders"
        )
    }

    @Test
    fun `generated code does not contain NotImplementedError`() {
        val code = Schema.PROXMOXVE.generate()
        assertFalse(
            code.contains("TODO(\"Not yet implemented\")"),
            "Generated code must not contain unimplemented stubs"
        )
    }

    @Test
    fun `generated code has autogenerated comment`() {
        val code = Schema.PROXMOXVE.generate()
        assertTrue(
            code.contains("AUTOGENERATED"),
            "Generated file should contain autogenerated marker comment"
        )
    }

    // ─── Snapshot output (for manual review) ─────────────────────────────────

    /**
     * Generates the full Kotlin DSL from proxmoxve.json and writes it to
     *   build/generated-dsl/proxmoxve/Dsl.kt
     *
     * Run with:
     *   ./gradlew :codegen:test --tests "*.generateAndWriteProxmoxveDsl" --info
     *
     * Then open the file in the IDE to review the generated code quality.
     */
    @Test
    fun generateAndWriteProxmoxveDsl() {
        val schema = PulumiSchemaParser.parseFile(getSchemaPath("proxmoxve.json"))
        val files  = KotlinDslCodeGenerator(schema).generate()
        val code   = files.values.first()

        // Write to build/ so it's easy to open in the IDE and is gitignored
        val outPath = java.nio.file.Paths.get("build/generated-dsl/proxmoxve/Dsl.kt")
        java.nio.file.Files.createDirectories(outPath.parent)
        java.nio.file.Files.writeString(outPath, code)

        // Print a concise summary to the test output
        val lines      = code.lines()
        val specCount  = lines.count { it.trimStart().startsWith("class ") && it.contains("Spec") }
        val funCount   = lines.count { it.trimStart().startsWith("fun ") }
        val mergeCount = lines.count { it.contains("internal fun mergeOver") }
        val buildCount = lines.count { it.contains("internal fun buildArgs") }

        println("════════════════════════════════════════════")
        println("  proxmoxve DSL snapshot  →  $outPath")
        println("  ${schema.resources.size} resources  |  ${schema.types.size} types")
        println("  ${lines.size} lines  |  ${code.length} chars")
        println("  $specCount spec classes  |  $funCount top-level funs")
        println("  $mergeCount mergeOver fns  |  $buildCount buildArgs fns")
        println("════════════════════════════════════════════")

        // Sample: first 60 lines of the ContainerLegacySpec section
        val containerStart = lines.indexOfFirst { it.contains("class ContainerLegacySpec") }
        if (containerStart >= 0) {
            println("\n── ContainerLegacySpec (first 60 lines) ──")
            lines.subList(containerStart, minOf(containerStart + 60, lines.size))
                .forEach { println(it) }
        }

        assertTrue(java.nio.file.Files.exists(outPath), "Output file should have been written")
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    enum class Schema(val file: String) {
        PROXMOXVE("proxmoxve.json"),
        COMMAND("command.json"),
        CLOUDFLARE("cloudflare.json");

        fun generate():String {
            val schema = PulumiSchemaParser.parseFile(getSchemaPath(file))

            return KotlinDslCodeGenerator(schema).generate().values.first()
        }

        private fun getSchemaPath(filename: String) = Paths.get("src/test/resources", filename)

    }

//    private fun genProxmoxve(): String {
//        val schema = PulumiSchemaParser.parseFile(getSchemaPath("proxmoxve.json"))
//        return KotlinDslCodeGenerator(schema).generate().values.first()
//    }
//
//    private fun genCommand(): String {
//        val schema = PulumiSchemaParser.parseFile(getSchemaPath("command.json"))
//        return KotlinDslCodeGenerator(schema).generate().values.first()
//    }
}



