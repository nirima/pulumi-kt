package com.nirima.pulumi.codegen.runtime

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * Writes a newline-delimited classpath manifest.
 *
 * Usage:
 *   runtime-classpath-manifest <output-file> <entry1> [entry2...]
 */
fun main(args: Array<String>) {
    if (args.size < 2) {
        System.err.println("Usage: runtime-classpath-manifest <output-file> <entry1> [entry2...]")
        exitProcess(1)
    }

    val outputFile = Paths.get(args[0])
    val entries = args.drop(1).map(Paths::get)
    writeClasspathManifest(outputFile, entries)
    println("Runtime classpath manifest: ${outputFile.toAbsolutePath()}")
}

internal fun writeClasspathManifest(outputFile: Path, entries: List<Path>) {
    outputFile.parent?.let(Files::createDirectories)
    val payload = entries.joinToString(separator = "\n", postfix = "\n") { it.toAbsolutePath().normalize().toString() }
    Files.writeString(outputFile, payload)
}

