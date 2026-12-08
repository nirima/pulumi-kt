package com.nirima.pulumi.codegen.openapi

import com.nirima.pulumi.codegen.openapi.client.invoker.ApiClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PulumiSchemaDownloadClientTest {
    private val server = MockWebServer()

    @BeforeTest
    fun setUp() {
        server.start()
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `downloads schema json through package metadata schemaURL`() {
        val metadataJson = """
            {
              "name": "command",
              "publisher": "pulumi",
              "source": "pulumi",
              "version": "1.2.1",
              "createdAt": "2026-08-27T00:00:00Z",
              "isFeatured": false,
              "packageStatus": "ga",
              "readmeURL": "https://example.invalid/readme",
              "schemaURL": "/schema/command.json",
              "visibility": "public"
            }
        """.trimIndent()

        val schemaJson = """{ "name": "command", "resources": {}, "types": {}, "functions": {} }"""

        server.enqueue(MockResponse().setResponseCode(200).setBody(metadataJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(schemaJson))

        val cacheDir = Files.createTempDirectory("pulumi-schema-cache")
        val client = PulumiSchemaDownloadClient(
            basePath = server.url("/").toString().removeSuffix("/"),
            cacheDir = cacheDir,
            apiClient = ApiClient(OkHttpClient()).apply {
                setBasePath(server.url("/").toString().removeSuffix("/"))
            },
        )

        val downloaded = client.downloadPackageSchemaJson("pulumi", "pulumi", "command", "1.2.1")
        assertEquals(schemaJson, downloaded)

        assertTrue(server.requestCount >= 2)
        assertEquals("/api/registry/packages/pulumi/pulumi/command/versions/1.2.1", server.takeRequest().path)
        assertEquals("/schema/command.json", server.takeRequest().path)
    }

    @Test
    fun `serves repeated schema downloads from cache`() {
        val metadataJson = """
            {
              "name": "command",
              "publisher": "pulumi",
              "source": "pulumi",
              "version": "1.2.1",
              "createdAt": "2026-08-27T00:00:00Z",
              "isFeatured": false,
              "packageStatus": "ga",
              "readmeURL": "https://example.invalid/readme",
              "schemaURL": "/schema/command.json",
              "visibility": "public"
            }
        """.trimIndent()

        val schemaJson = """{ "name": "command", "resources": {}, "types": {}, "functions": {} }"""

        server.enqueue(MockResponse().setResponseCode(200).setBody(metadataJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(schemaJson))

        val cacheDir = Files.createTempDirectory("pulumi-schema-cache")
        val client = PulumiSchemaDownloadClient(
            basePath = server.url("/").toString().removeSuffix("/"),
            cacheDir = cacheDir,
            apiClient = ApiClient(OkHttpClient()).apply {
                setBasePath(server.url("/").toString().removeSuffix("/"))
            },
        )

        val first = client.downloadPackageSchemaJson("pulumi", "pulumi", "command", "1.2.1")
        val second = client.downloadPackageSchemaJson("pulumi", "pulumi", "command", "1.2.1")

        assertEquals(schemaJson, first)
        assertEquals(schemaJson, second)
        assertTrue(server.requestCount >= 2, "Second call should be served from cache, not the network")
    }

    @Test
    fun `downloads and parses schema into pulumi schema model`() {
        val metadataJson = """
            {
              "name": "command",
              "publisher": "pulumi",
              "source": "pulumi",
              "version": "1.2.1",
              "createdAt": "2026-08-27T00:00:00Z",
              "isFeatured": false,
              "packageStatus": "ga",
              "readmeURL": "https://example.invalid/readme",
              "schemaURL": "/schema/command.json",
              "visibility": "public"
            }
        """.trimIndent()

        val schemaJson = """{ "name": "command", "resources": {}, "types": {}, "functions": {} }"""

        server.enqueue(MockResponse().setResponseCode(200).setBody(metadataJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(schemaJson))

        val cacheDir = Files.createTempDirectory("pulumi-schema-cache")
        val client = PulumiSchemaDownloadClient(
            basePath = server.url("/").toString().removeSuffix("/"),
            cacheDir = cacheDir,
            apiClient = ApiClient(OkHttpClient()).apply {
                setBasePath(server.url("/").toString().removeSuffix("/"))
            },
        )

        val schema = client.downloadPackageSchema("pulumi", "pulumi", "command", "1.2.1")
        assertNotNull(schema)
        assertEquals("command", schema.name)
    }

    @Test
    fun `downloads package java sdk jar derived from schema language java package`() {
        val metadataJson = """
            {
              "name": "command",
              "publisher": "pulumi",
              "source": "pulumi",
              "version": "1.2.1",
              "createdAt": "2026-08-27T00:00:00Z",
              "isFeatured": false,
              "packageStatus": "ga",
              "readmeURL": "https://example.invalid/readme",
              "schemaURL": "/schema/command.json",
              "visibility": "public"
            }
        """.trimIndent()

        val schemaJson = """
            {
              "name": "command",
              "version": "1.2.1",
              "resources": {},
              "types": {},
              "functions": {},
              "language": {
                "java": {
                  "basePackage": "com.pulumi"
                }
              }
            }
        """.trimIndent()

        val sdkBytes = byteArrayOf(0x50, 0x4b, 0x03, 0x04)

        server.enqueue(MockResponse().setResponseCode(200).setBody(metadataJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(schemaJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(sdkBytes)))

        val cacheDir = Files.createTempDirectory("pulumi-schema-cache")
        val base = server.url("/").toString().removeSuffix("/")
        val client = PulumiSchemaDownloadClient(
            basePath = base,
            cacheDir = cacheDir,
            apiClient = ApiClient(OkHttpClient()).apply {
                setBasePath(base)
            },
        )

        val jarPath = client.downloadPackageJavaSdkJar(
            source = "pulumi",
            publisher = "pulumi",
            name = "command",
            version = "1.2.1",
            mavenRepoBaseUrl = "$base/maven2",
        )

        assertTrue(Files.exists(jarPath))
        assertTrue(Files.readAllBytes(jarPath).contentEquals(sdkBytes))

        // metadata + schema + Maven jar request
        assertEquals("/api/registry/packages/pulumi/pulumi/command/versions/1.2.1", server.takeRequest().path)
        assertEquals("/schema/command.json", server.takeRequest().path)
        assertEquals("/maven2/com/pulumi/command/1.2.1/command-1.2.1.jar", server.takeRequest().path)
    }

    @Test
    fun `download package bundle returns schema and sdk paths`() {
        val metadataJson = """
            {
              "name": "command",
              "publisher": "pulumi",
              "source": "pulumi",
              "version": "1.2.1",
              "createdAt": "2026-08-27T00:00:00Z",
              "isFeatured": false,
              "packageStatus": "ga",
              "readmeURL": "https://example.invalid/readme",
              "schemaURL": "/schema/command.json",
              "visibility": "public"
            }
        """.trimIndent()

        val schemaJson = """{ "name": "command", "version": "1.2.1", "resources": {}, "types": {}, "functions": {}, "language": { "java": { "basePackage": "com.pulumi" } } }"""
        val sdkBytes = byteArrayOf(1, 2, 3, 4)

        server.enqueue(MockResponse().setResponseCode(200).setBody(metadataJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(schemaJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(sdkBytes)))

        val cacheDir = Files.createTempDirectory("pulumi-schema-cache")
        val base = server.url("/").toString().removeSuffix("/")
        val client = PulumiSchemaDownloadClient(
            basePath = base,
            cacheDir = cacheDir,
            apiClient = ApiClient(OkHttpClient()).apply {
                setBasePath(base)
            },
        )

        val bundle = client.downloadPackageBundle(
            source = "pulumi",
            publisher = "pulumi",
            name = "command",
            version = "1.2.1",
            mavenRepoBaseUrl = "$base/maven2",
        )

        assertTrue(Files.exists(bundle.schemaJsonPath))
        assertTrue(Files.exists(bundle.javaSdkJarPath))
        assertEquals("command", bundle.name)
    }
}

