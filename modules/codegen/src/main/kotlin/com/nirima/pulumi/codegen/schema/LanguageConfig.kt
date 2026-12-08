package com.nirima.pulumi.codegen.schema

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

// ─── Java language config ─────────────────────────────────────────────────────

/**
 * Typed representation of the `language.java` block in a Pulumi schema.
 *
 * Only the fields relevant to DSL code generation are modelled here.
 * Unknown fields in the JSON object are silently ignored.
 *
 * Reference: https://www.pulumi.com/docs/guides/pulumi-packages/schema/#language
 */
@Serializable
data class JavaLanguageConfig(
    /**
     * Root Maven package prefix for generated Java code.
     *
     * Example: `"io.muehlbachler.pulumi"` → full SDK package becomes
     * `io.muehlbachler.pulumi.{schemaName}`.
     *
     * When absent the Pulumi Java generator defaults to `com.pulumi`.
     */
    val basePackage: String? = null,

    /** Build system for generated files ("gradle", "maven", …). */
    val buildFiles: String? = null,

    /** Gradle Nexus publish plugin version (rarely needed in the generator). */
    val gradleNexusPublishPluginVersion: String? = null,

    /** Additional test configuration. */
    val gradleTest: String? = null,
)

// ─── Kotlin language config ───────────────────────────────────────────────────

/**
 * Typed representation of a hypothetical `language.kotlin` block.
 *
 * No Pulumi schema contains this section today (Kotlin is not an official
 * Pulumi language target), but the model is here so that the generator can
 * seamlessly absorb it the moment any schema starts shipping it, and so that
 * callers can supply it programmatically via [CodeGenerationConfig.kotlinConfig].
 */
@Serializable
data class KotlinLanguageConfig(
    /**
     * Explicit package name for the generated Kotlin DSL.
     *
     * When set, this takes priority over the Java-derived default.
     *
     * Example: `"com.example.mypackage.dsl"`.
     */
    val dslPackage: String? = null,

    /**
     * Suffix appended to the Java base package to form the DSL package.
     *
     * Defaults to `"dsl"` when absent.  Useful when you want `".kt"` instead
     * of `".dsl"`, for example.
     */
    val dslSuffix: String? = null,
)

// ─── Accessors on PulumiPackageSchema ────────────────────────────────────────

private val lenient = Json { ignoreUnknownKeys = true }

/**
 * Decode the `language.java` block into a [JavaLanguageConfig].
 * Returns `null` if the schema has no Java language section.
 */
fun PulumiPackageSchema.javaLanguageConfig(): JavaLanguageConfig? {
    val element = language["java"] ?: return null
    return try {
        lenient.decodeFromJsonElement<JavaLanguageConfig>(element)
    } catch (_: Exception) {
        null
    }
}

/**
 * Decode the `language.kotlin` block into a [KotlinLanguageConfig].
 * Returns `null` if the schema has no Kotlin language section (the common case today).
 */
fun PulumiPackageSchema.kotlinLanguageConfig(): KotlinLanguageConfig? {
    val element = language["kotlin"] ?: return null
    return try {
        lenient.decodeFromJsonElement<KotlinLanguageConfig>(element)
    } catch (_: Exception) {
        null
    }
}

// ─── Package name derivation ──────────────────────────────────────────────────

/**
 * Derive the canonical Java SDK package for this schema.
 *
 * Logic mirrors the Pulumi Java generator:
 *
 * | `language.java.basePackage` | Result |
 * |---|---|
 * | Present (`"io.muehlbachler.pulumi"`) | `"{basePackage}.{schemaName}"` |
 * | Absent | `"com.pulumi.{schemaName}"` |
 */
fun PulumiPackageSchema.javaPackageName(): String {
    val base = javaLanguageConfig()?.basePackage ?: "com.pulumi"
    return "$base.$name"
}

/**
 * Derive the Kotlin DSL package for this schema.
 *
 * Priority order:
 * 1. `language.kotlin.dslPackage` if present (explicit override in schema)
 * 2. `language.kotlin.dslSuffix` appended to the Java package
 * 3. `{javaPackageName()}.dsl` (default)
 */
fun PulumiPackageSchema.kotlinDslPackageName(): String {
    val kotlinCfg = kotlinLanguageConfig()
    if (kotlinCfg?.dslPackage != null) return kotlinCfg.dslPackage
    val suffix = kotlinCfg?.dslSuffix ?: "dsl"
    return "${javaPackageName()}.$suffix"
}

