package com.nirima.pulumi.kts

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.script.experimental.api.SourceCode
import kotlin.script.experimental.api.ScriptDiagnostic
import kotlin.script.experimental.host.toScriptSource
import kotlin.script.experimental.jvmhost.BasicJvmScriptingHost
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PulumiMainKtsScriptTest {
    private fun repositoryRoot(): File = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
        .firstOrNull { File(it, "settings.gradle.kts").exists() }
        ?: error("Could not locate repository root from working directory")

    private fun proxmoxveJvmDependencies(root: File): List<File> = listOf(
        File(root, "modules/proxmoxve/build/libs/proxmoxve.jar"),
        File(root, "libs/io.muehlbachler.pulumi.proxmoxve.jar")
    )

    private fun commandJvmDependencies(root: File): List<File> {
        val scriptDir = File(root, "examples/pulumi")
        return IncludeDirectiveProcessor().resolveFromSource(
            scriptText = "@file:Include(\"command\")",
            scriptDir = scriptDir,
        )
    }

    private fun runScript(sourceCode: SourceCode) = BasicJvmScriptingHost().eval(
        sourceCode,
        PulumiMainKtsCompilationConfiguration,
        null
    )

    private fun assertNoScriptErrors(scriptText: String) {
        val tempScript = File.createTempFile("pulumi-mainkts-test-", ".pulumi.kts")
        tempScript.writeText(scriptText)
        tempScript.deleteOnExit()

        val result = runScript(tempScript.toScriptSource())

        val errors = result.reports.filter {
            it.severity >= ScriptDiagnostic.Severity.ERROR
        }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile. Errors: ${errors.joinToString { it.message }}"
        )
    }

    private fun assertScriptHasErrors(scriptText: String) {
        val tempScript = File.createTempFile("pulumi-mainkts-test-", ".pulumi.kts")
        tempScript.writeText(scriptText)
        tempScript.deleteOnExit()

        val result = runScript(tempScript.toScriptSource())

        val errors = result.reports.filter {
            it.severity >= ScriptDiagnostic.Severity.ERROR
        }

        assertFalse(
            errors.isEmpty(),
            "Expected script compilation errors but compilation succeeded"
        )
    }

    @Test
    fun scriptDefinitionResolvesDslImportsWhenDependenciesAreExplicitlyIncluded() {
        val root = repositoryRoot()
        val dependencyAnnotations = proxmoxveJvmDependencies(root)
            .joinToString("\n") { dependency -> "@file:DependsOn(\"${dependency.absolutePath}\")" }

        val script = """
            $dependencyAnnotations
            import com.nirima.pulumi.proxmoxve.dsl.*
            val providerFn = ::proxmoxProvider
        """.trimIndent()

        assertNoScriptErrors(script)
    }

    @Test
    fun scriptDefinitionDoesNotResolveDslWithoutExplicitDependencies() {
        val script = """
            import com.nirima.pulumi.proxmoxve.dsl.*
            val providerFn = ::proxmoxProvider
        """.trimIndent()

        assertScriptHasErrors(script)
    }

    @Test
    fun scriptDefinitionResolvesNestedContainerDslWhenDependenciesAreExplicitlyIncluded() {
        val root = repositoryRoot()
        val dependencyAnnotations = proxmoxveJvmDependencies(root)
            .joinToString("\n") { dependency -> "@file:DependsOn(\"${dependency.absolutePath}\")" }

        val script = """
            $dependencyAnnotations
            import com.nirima.pulumi.proxmoxve.dsl.*
            val providerFn = ::proxmoxProvider
            val containerFn = ::Container

            val base = template {
                nodeName = "magrathea"
                started = true
                unprivileged = true
                tag("ct", "bibliobus")

                features {
                    nesting = true
                    keyctl = true
                }

                cpu { cores = 2 }
                memory {
                    dedicated = 4096
                    swap = 512
                }
                disk {
                    datastoreId = "local-lvm"
                    size = 32
                }
                os {
                    templateFileId = "local:vztmpl/debian-12-standard_12.7-1_amd64.tar.zst"
                    type = "debian"
                }
                initialization {
                    hostname = "bibliobus-ct"
                    ipConfig { ipv4 { address = "dhcp" } }
                }
                network {
                    name = "eth0"
                    bridge = "vmbr0"
                }
            }
        """.trimIndent()

        assertNoScriptErrors(script)
    }

    @Test
    fun scriptDefinitionResolvesCommandDslWhenDependenciesAreExplicitlyIncluded() {
        val root = repositoryRoot()
        val dependencyAnnotations = commandJvmDependencies(root)
            .joinToString("\n") { dependency -> "@file:DependsOn(\"${dependency.absolutePath}\")" }

        val script = """
            $dependencyAnnotations
            import com.pulumi.command.dsl.*

            val localCommandFn = ::LocalCommand
        """.trimIndent()

        assertNoScriptErrors(script)
    }

    @Test
    fun scriptDefinitionResolvesCommandDslWithIncludeAnnotation() {
        val root = repositoryRoot()
        val scriptDir = File(root, "examples/pulumi")

        val source = object : SourceCode {
            override val text: String = """
                @file:Include("command")
                import com.pulumi.command.dsl.*

                val localCommandFn = ::LocalCommand
            """.trimIndent()

            override val name: String = "include-annotation.pulumi.kts"
            override val locationId: String = File(scriptDir, name).absolutePath
        }

        val result = runScript(source)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile for @file:Include. Errors: ${errors.joinToString { it.message }}"
        )
    }

    @Test
    fun scriptDefinitionResolvesCommandDslWithRepeatedIncludeAnnotations() {
        val root = repositoryRoot()
        val scriptDir = File(root, "examples/pulumi")

        val source = object : SourceCode {
            override val text: String = """
                @file:Include("command")
                @file:Include("command")
                import com.pulumi.command.dsl.*

                val localCommandFn = ::LocalCommand
            """.trimIndent()

            override val name: String = "include-repeatable-annotation.pulumi.kts"
            override val locationId: String = File(scriptDir, name).absolutePath
        }

        val result = runScript(source)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile for repeated @file:Include. Errors: ${errors.joinToString { it.message }}"
        )
    }

    @Test
    fun scriptDefinitionResolvesRelativeDependsOnForNonFileSourceUsingLocationId() {
        val root = repositoryRoot()
        val scriptDir = File(root, "examples/pulumi")
        val dependencyAnnotations = commandJvmDependencies(root)
            .joinToString("\n") { dependency ->
                val rel = relativePath(scriptDir.toPath(), dependency.toPath())
                "@file:DependsOn(\"$rel\")"
            }

        val source = object : SourceCode {
            override val text: String = """
                $dependencyAnnotations
                import com.pulumi.command.dsl.*
                val localCommandFn = ::LocalCommand
            """.trimIndent()

            override val name: String = "ide-non-file.pulumi.kts"

            override val locationId: String = File(scriptDir, name).absolutePath
        }

        val result = runScript(source)
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile for non-file source. Errors: ${errors.joinToString { it.message }}"
        )
    }

    @Test
    fun scriptDefinitionResolvesFileImportUsingScriptRelativePath() {
        val scriptDir = Files.createTempDirectory("pulumi-mainkts-import-test-").toFile()
        val imported = File(scriptDir, "fragments/shared.pulumi.kts")
        imported.parentFile.mkdirs()
        imported.writeText(
            """
            val importedLabel = "shared-fragment"
            """.trimIndent()
        )

        val mainScript = File(scriptDir, "main.pulumi.kts")
        mainScript.writeText(
            """
            @file:Import("./fragments/shared.pulumi.kts")
            check(importedLabel == "shared-fragment")
            """.trimIndent()
        )

        val result = runScript(mainScript.toScriptSource())
        val errors = result.reports.filter { it.severity >= ScriptDiagnostic.Severity.ERROR }

        assertTrue(
            errors.isEmpty(),
            "Expected script to compile for @file:Import. Errors: ${errors.joinToString { it.message }}"
        )
    }

    private fun relativePath(base: Path, target: Path): String =
        base.relativize(target).toString().replace(File.separatorChar, '/')
}

