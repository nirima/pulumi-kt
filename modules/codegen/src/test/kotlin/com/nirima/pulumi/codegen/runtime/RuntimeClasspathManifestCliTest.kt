package com.nirima.pulumi.codegen.runtime

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class RuntimeClasspathManifestCliTest {
    @Test
    fun `writes absolute newline-delimited classpath entries`() {
        val tempDir = Files.createTempDirectory("runtime-classpath-test")
        val output = tempDir.resolve("runtime-classpath.txt")
        val jar1 = tempDir.resolve("a.jar")
        val jar2 = tempDir.resolve("b.jar")

        writeClasspathManifest(output, listOf(jar1, jar2))

        val lines = Files.readAllLines(output)
        assertEquals(2, lines.size)
        assertEquals(jar1.toAbsolutePath().normalize().toString(), lines[0])
        assertEquals(jar2.toAbsolutePath().normalize().toString(), lines[1])
    }
}

