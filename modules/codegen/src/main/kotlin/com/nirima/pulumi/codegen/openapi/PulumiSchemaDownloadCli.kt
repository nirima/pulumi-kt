package com.nirima.pulumi.codegen.openapi

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * CLI for downloading a Pulumi package schema JSON and storing it on disk.
 *
 * Usage:
 *   pulumi-schema-download <source> <publisher> <name> <version> [options]
 *
 * Examples:
 *   pulumi-schema-download pulumi pulumi command 1.2.1
 *   pulumi-schema-download pulumi pulumi command latest --output build/schemas/command.json
 *   pulumi-schema-download pulumi pulumi command 1.2.1 --cache-dir build/downloaded-schemas --force-refresh
 */
fun main(args: Array<String>) {
    val options = parseCliArgs(args) ?: run {
        printUsage()
        exitProcess(1)
    }

    val client = PulumiSchemaDownloadClient(
        basePath = options.baseUrl,
        cacheDir = options.cacheDir,
    )

    val outputPath = options.outputPath ?: PulumiSchemaDownloadClient.defaultOutputPath(
        source = options.source,
        publisher = options.publisher,
        name = options.name,
        version = options.version,
        baseDir = options.cacheDir,
    )

    outputPath.parent?.let(Files::createDirectories)
    val schemaJson = client.downloadPackageSchemaJson(
        source = options.source,
        publisher = options.publisher,
        name = options.name,
        version = options.version,
        forceRefresh = options.forceRefresh,
    )
    Files.writeString(outputPath, schemaJson)

    val javaSdkOutputPath = options.javaSdkOutputPath
    if (javaSdkOutputPath != null) {
        val jarPath = client.downloadPackageJavaSdkJar(
            source = options.source,
            publisher = options.publisher,
            name = options.name,
            version = options.version,
            forceRefresh = options.forceRefresh,
            mavenRepoBaseUrl = options.mavenRepoBaseUrl,
        )
        javaSdkOutputPath.parent?.let(Files::createDirectories)
        Files.copy(jarPath, javaSdkOutputPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        println("Downloaded Pulumi Java SDK jar to ${javaSdkOutputPath.toAbsolutePath()}")
    }

    println("Downloaded Pulumi schema to ${outputPath.toAbsolutePath()}")
}

internal fun parseCliArgs(args: Array<String>): Options? {
    if (args.size < 4) return null

    val source = args[0]
    val publisher = args[1]
    val name = args[2]
    val version = args[3]

    var outputPath: Path? = null
    var javaSdkOutputPath: Path? = null
    var cacheDir = PulumiSchemaDownloadClient.DEFAULT_CACHE_DIR
    var baseUrl = PulumiSchemaDownloadClient.DEFAULT_BASE_PATH
    var mavenRepoBaseUrl = PulumiSchemaDownloadClient.DEFAULT_MAVEN_REPOSITORY_BASE_URL
    var forceRefresh = false

    var i = 4
    while (i < args.size) {
        when (args[i]) {
            "--output", "-o" -> {
                if (i + 1 >= args.size) return null
                outputPath = Paths.get(args[++i])
            }
            "--cache-dir" -> {
                if (i + 1 >= args.size) return null
                cacheDir = Paths.get(args[++i])
            }
            "--java-sdk-output" -> {
                if (i + 1 >= args.size) return null
                javaSdkOutputPath = Paths.get(args[++i])
            }
            "--base-url" -> {
                if (i + 1 >= args.size) return null
                baseUrl = args[++i]
            }
            "--maven-repo" -> {
                if (i + 1 >= args.size) return null
                mavenRepoBaseUrl = args[++i]
            }
            "--force-refresh" -> forceRefresh = true
            "--help", "-h" -> return null
            else -> return null
        }
        i++
    }

    return Options(
        source = source,
        publisher = publisher,
        name = name,
        version = version,
        outputPath = outputPath,
        javaSdkOutputPath = javaSdkOutputPath,
        cacheDir = cacheDir,
        baseUrl = baseUrl,
        mavenRepoBaseUrl = mavenRepoBaseUrl,
        forceRefresh = forceRefresh,
    )
}

private fun printUsage() {
    println(
        """
        Pulumi schema downloader

        Usage:
          pulumi-schema-download <source> <publisher> <name> <version> [options]

        Options:
          --output, -o PATH     Write the schema JSON to PATH (default: build/downloaded-schemas/<...>/schema.json)
          --java-sdk-output PATH
                               Also download the package Java SDK jar to PATH
          --cache-dir DIR       Cache directory for downloaded schemas (default: build/downloaded-schemas)
          --base-url URL        Pulumi API base URL (default: https://api.pulumi.com)
          --maven-repo URL      Maven repository base URL for Java SDK jars (default: https://repo1.maven.org/maven2)
          --force-refresh       Ignore cache and re-download
          --help, -h            Show this help message

        Examples:
          pulumi-schema-download pulumi pulumi command 1.2.1
          pulumi-schema-download pulumi pulumi command 1.2.1 --java-sdk-output build/schemas/command-java-sdk.jar
          pulumi-schema-download pulumi pulumi command latest --output build/schemas/command.json
        """.trimIndent()
    )
}

internal data class Options(
    val source: String,
    val publisher: String,
    val name: String,
    val version: String,
    val outputPath: Path?,
    val javaSdkOutputPath: Path?,
    val cacheDir: Path,
    val baseUrl: String,
    val mavenRepoBaseUrl: String,
    val forceRefresh: Boolean,
)
