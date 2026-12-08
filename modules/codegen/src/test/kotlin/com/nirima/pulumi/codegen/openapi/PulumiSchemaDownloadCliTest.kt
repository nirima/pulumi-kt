package com.nirima.pulumi.codegen.openapi

import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PulumiSchemaDownloadCliTest {
    @Test
    fun `default output path is stable`() {
        val path = PulumiSchemaDownloadClient.defaultOutputPath(
            source = "pulumi",
            publisher = "pulumi",
            name = "command",
            version = "1.2.1",
            baseDir = Paths.get("build/downloaded-schemas"),
        )

        assertEquals(
            Paths.get("build/downloaded-schemas/pulumi/pulumi/command/1.2.1/schema.json"),
            path,
        )
    }

    @Test
    fun `parse args rejects missing required values`() {
        assertNull(
            parseCliArgs(arrayOf("pulumi", "pulumi", "command")),
            "Expected null when version is missing"
        )
    }

    @Test
    fun `parse args accepts valid values`() {
        val options = parseCliArgs(
            arrayOf(
                "pulumi",
                "pulumi",
                "command",
                "1.2.1",
                "--force-refresh",
                "--java-sdk-output",
                "build/schemas/command-java-sdk.jar",
                "--maven-repo",
                "https://repo1.maven.org/maven2",
            )
        )
        assertNotNull(options)
        assertEquals("pulumi", options.source)
        assertEquals("1.2.1", options.version)
        assertEquals(Paths.get("build/schemas/command-java-sdk.jar"), options.javaSdkOutputPath)
        assertEquals("https://repo1.maven.org/maven2", options.mavenRepoBaseUrl)
    }
}

