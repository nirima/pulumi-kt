package com.nirima.pulumi.kts

import java.io.File
import kotlin.script.experimental.api.ScriptDiagnostic
import kotlin.test.Test
import kotlin.test.assertTrue

class ScriptRunnerIncludeDirectiveTest {

    private fun repositoryRoot(): File = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .firstOrNull { File(it, "settings.gradle.kts").exists() }
        ?: error("Could not locate repository root from working directory")

    @Test
    fun includeDirectiveResolvesCommandDslWithoutExplicitDependsOn() {
        val root = repositoryRoot()
        val scriptDir = File(root, "build/tmp/script-runner-include-test").apply { mkdirs() }
        val scriptFile = File(scriptDir, "include-command.pulumi.kts")

        scriptFile.writeText(
            """
            @include("command")
            import com.pulumi.command.dsl.*

            val localCommandFn = ::LocalCommand
            """.trimIndent()
        )

        val result = ScriptRunner().execute(scriptFile)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile with @include directive. Errors: ${errors.joinToString { it.message }}"
        )
    }

    @Test
    fun fileIncludeDirectiveResolvesCommandDslWithoutExplicitDependsOn() {
        val root = repositoryRoot()
        val scriptDir = File(root, "build/tmp/script-runner-file-include-test").apply { mkdirs() }
        val scriptFile = File(scriptDir, "file-include-command.pulumi.kts")

        scriptFile.writeText(
            """
            @file:Include("command")
            import com.pulumi.command.dsl.*

            val localCommandFn = ::LocalCommand
            """.trimIndent()
        )

        val result = ScriptRunner().execute(scriptFile)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile with @file:Include directive. Errors: ${errors.joinToString { it.message }}"
        )

        val cacheRoot = File(scriptDir, ".pulumi-libs/pulumi/pulumi/command/latest")
        assertTrue(File(cacheRoot, "java-sdk.jar").isFile, "Expected Java SDK jar under script cache")
        assertTrue(File(cacheRoot, "kotlin/dsl.jar").isFile, "Expected compiled DSL jar under script cache")
    }

    @Test
    fun includeDirectiveKeepsPulumiDefaultImportsAvailable() {
        val root = repositoryRoot()
        val scriptDir = File(root, "build/tmp/script-runner-include-pulumi-test").apply { mkdirs() }
        val scriptFile = File(scriptDir, "include-pulumi.pulumi.kts")

        scriptFile.writeText(
            """
            @file:Include("command")
            import com.pulumi.command.dsl.*

            val localCommandFn = ::LocalCommand

            Pulumi.run { _ ->
                check(localCommandFn != null)
            }
            """.trimIndent()
        )

        val result = ScriptRunner().execute(scriptFile)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile with include + Pulumi default imports. Errors: ${errors.joinToString { it.message }}"
        )
    }

    @Test
    fun fileIncludeDirectiveSupportsImportedFragmentsThatUseIncludedDsl() {
        val root = repositoryRoot()
        val scriptDir = File(root, "build/tmp/script-runner-include-import-test").apply { mkdirs() }
        val imported = File(scriptDir, "fragments/command-fragment.pulumi.kts")
        imported.parentFile.mkdirs()
        imported.writeText(
            """
            import com.pulumi.command.dsl.*
            val importedLocalCommandFn = ::LocalCommand
            """.trimIndent()
        )

        val scriptFile = File(scriptDir, "include-import-command.pulumi.kts")
        scriptFile.writeText(
            """
            @file:Include("command")
            @file:Import("./fragments/command-fragment.pulumi.kts")
            check(importedLocalCommandFn != null)
            """.trimIndent()
        )

        val result = ScriptRunner().execute(scriptFile)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile with @file:Include + @file:Import. Errors: ${errors.joinToString { it.message }}"
        )
    }
}

