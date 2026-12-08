package com.nirima.pulumi.kts

import com.nirima.pulumi.codegen.kotlin.KotlinDslCodeGenerator
import com.nirima.pulumi.codegen.openapi.PulumiSchemaDownloadClient
import com.nirima.pulumi.codegen.schema.PulumiSchemaParser
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.zip.ZipFile
import kotlin.io.path.createTempFile
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * Supports lightweight include directives in `.pulumi.kts` scripts, e.g. `@include("command")`.
 *
 * Includes are cached under the script parent directory in
 * `.pulumi-libs/<source>/<publisher>/<plugin>/<version>/` and are
 * resolved by dynamically downloading schema + Java SDK jar, generating Kotlin DSL source,
 * compiling it to classes, and packaging `kotlin/dsl.jar`.
 */
internal class IncludeDirectiveProcessor {

    fun preprocess(script: File): ProcessedScript {
        val lines = script.readLines()
        val includes = mutableListOf<IncludeRef>()
        var requiresLegacyRewrite = false
        val sanitized = lines.map { line ->
            val parsed = parseIncludeLine(line)
            if (parsed.includes.isNotEmpty()) {
                includes += parsed.includes
            }
            if (parsed.isLegacySyntax) {
                requiresLegacyRewrite = true
            }
            if (parsed.stripLine) {
                ""
            } else {
                line
            }
        }

        if (includes.isEmpty()) {
            return ProcessedScript(scriptFile = script, extraClasspath = emptyList(), tempFile = null)
        }

        val scriptDir = script.parentFile
        val extraClasspath = includes
            .flatMap { include -> resolveInclude(include, scriptDir) }
            .distinctBy { it.absolutePath }

        if (!requiresLegacyRewrite) {
            return ProcessedScript(scriptFile = script, extraClasspath = extraClasspath, tempFile = null)
        }

        val transformed = createTempFile(
            directory = scriptDir?.toPath(),
            prefix = "pulumi-include-",
            suffix = ".pulumi.kts"
        ).toFile().apply {
            writeText(sanitized.joinToString("\n"))
            deleteOnExit()
        }

        return ProcessedScript(scriptFile = transformed, extraClasspath = extraClasspath, tempFile = transformed)
    }

    fun resolveFromSource(scriptText: String, scriptDir: File?): List<File> {
        val includes = scriptText
            .lineSequence()
            .flatMap { parseIncludeLine(it).includes.asSequence() }
            .toList()
        if (includes.isEmpty()) return emptyList()
        return includes
            .flatMap { include -> resolveInclude(include, scriptDir) }
            .distinctBy { it.absolutePath }
    }

    private fun parseIncludeLine(line: String): ParsedIncludeLine {
        val trimmed = line.trim()

        LEGACY_INCLUDE_REGEX.matchEntire(trimmed)?.let { match ->
            val include = parseIncludeSpec(match.groupValues[1].trim())
            return if (include == null) ParsedIncludeLine(emptyList(), stripLine = false, isLegacySyntax = false)
            else ParsedIncludeLine(listOf(include), stripLine = true, isLegacySyntax = true)
        }

        FILE_INCLUDE_REGEX.matchEntire(trimmed)?.let { match ->
            val includes = QUOTED_VALUE_REGEX.findAll(match.groupValues[1])
                .mapNotNull { quoted -> parseIncludeSpec(quoted.groupValues[1].trim()) }
                .toList()
            // Keep @file:Include in-place so any sibling @file:Import keeps source-relative behavior.
            return ParsedIncludeLine(includes, stripLine = false, isLegacySyntax = false)
        }

        return ParsedIncludeLine(emptyList(), stripLine = false, isLegacySyntax = false)
    }

    private fun parseIncludeSpec(spec: String): IncludeRef? {
        if (spec.isEmpty()) return null
        val versionSplit = spec.split(":")
        val hasVersion = versionSplit.size >= 2 && looksLikeVersion(versionSplit.last())
        val namePart = if (hasVersion) versionSplit.dropLast(1).joinToString(":") else spec
        val version = if (hasVersion) versionSplit.last() else null

        val pathParts = namePart.split("/").filter { it.isNotBlank() }
        return when (pathParts.size) {
            1 -> IncludeRef(source = null, publisher = null, name = pathParts[0], version = version)
            2 -> IncludeRef(source = null, publisher = pathParts[0], name = pathParts[1], version = version)
            else -> IncludeRef(
                source = pathParts[0],
                publisher = pathParts[1],
                name = pathParts.drop(2).joinToString("/"),
                version = version,
            )
        }
    }

    private fun resolveInclude(include: IncludeRef, scriptDir: File?): List<File> {
        if (scriptDir == null) return emptyList()

        val candidate = RuntimeCandidate(
            source = include.source ?: "pulumi",
            publisher = include.publisher ?: "pulumi",
            name = resolvePluginName(include.name),
            version = include.version ?: "latest",
        )

        return runCatching { materializeFromCache(scriptDir, candidate) }
            .onFailure { ex ->
                System.err.println("[WARNING] Failed to materialize include '${include.name}': ${ex.message}")
            }
            .getOrDefault(emptyList())
    }

    private fun materializeFromCache(scriptDir: File, candidate: RuntimeCandidate): List<File> {
        val pluginCacheDir = File(
            File(scriptDir, CACHE_ROOT_DIR_NAME),
            cachePluginPath(candidate) + "/" + cacheVersionSegment(candidate.version),
        )
        val schemaFile = File(pluginCacheDir, "schema.json")
        val javaSdkJar = File(pluginCacheDir, "java-sdk.jar")
        val kotlinDir = File(pluginCacheDir, "kotlin")
        val generatedSrcDir = File(kotlinDir, "src")
        val classesDir = File(kotlinDir, "classes")
        val dslJar = File(kotlinDir, "dsl.jar")
        val metadataFile = File(pluginCacheDir, "include.properties")
        val cacheKey = "${candidate.source}/${candidate.publisher}/${candidate.name}:${candidate.version}"

        // If the caller pre-populated .pulumi-libs manually, trust it and skip regeneration.
        if (javaSdkJar.isFile && dslJar.isFile) {
            return listOf(dslJar, javaSdkJar)
        }

        val upToDate = metadataFile.isFile && metadataFile.readText().trim() == cacheKey &&
            javaSdkJar.isFile && dslJar.isFile
        if (upToDate) {
            return listOf(dslJar, javaSdkJar)
        }

        // If both primary inputs are already present locally, regenerate DSL without network calls.
        val hasLocalInputs = schemaFile.isFile && javaSdkJar.isFile

        Files.createDirectories(pluginCacheDir.toPath())
        if (!hasLocalInputs) {
            val downloadCacheDir = Files.createTempDirectory("pulumi-include-download-cache-")
            try {
                // Pre-seed temp cache from canonical files so existing java-sdk/schema are reused.
                seedBundleCacheFromLocal(downloadCacheDir, candidate, schemaFile, javaSdkJar)

                val bundle = PulumiSchemaDownloadClient(cacheDir = downloadCacheDir).downloadPackageBundle(
                    source = candidate.source,
                    publisher = candidate.publisher,
                    name = candidate.name,
                    version = candidate.version,
                    forceRefresh = false,
                )
                if (!schemaFile.isFile) {
                    Files.copy(bundle.schemaJsonPath, schemaFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                if (!javaSdkJar.isFile) {
                    Files.copy(bundle.javaSdkJarPath, javaSdkJar.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                downloadCacheDir.toFile().deleteRecursively()
            }
        }

        if (generatedSrcDir.exists()) generatedSrcDir.deleteRecursively()
        if (classesDir.exists()) classesDir.deleteRecursively()
        dslJar.delete()

        return runCatching {
            val schema = PulumiSchemaParser.parseFile(schemaFile.toPath())
            val generatedFiles = KotlinDslCodeGenerator(schema).generate()
            generatedFiles.forEach { (relative, content) ->
                val destination = File(generatedSrcDir, relative)
                destination.parentFile.mkdirs()
                destination.writeText(content)
            }

            compileKotlinSourcesToJar(
                sourceDir = generatedSrcDir,
                classesDir = classesDir,
                outputJar = dslJar,
                additionalClasspath = listOf(javaSdkJar),
            )

            metadataFile.writeText(cacheKey)
            listOf(dslJar, javaSdkJar)
        }.getOrElse { compileFailure ->
            val adopted = tryAdoptPrebuiltDslJar(scriptDir, candidate.name, dslJar)
            if (adopted) {
                System.err.println(
                    "[WARNING] Falling back to prebuilt DSL jar for include '${candidate.name}' after dynamic compile failure: ${compileFailure.message}"
                )
                return listOf(dslJar, javaSdkJar)
            }
            throw compileFailure
        }
    }

    private fun compileKotlinSourcesToJar(
        sourceDir: File,
        classesDir: File,
        outputJar: File,
        additionalClasspath: List<File>,
    ) {
        val sourceFiles = sourceDir
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        require(sourceFiles.isNotEmpty()) { "No generated Kotlin sources found under ${sourceDir.absolutePath}" }

        classesDir.mkdirs()
        val compileClasspathEntries = (currentProcessClasspathEntries() + additionalClasspath)
            .distinctBy { it.absolutePath }

        if (debugEnabled()) {
            System.err.println("[DEBUG] include-compile classpath entries: ${compileClasspathEntries.size}")
            compileClasspathEntries.forEach { entry ->
                System.err.println("[DEBUG]   cp: ${entry.absolutePath}")
            }
        }

        val compileClasspath = compileClasspathEntries.joinToString(File.pathSeparator) { it.absolutePath }

        val args = mutableListOf(
            "-jvm-target", "17",
            "-no-stdlib",
            "-no-reflect",
            "-classpath", compileClasspath,
            "-d", classesDir.absolutePath,
        )
        sourceFiles.mapTo(args) { it.absolutePath }

        val exitCode = K2JVMCompiler().exec(System.err, *args.toTypedArray())
        require(exitCode == ExitCode.OK) {
            "Failed compiling generated Kotlin DSL sources for include. Compiler exit: $exitCode"
        }

        createJarFromDirectory(classesDir.toPath(), outputJar.toPath())
    }

    private fun tryAdoptPrebuiltDslJar(scriptDir: File, pluginName: String, targetDslJar: File): Boolean {
        val candidates = candidatePrebuiltDslJars(scriptDir, pluginName)
        val selected = candidates.firstOrNull { it.isFile && jarContainsDslEntry(it, pluginName) } ?: return false
        Files.createDirectories(targetDslJar.parentFile.toPath())
        Files.copy(selected.toPath(), targetDslJar.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    private fun candidatePrebuiltDslJars(scriptDir: File, pluginName: String): Sequence<File> {
        val searchRoots = generateSequence(scriptDir) { it.parentFile }
            .take(8)
            .toList()

        val directCandidates = buildList {
            searchRoots.forEach { root ->
                add(File(root, "libs/io.muehlbachler.pulumi.$pluginName.jar"))
                add(File(root, "backup/$pluginName/build/libs/$pluginName.jar"))
            }
        }

        val nestedCandidates = searchRoots.asSequence().flatMap { root ->
            sequence {
                val libsDir = File(root, "backup/$pluginName/build/libs")
                if (libsDir.isDirectory) {
                    libsDir.listFiles { file -> file.isFile && file.extension == "jar" }
                        ?.sortedByDescending { it.lastModified() }
                        ?.forEach { yield(it) }
                }
            }
        }

        return (directCandidates.asSequence() + nestedCandidates)
            .distinctBy { it.absolutePath }
    }

    private fun jarContainsDslEntry(jarFile: File, pluginName: String): Boolean = runCatching {
        ZipFile(jarFile).use { zip ->
            val expected = "/$pluginName/dsl/"
            zip.entries().asSequence().any { entry ->
                !entry.isDirectory && entry.name.endsWith("DslKt.class") && entry.name.contains(expected)
            }
        }
    }.getOrDefault(false)

    private fun debugEnabled(): Boolean {
        val flag = System.getProperty(DEBUG_FLAG_PROPERTY)
            ?: System.getenv(DEBUG_FLAG_ENV)
            ?: return false
        return flag.equals("1") || flag.equals("true", ignoreCase = true) || flag.equals("yes", ignoreCase = true)
    }

    private fun createJarFromDirectory(classesDir: Path, outputJar: Path) {
        Files.createDirectories(outputJar.parent)
        JarOutputStream(Files.newOutputStream(outputJar)).use { jar ->
            Files.walk(classesDir)
                .filter { Files.isRegularFile(it) }
                .forEach { file ->
                    val entryName = classesDir.relativize(file).toString().replace(File.separatorChar, '/')
                    jar.putNextEntry(JarEntry(entryName))
                    Files.copy(file, jar)
                    jar.closeEntry()
                }
        }
    }

    private fun currentProcessClasspathEntries(): List<File> =
        System.getProperty("java.class.path")
            .split(File.pathSeparatorChar)
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(::File)
            .filter(File::exists)
            .toList()

    private fun resolvePluginName(name: String): String = NAME_ALIASES[name] ?: name

    private fun looksLikeVersion(token: String): Boolean = token.firstOrNull()?.isDigit() == true

    private fun cacheVersionSegment(version: String): String =
        version.trim().ifEmpty { "latest" }

    private fun cachePluginPath(candidate: RuntimeCandidate): String =
        (listOf(candidate.source, candidate.publisher) +
            candidate.name.split('/').filter { it.isNotBlank() })
            .joinToString("/")

    private fun seedBundleCacheFromLocal(
        cacheDir: Path,
        candidate: RuntimeCandidate,
        schemaFile: File,
        javaSdkJar: File,
    ) {
        val bundleDir = cacheDir.resolve(
            listOf("packages", candidate.source, candidate.publisher, candidate.name, candidate.version)
                .joinToString("/")
        )

        if (schemaFile.isFile) {
            val targetSchema = bundleDir.resolve("schema.json")
            Files.createDirectories(targetSchema.parent)
            Files.copy(schemaFile.toPath(), targetSchema, StandardCopyOption.REPLACE_EXISTING)
        }

        if (javaSdkJar.isFile) {
            val targetJar = bundleDir.resolve("java-sdk.jar")
            Files.createDirectories(targetJar.parent)
            Files.copy(javaSdkJar.toPath(), targetJar, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    data class ProcessedScript(
        val scriptFile: File,
        val extraClasspath: List<File>,
        val tempFile: File?,
    )

    private data class IncludeRef(
        val source: String?,
        val publisher: String?,
        val name: String,
        val version: String?,
    )

    private data class RuntimeCandidate(
        val source: String,
        val publisher: String,
        val name: String,
        val version: String,
    )

    private data class ParsedIncludeLine(
        val includes: List<IncludeRef>,
        val stripLine: Boolean,
        val isLegacySyntax: Boolean,
    )

    companion object {
        private const val CACHE_ROOT_DIR_NAME = ".pulumi-libs"
        private const val DEBUG_FLAG_PROPERTY = "pulumi.include.debug"
        private const val DEBUG_FLAG_ENV = "PULUMI_INCLUDE_DEBUG"

        private val NAME_ALIASES = mapOf(
            "proxmox" to "proxmoxve",
        )

        private val LEGACY_INCLUDE_REGEX = Regex("""^@include\(\s*\"([^\"]+)\"\s*\)\s*$""")
        private val FILE_INCLUDE_REGEX = Regex("""^@file:Include\((.*)\)\s*$""")
        private val QUOTED_VALUE_REGEX = Regex("\"([^\"]+)\"")
    }
}


