package com.nirima.pulumi.codegen.schema

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Root model for a Pulumi package schema.
 *
 * Represents the complete schema definition of a Pulumi resource provider package,
 * including metadata, type definitions, resources, functions, and language-specific configuration.
 */
@Serializable
data class PulumiPackageSchema(
    /** Package name (e.g., "aws", "kubernetes", "command") */
    val name: String,
    /** Display name for the package */
    val displayName: String? = null,
    /** Semantic version of the provider/package */
    val version: String? = null,
    /** Human-readable description of the package */
    val description: String? = null,
    /** Keywords for discovery and indexing */
    val keywords: List<String> = emptyList(),
    /** URL to the package homepage */
    val homepage: String? = null,
    /** License identifier (e.g., "Apache-2.0") */
    val license: String? = null,
    /** URL to the source repository */
    val repository: String? = null,
    /** URL to the package logo */
    val logoUrl: String? = null,
    /** Publisher/maintainer of the package */
    val publisher: String? = null,
    /** Configuration schema for the provider */
    val config: TypeDefinition? = null,
    /** Provider configuration (e.g., for credential setup) */
    val provider: ResourceDefinition? = null,
    /** Type definitions keyed by their fully-qualified names */
    val types: Map<String, TypeDefinition> = emptyMap(),
    /** Resource definitions keyed by their fully-qualified names */
    val resources: Map<String, ResourceDefinition> = emptyMap(),
    /** Function definitions keyed by their fully-qualified names */
    val functions: Map<String, FunctionDefinition> = emptyMap(),
    /** Language-specific metadata and code generation instructions */
    val language: Map<String, JsonElement> = emptyMap(),
    /** External package dependencies */
    val parameterization: ParameterizationDefinition? = null,
    /** Additional metadata preserved for extensibility */
    @SerialName("x-metadata")
    val metadata: Map<String, JsonElement> = emptyMap(),
)

/**
 * Represents a type definition within a Pulumi schema.
 *
 * Types can be:
 * - Primitive: string, number, integer, boolean
 * - Objects: with properties
 * - Arrays: with items
 * - Maps: with value type
 * - Enums: with allowed values
 * - Unions: multiple possible types
 * - References: $ref to other types
 */
@Serializable
data class TypeDefinition(
    /** Description of the type */
    val description: String? = null,
    /** The type classification (string, object, array, etc.) */
    val type: String? = null,
    /** Reference to another type (#/types/..., #/resources/..., or external) */
    @SerialName("\$ref")
    val ref: String? = null,
    /** Object properties (for object types) */
    val properties: Map<String, TypeDefinition> = emptyMap(),
    /** Required property names (for object types) */
    val required: List<String> = emptyList(),
    /** Allowed enum values */
    val enum: List<EnumValue> = emptyList(),
    /** Default value */
    val default: JsonElement? = null,
    /** Array item type */
    val items: TypeDefinition? = null,
    /** Map additional properties type (value type in key-value pairs) */
    val additionalProperties: TypeDefinition? = null,
    /** Union of possible types */
    val oneOf: List<TypeDefinition> = emptyList(),
    /** Combination of types */
    val allOf: List<TypeDefinition> = emptyList(),
    /** Alternative types */
    val anyOf: List<TypeDefinition> = emptyList(),
    /** Mark property as secret/sensitive */
    val secret: Boolean = false,
    /** Mark property as deprecated */
    val deprecated: Boolean = false,
    /** Language-specific type definitions and overrides */
    val language: Map<String, JsonElement> = emptyMap(),
    /** Additional metadata preserved for extensibility */
    @SerialName("x-metadata")
    val metadata: Map<String, JsonElement> = emptyMap(),
)

/**
 * Represents an enumeration value within an enum type.
 */
@Serializable
data class EnumValue(
    /** The actual enum value */
    val value: String? = null,
    val name: String? = null,
    /** Human-readable description of this enum value */
    val description: String? = null,
    /** Language-specific enum value mappings */
    val language: Map<String, JsonElement> = emptyMap(),
)

/**
 * Represents a Pulumi resource definition.
 *
 * Resources are stateful components that can be created, updated, and destroyed.
 */
@Serializable
data class ResourceDefinition(
    /** Description of the resource */
    val description: String? = null,
    /** Input properties (configuration provided at creation/update) */
    val inputProperties: Map<String, TypeDefinition> = emptyMap(),
    /** Output properties (values returned after resource creation) */
    val properties: Map<String, TypeDefinition> = emptyMap(),
    /**
     * Names of output properties that are **guaranteed to have values** after the resource
     * is created.  This is the Pulumi schema `required` field — it describes *outputs*, not
     * inputs.  Do **not** use this to determine which input properties the user must supply;
     * use [requiredInputs] for that.
     */
    val required: List<String> = emptyList(),
    /**
     * Names of **input properties** that the user must supply when creating the resource.
     * Corresponds to the Pulumi schema `requiredInputs` field.
     *
     * These are the fields that should be validated in the DSL `buildArgs()` function.
     */
    val requiredInputs: List<String> = emptyList(),
    /** Method to create/update this resource */
    val createOnUpdate: Boolean = false,
    /** HTTP method for updates */
    val method: String? = null,
    /** Language-specific resource configuration */
    val language: Map<String, JsonElement> = emptyMap(),
    /** Additional metadata preserved for extensibility */
    @SerialName("x-metadata")
    val metadata: Map<String, JsonElement> = emptyMap(),
)

/**
 * Represents a Pulumi function definition.
 *
 * Functions are stateless operations that can be invoked during resource management.
 */
@Serializable
data class FunctionDefinition(
    /** Description of the function */
    val description: String? = null,
    /** Input parameters schema */
    val inputs: TypeDefinition? = null,
    /** Return value schema */
    val outputs: TypeDefinition? = null,
    /** Deprecated flag */
    val deprecated: Boolean = false,
    /** Language-specific function configuration */
    val language: Map<String, JsonElement> = emptyMap(),
    /** Additional metadata preserved for extensibility */
    @SerialName("x-metadata")
    val metadata: Map<String, JsonElement> = emptyMap(),
)

/**
 * Represents parameterization configuration for a package.
 *
 * Used for dynamically parameterized schema generation.
 */
@Serializable
data class ParameterizationDefinition(
    /** Variables that can be parameterized */
    val variables: Map<String, TypeDefinition> = emptyMap(),
    /** Function to expand parameterized schemas */
    val expansionFunction: String? = null,
)

/**
 * Represents a reference within a schema (either resolved or unresolved).
 *
 * Preserves the original reference string and provides access to resolved type information.
 */
data class TypeReference(
    /** The raw reference string (e.g., "#/types/foo", "other-package#/types/bar") */
    val referenceString: String,
    /** The resolved type, if available */
    val resolvedType: TypeDefinition? = null,
) {
    /** Whether this is a local reference (starts with #) */
    val isLocalReference: Boolean get() = referenceString.startsWith("#")

    /** Whether this is a cross-package reference */
    val isCrossPackageReference: Boolean get() = referenceString.contains("#")

    /** Extract the package name from a cross-package reference */
    fun getPackageName(): String? {
        if (!isCrossPackageReference) return null
        val parts = referenceString.split("#", limit = 2)
        return if (parts.isNotEmpty() && parts[0].isNotEmpty()) parts[0] else null
    }

    /** Extract the path part from a reference */
    fun getPath(): String? {
        val parts = referenceString.split("#", limit = 2)
        return if (parts.size > 1) parts[1] else if (parts.isNotEmpty() && isLocalReference) parts[0] else null
    }
}

/**
 * Exception thrown when schema parsing or validation fails.
 */
open class PulumiSchemaException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Exception thrown when a reference cannot be resolved.
 */
class UnresolvedReferenceException(
    val referenceString: String,
    packageName: String?,
    message: String,
) : PulumiSchemaException("Cannot resolve reference '$referenceString' in package '$packageName': $message")


