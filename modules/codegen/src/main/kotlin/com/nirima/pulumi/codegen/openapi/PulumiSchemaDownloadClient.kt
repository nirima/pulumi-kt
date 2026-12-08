@file:Suppress("unused")

package com.nirima.pulumi.codegen.openapi

import com.nirima.pulumi.codegen.openapi.client.api.RegistryApi
import com.nirima.pulumi.codegen.openapi.client.invoker.ApiClient
import com.nirima.pulumi.codegen.openapi.client.model.PackageMetadata
import com.nirima.pulumi.codegen.schema.PulumiSchemaParser
import com.nirima.pulumi.codegen.schema.javaPackageName
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Small Kotlin wrapper over the generated Pulumi registry OpenAPI client.
 *
 * This gives the codegen pipeline a simple API for downloading a package schema JSON
 * suitable for passing directly into the schema parser / code generation steps.
 */
class PulumiSchemaDownloadClient(
    basePath: String = DEFAULT_BASE_PATH,
    private val cacheDir: Path = DEFAULT_CACHE_DIR,
    private val apiClient: ApiClient = ApiClient(OkHttpClient()).apply {
        setBasePath(basePath)
    },
) {
    private val registryApi = RegistryApi(apiClient)
    private val httpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()

    fun listPackages(
        asc: Boolean? = null,
        continuationToken: String? = null,
        limit: Long? = null,
        name: String? = null,
        orgLogin: String? = null,
        packageType: String? = null,
        publisher: String? = null,
        search: String? = null,
        sort: String? = null,
        usage: String? = null,
        visibility: String? = null,
    ): com.nirima.pulumi.codegen.openapi.client.model.ListPackagesResponse = registryApi.listPackages(
        asc,
        continuationToken,
        limit,
        name,
        orgLogin,
        packageType,
        publisher,
        search,
        sort,
        usage,
        visibility,
    )

    fun getPackageMetadata(
        source: String,
        publisher: String,
        name: String,
        version: String,
    ): PackageMetadata = registryApi.getPackageVersion(source, publisher, name, version)

    fun downloadPackageSchemaJson(
        source: String,
        publisher: String,
        name: String,
        version: String,
        forceRefresh: Boolean = false,
    ): String {
        val cachePath = packageSchemaCachePath(source, publisher, name, version)
        if (!forceRefresh) {
            readCachedText(cachePath)?.let { cached ->
                if (canParsePulumiSchemaJson(cached)) {
                    return cached
                }
            }
        }

        val metadata = getPackageMetadata(source, publisher, name, version)
        val schemaUrl = metadata.schemaURL
        return downloadSchemaJsonFromUrl(schemaUrl, cachePath = cachePath, forceRefresh = forceRefresh)
    }

    fun downloadPackageSchema(
        source: String,
        publisher: String,
        name: String,
        version: String,
        forceRefresh: Boolean = false,
    ) = PulumiSchemaParser.parse(
        downloadPackageSchemaJson(source, publisher, name, version, forceRefresh),
    )

    fun downloadPackageJavaSdkJar(
        source: String,
        publisher: String,
        name: String,
        version: String,
        forceRefresh: Boolean = false,
        mavenRepoBaseUrl: String = DEFAULT_MAVEN_REPOSITORY_BASE_URL,
    ): Path {
        val cachePath = packageJavaSdkCachePath(source, publisher, name, version)
        if (!forceRefresh && Files.exists(cachePath)) {
            return cachePath
        }

        val metadata = getPackageMetadata(source, publisher, name, version)
        val schemaJson = schemaJsonForSdkResolution(metadata, forceRefresh)
        val jarUrl = resolveMavenSdkJarUrl(metadata = metadata, schemaJson = schemaJson, mavenRepoBaseUrl = mavenRepoBaseUrl)

        downloadBinaryFromUrl(
            url = jarUrl,
            destination = cachePath,
            forceRefresh = forceRefresh,
        )

        return cachePath
    }

    fun downloadPackageBundle(
        source: String,
        publisher: String,
        name: String,
        version: String,
        forceRefresh: Boolean = false,
        mavenRepoBaseUrl: String = DEFAULT_MAVEN_REPOSITORY_BASE_URL,
    ): PulumiPackageBundle {
        val metadata = getPackageMetadata(source, publisher, name, version)
        val schemaPath = packageSchemaCachePath(source, publisher, name, version)
        val schemaJson = downloadSchemaJsonFromUrl(metadata.schemaURL, cachePath = schemaPath, forceRefresh = forceRefresh)
        if (!Files.exists(schemaPath)) {
            writeCachedText(schemaPath, schemaJson)
        }

        val sdkJarPath = packageJavaSdkCachePath(source, publisher, name, version)
        val jarUrl = runCatching {
            resolveMavenSdkJarUrl(metadata = metadata, schemaJson = schemaJson, mavenRepoBaseUrl = mavenRepoBaseUrl)
        }.getOrElse {
            val refreshedSchema = downloadSchemaJsonFromUrl(metadata.schemaURL, cachePath = schemaPath, forceRefresh = true)
            resolveMavenSdkJarUrl(metadata = metadata, schemaJson = refreshedSchema, mavenRepoBaseUrl = mavenRepoBaseUrl)
        }
        downloadBinaryFromUrl(
            url = jarUrl,
            destination = sdkJarPath,
            forceRefresh = forceRefresh,
        )

        return PulumiPackageBundle(
            source = source,
            publisher = publisher,
            name = name,
            version = version,
            schemaJsonPath = schemaPath,
            javaSdkJarPath = sdkJarPath,
        )
    }

    fun downloadSchemaJsonFromUrl(
        schemaUrl: String,
        forceRefresh: Boolean = false,
    ): String = downloadSchemaJsonFromUrl(
        schemaUrl = schemaUrl,
        cachePath = urlSchemaCachePath(schemaUrl),
        forceRefresh = forceRefresh,
    )

    fun writePackageSchemaJson(
        destination: Path,
        source: String,
        publisher: String,
        name: String,
        version: String,
        forceRefresh: Boolean = false,
    ): Path {
        destination.parent?.let(Files::createDirectories)
        Files.writeString(destination, downloadPackageSchemaJson(source, publisher, name, version, forceRefresh))
        return destination
    }

    private fun downloadSchemaJsonFromUrl(
        schemaUrl: String,
        cachePath: Path,
        forceRefresh: Boolean,
    ): String {
        if (!forceRefresh) {
            readCachedText(cachePath)?.let { cached ->
                if (canParsePulumiSchemaJson(cached)) {
                    return cached
                }
            }
        }

        val request = HttpRequest.newBuilder(URI.create(resolveUrl(schemaUrl)))
            .header("Accept", "application/json")
            .GET()
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() !in 200..299) {
            error("Failed to download schema JSON from $schemaUrl: HTTP ${response.statusCode()}")
        }

        val body = decodeSchemaBody(response)
        if (!canParsePulumiSchemaJson(body)) {
            if (!forceRefresh) {
                return downloadSchemaJsonFromUrl(schemaUrl = schemaUrl, cachePath = cachePath, forceRefresh = true)
            }
            error("Downloaded schema from $schemaUrl but response is not valid Pulumi schema JSON")
        }
        writeCachedText(cachePath, body)
        return body
    }

    private fun decodeSchemaBody(response: HttpResponse<ByteArray>): String {
        val bytes = response.body()
        val encoding = response.headers().firstValue("Content-Encoding").orElse("").lowercase()
        val shouldDecompress =
            encoding.contains("gzip") ||
                (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())

        val decodedBytes = if (shouldDecompress) {
            GZIPInputStream(ByteArrayInputStream(bytes)).readBytes()
        } else {
            bytes
        }

        return decodedBytes.toString(StandardCharsets.UTF_8)
    }

    private fun downloadBinaryFromUrl(
        url: String,
        destination: Path,
        forceRefresh: Boolean,
    ) {
        if (!forceRefresh && Files.exists(destination)) {
            return
        }

        val request = HttpRequest.newBuilder(URI.create(url))
            .header("Accept", "application/java-archive, application/octet-stream")
            .GET()
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() !in 200..299) {
            error("Failed to download artifact from $url: HTTP ${response.statusCode()}")
        }

        destination.parent?.let(Files::createDirectories)
        Files.write(destination, response.body())
    }

    private fun buildMavenJarUrl(
        mavenRepoBaseUrl: String,
        groupId: String,
        artifactId: String,
        version: String,
    ): String {
        val base = mavenRepoBaseUrl.trimEnd('/')
        val groupPath = groupId.replace('.', '/')
        return "$base/$groupPath/$artifactId/$version/$artifactId-$version.jar"
    }

    private fun resolveMavenSdkJarUrl(
        metadata: PackageMetadata,
        schemaJson: String,
        mavenRepoBaseUrl: String,
    ): String {
        val schema = PulumiSchemaParser.parse(schemaJson)
        val artifactId = schema.name
        val javaPackage = schema.javaPackageName()
        check(javaPackage.endsWith(".$artifactId")) {
            "Schema java package '$javaPackage' does not end with '.$artifactId'; cannot derive Maven group id"
        }
        val groupId = javaPackage.removeSuffix(".$artifactId")
        return buildMavenJarUrl(
            mavenRepoBaseUrl = mavenRepoBaseUrl,
            groupId = groupId,
            artifactId = artifactId,
            version = metadata.version,
        )
    }

    private fun schemaJsonForSdkResolution(metadata: PackageMetadata, forceRefresh: Boolean): String {
        val cached = downloadSchemaJsonFromUrl(metadata.schemaURL, forceRefresh = forceRefresh)
        return runCatching {
            // Validate parse early so stale/corrupt cache can be repaired once.
            PulumiSchemaParser.parse(cached)
            cached
        }.getOrElse {
            val refreshed = downloadSchemaJsonFromUrl(metadata.schemaURL, forceRefresh = true)
            PulumiSchemaParser.parse(refreshed)
            refreshed
        }
    }

    private fun canParsePulumiSchemaJson(json: String): Boolean = runCatching {
        PulumiSchemaParser.parse(json)
        true
    }.getOrDefault(false)

    private fun packageSchemaCachePath(source: String, publisher: String, name: String, version: String): Path =
        cacheDir.resolve(listOf("packages", source, publisher, name, version, "schema.json").joinToString("/"))

    private fun packageJavaSdkCachePath(source: String, publisher: String, name: String, version: String): Path =
        cacheDir.resolve(listOf("packages", source, publisher, name, version, "java-sdk.jar").joinToString("/"))

    private fun urlSchemaCachePath(schemaUrl: String): Path =
        cacheDir.resolve(listOf("urls", sha256Hex(resolveUrl(schemaUrl)) + ".json").joinToString("/"))

    private fun readCachedText(path: Path): String? =
        if (Files.exists(path)) Files.readString(path) else null

    private fun writeCachedText(path: Path, content: String) {
        Files.createDirectories(path.parent)
        Files.writeString(path, content)
    }

    private fun resolveUrl(url: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        val base = apiClient.basePath.trimEnd('/')
        return base + if (url.startsWith('/')) url else "/$url"
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_BASE_PATH = "https://api.pulumi.com"
        const val DEFAULT_MAVEN_REPOSITORY_BASE_URL = "https://repo1.maven.org/maven2"
        val DEFAULT_CACHE_DIR: Path = Paths.get("build/downloaded-schemas")

        fun defaultOutputPath(
            source: String,
            publisher: String,
            name: String,
            version: String,
            baseDir: Path = DEFAULT_CACHE_DIR,
        ): Path = baseDir.resolve(listOf(source, publisher, name, version, "schema.json").joinToString("/"))

        fun defaultJavaSdkOutputPath(
            source: String,
            publisher: String,
            name: String,
            version: String,
            baseDir: Path = DEFAULT_CACHE_DIR,
        ): Path = baseDir.resolve(listOf(source, publisher, name, version, "java-sdk.jar").joinToString("/"))
    }
}

data class PulumiPackageBundle(
    val source: String,
    val publisher: String,
    val name: String,
    val version: String,
    val schemaJsonPath: Path,
    val javaSdkJarPath: Path,
)

