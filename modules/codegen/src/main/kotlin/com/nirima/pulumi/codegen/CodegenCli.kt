package com.nirima.pulumi.codegen

import com.nirima.pulumi.codegen.kotlin.CodeGenerationConfig
import com.nirima.pulumi.codegen.kotlin.KotlinDslCodeGenerator
import com.nirima.pulumi.codegen.schema.PulumiSchemaParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * CLI entry point for the Kotlin DSL code generator.
 *
 * Usage:
 *   codegen <schema.json> [--output-dir <dir>] [--package <pkg>]
 *
 * Examples:
 *   codegen proxmoxve.json
 *   codegen proxmoxve.json --output-dir src/generated/kotlin
 *   codegen proxmoxve.json --output-dir src/generated/kotlin --package com.example.generated
 */
fun main(args: Array<String>) {
    val options = parseArgs(args) ?: run {
        printUsage()
        exitProcess(1)
    }

    println("Pulumi Kotlin DSL Generator")
    println("  Schema:     ${options.schemaPath}")
    println("  Output dir: ${options.outputDir}")
    if (options.packageName != null) println("  Package:    ${options.packageName}")
    println()

    // Parse schema
    val schemaPath = Paths.get(options.schemaPath)
    if (!Files.exists(schemaPath)) {
        System.err.println("Error: schema file not found: ${options.schemaPath}")
        exitProcess(2)
    }

    println("Parsing schema...")
    val schema = try {
        PulumiSchemaParser.parseFile(schemaPath)
    } catch (e: Exception) {
        System.err.println("Error: failed to parse schema: ${e.message}")
        exitProcess(3)
    }
    println("  Package: ${schema.name} v${schema.version ?: "unknown"}")
    println("  Resources: ${schema.resources.size}")
    println("  Types:     ${schema.types.size}")

    // Generate code
    val config = if (options.packageName != null) {
        CodeGenerationConfig(packageName = options.packageName)
    } else {
        CodeGenerationConfig.fromSchema(schema)
    }

    println("\nGenerating Kotlin DSL...")
    val generator = KotlinDslCodeGenerator(schema, config)
    val files = generator.generate()

    // Write output files
    val outputBase = Paths.get(options.outputDir)
    var filesWritten = 0
    for ((relativePath, content) in files) {
        val outputPath: Path = outputBase.resolve(relativePath)
        Files.createDirectories(outputPath.parent)
        Files.writeString(outputPath, content)
        println("  Written: $outputPath (${content.length} chars)")
        filesWritten++
    }

    println("\nDone! Generated $filesWritten file(s).")
}

// ─── Argument parsing ─────────────────────────────────────────────────────────

private data class Options(
    val schemaPath: String,
    val outputDir: String,
    val packageName: String?,
)

private fun parseArgs(args: Array<String>): Options? {
    if (args.isEmpty()) return null

    val schemaPath = args[0]
    var outputDir = "generated"
    var packageName: String? = null

    var i = 1
    while (i < args.size) {
        when (args[i]) {
            "--output-dir", "-o" -> {
                if (i + 1 >= args.size) {
                    System.err.println("Error: --output-dir requires an argument")
                    return null
                }
                outputDir = args[++i]
            }
            "--package", "-p" -> {
                if (i + 1 >= args.size) {
                    System.err.println("Error: --package requires an argument")
                    return null
                }
                packageName = args[++i]
            }
            "--help", "-h" -> return null
            else -> {
                System.err.println("Error: unknown argument: ${args[i]}")
                return null
            }
        }
        i++
    }

    return Options(schemaPath, outputDir, packageName)
}

private fun printUsage() {
    println("""
        Pulumi Kotlin DSL Generator

        Usage:
          codegen <schema.json> [options]

        Arguments:
          schema.json           Path to a Pulumi schema.json file

        Options:
          --output-dir, -o DIR  Directory to write generated files into (default: generated/)
          --package, -p PKG     Override the Kotlin package name for generated code
          --help, -h            Show this help message

        Examples:
          codegen proxmoxve.json
          codegen proxmoxve.json --output-dir src/generated/kotlin
          codegen proxmoxve.json --output-dir src/gen --package com.example.proxmox.dsl
    """.trimIndent())
}

