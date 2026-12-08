package com.nirima.pulumi.codegen.schema

import kotlinx.serialization.json.Json
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * Parser for Pulumi package schema JSON files.
 *
 * Deserializes Pulumi schema.json files into strongly-typed Kotlin models,
 * with support for reference resolution and validation.
 */
class PulumiSchemaParser {
    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * Parse a Pulumi schema from JSON string.
         *
         * @param jsonString The JSON schema content
         * @return Parsed PulumiPackageSchema
         * @throws PulumiSchemaException if parsing fails
         */
        fun parse(jsonString: String): PulumiPackageSchema {
            return try {
                json.decodeFromString<PulumiPackageSchema>(jsonString)
            } catch (e: Exception) {
                throw PulumiSchemaException("Failed to parse schema JSON: ${e.message}", e)
            }
        }

        /**
         * Parse a Pulumi schema from a JSON file.
         *
         * @param path Path to the schema file
         * @return Parsed PulumiPackageSchema
         * @throws PulumiSchemaException if parsing fails
         */
        fun parseFile(path: Path): PulumiPackageSchema {
            return try {
                val content = path.readText()
                parse(content)
            } catch (e: PulumiSchemaException) {
                throw e
            } catch (e: Exception) {
                throw PulumiSchemaException("Failed to read or parse schema file '$path': ${e.message}", e)
            }
        }
    }
}

/**
 * Reference resolver for Pulumi schemas.
 *
 * Resolves $ref references to their actual type definitions,
 * supporting both local and cross-package references.
 */
class SchemaReferenceResolver(
    private val schema: PulumiPackageSchema,
    private val externalSchemas: Map<String, PulumiPackageSchema> = emptyMap(),
) {
    /**
     * Resolve a $ref reference string to the actual type definition.
     *
     * @param referenceString The reference string (e.g., "#/types/Foo" or "aws#/types/ec2/SecurityGroup")
     * @return The resolved type definition
     * @throws UnresolvedReferenceException if the reference cannot be resolved
     */
    fun resolveTypeReference(referenceString: String): TypeDefinition {
        if (referenceString.isBlank()) {
            throw UnresolvedReferenceException(referenceString, schema.name, "Empty reference string")
        }

        val (packageName, path) = parseReference(referenceString)

        if (path.isBlank()) {
            throw UnresolvedReferenceException(
                referenceString,
                packageName,
                "Reference has no path component"
            )
        }

        val targetSchema = if (packageName == null) {
            schema
        } else {
            externalSchemas[packageName] ?: throw UnresolvedReferenceException(
                referenceString,
                packageName,
                "External package '$packageName' not loaded"
            )
        }

        return resolvePathInSchema(referenceString, path, targetSchema)
    }

    /**
     * Resolve a type reference to a resource definition.
     *
     * @param referenceString The reference string
     * @return The resolved resource definition
     * @throws UnresolvedReferenceException if the reference cannot be resolved
     */
    fun resolveResourceReference(referenceString: String): ResourceDefinition {
        val (packageName, path) = parseReference(referenceString)
        val targetSchema = if (packageName == null) schema else externalSchemas[packageName]
            ?: throw UnresolvedReferenceException(referenceString, packageName, "External package '$packageName' not loaded")

        return resolveResourcePathInSchema(referenceString, path, targetSchema)
    }

    /**
     * Validate that all references in a type definition can be resolved.
     *
     * @param type The type to validate
     * @param visited Track visited types to detect cycles
     * @throws UnresolvedReferenceException if any reference cannot be resolved
     */
    fun validateTypeReferences(type: TypeDefinition, visited: MutableSet<String> = mutableSetOf()) {
        if (type.ref != null) {
            try {
                resolveTypeReference(type.ref)
            } catch (e: UnresolvedReferenceException) {
                throw e
            }
        }

        // Validate nested type references
        type.properties.values.forEach { validateTypeReferences(it, visited) }
        type.items?.let { validateTypeReferences(it, visited) }
        type.additionalProperties?.let { validateTypeReferences(it, visited) }
        type.oneOf.forEach { validateTypeReferences(it, visited) }
        type.allOf.forEach { validateTypeReferences(it, visited) }
        type.anyOf.forEach { validateTypeReferences(it, visited) }
    }

    /**
     * Check for duplicate type definitions across the schema.
     *
     * @return Map of duplicate type names to their definitions
     */
    fun findDuplicateTypes(): Map<String, List<TypeDefinition>> {
        val duplicates = mutableMapOf<String, MutableList<TypeDefinition>>()

        schema.types.forEach { (name, type) ->
            duplicates.computeIfAbsent(name) { mutableListOf() }.add(type)
        }

        return duplicates.filterValues { it.size > 1 }
    }

    /**
     * List all unresolved references in a schema.
     *
     * @return List of unresolved reference strings
     */
    fun findUnresolvedReferences(): List<String> {
        val unresolved = mutableListOf<String>()

        fun checkType(type: TypeDefinition) {
            if (type.ref != null) {
                try {
                    resolveTypeReference(type.ref)
                } catch (e: UnresolvedReferenceException) {
                    unresolved.add(type.ref)
                }
            }
            type.properties.values.forEach { checkType(it) }
            type.items?.let { checkType(it) }
            type.additionalProperties?.let { checkType(it) }
            type.oneOf.forEach { checkType(it) }
            type.allOf.forEach { checkType(it) }
            type.anyOf.forEach { checkType(it) }
        }

        schema.types.values.forEach { checkType(it) }
        schema.resources.values.forEach { resource ->
            resource.inputProperties.values.forEach { checkType(it) }
            resource.properties.values.forEach { checkType(it) }
        }
        schema.functions.values.forEach { func ->
            func.inputs?.let { checkType(it) }
            func.outputs?.let { checkType(it) }
        }

        return unresolved.distinct()
    }

    /**
     * Find all types that are referenced by other definitions.
     *
     * @return Set of referenced type names
     */
    fun findReferencedTypes(): Set<String> {
        val referenced = mutableSetOf<String>()

        fun checkType(type: TypeDefinition) {
            if (type.ref != null) {
                val (packageName, path) = parseReference(type.ref)
                if (packageName == null && path.startsWith("/types/")) {
                    val typeName = path.removePrefix("/types/")
                    referenced.add(typeName)
                }
            }
            type.properties.values.forEach { checkType(it) }
            type.items?.let { checkType(it) }
            type.additionalProperties?.let { checkType(it) }
            type.oneOf.forEach { checkType(it) }
            type.allOf.forEach { checkType(it) }
            type.anyOf.forEach { checkType(it) }
        }

        schema.types.values.forEach { checkType(it) }
        schema.resources.values.forEach { resource ->
            resource.inputProperties.values.forEach { checkType(it) }
            resource.properties.values.forEach { checkType(it) }
        }

        return referenced
    }

    /**
     * Find types that are defined but never referenced.
     *
     * @return Set of unreferenced type names
     */
    fun findUnusedTypes(): Set<String> {
        val referenced = findReferencedTypes()
        return schema.types.keys.filterNot { it in referenced }.toSet()
    }

    private fun parseReference(referenceString: String): Pair<String?, String> {
        if (referenceString.isBlank()) {
            return null to ""
        }

        val hashIndex = referenceString.indexOf('#')
        return if (hashIndex == 0) {
            // Local reference: "#/types/foo"
            null to referenceString.substring(1)
        } else if (hashIndex > 0) {
            // Cross-package reference: "aws#/types/foo"
            val packageName = referenceString.substring(0, hashIndex)
            val path = referenceString.substring(hashIndex + 1)
            packageName to path
        } else {
            // No hash, treat as full package reference
            referenceString to ""
        }
    }

    private fun resolvePathInSchema(
        referenceString: String,
        path: String,
        targetSchema: PulumiPackageSchema
    ): TypeDefinition {
        val segments = path.split("/").filter { it.isNotEmpty() }

        if (segments.isEmpty() || segments[0] != "types") {
            throw UnresolvedReferenceException(
                referenceString,
                targetSchema.name,
                "Reference path must start with /types"
            )
        }

        if (segments.size < 2) {
            throw UnresolvedReferenceException(
                referenceString,
                targetSchema.name,
                "Reference path must specify a type name"
            )
        }

        val typeName = segments.drop(1).joinToString(":")
        return targetSchema.types[typeName] ?: throw UnresolvedReferenceException(
            referenceString,
            targetSchema.name,
            "Type '$typeName' not found in schema"
        )
    }

    private fun resolveResourcePathInSchema(
        referenceString: String,
        path: String,
        targetSchema: PulumiPackageSchema
    ): ResourceDefinition {
        val segments = path.split("/").filter { it.isNotEmpty() }

        if (segments.isEmpty() || segments[0] != "resources") {
            throw UnresolvedReferenceException(
                referenceString,
                targetSchema.name,
                "Reference path must start with /resources"
            )
        }

        if (segments.size < 2) {
            throw UnresolvedReferenceException(
                referenceString,
                targetSchema.name,
                "Reference path must specify a resource name"
            )
        }

        val resourceName = segments.drop(1).joinToString(":")
        return targetSchema.resources[resourceName] ?: throw UnresolvedReferenceException(
            referenceString,
            targetSchema.name,
            "Resource '$resourceName' not found in schema"
        )
    }
}

/**
 * Schema validator for detecting common issues and inconsistencies.
 */
class SchemaValidator {
    /**
     * Validate a schema for common issues.
     *
     * @param schema The schema to validate
     * @param resolver The reference resolver
     * @return List of validation issues
     */
    fun validate(schema: PulumiPackageSchema, resolver: SchemaReferenceResolver): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()

        // Check for missing basic fields
        if (schema.name.isBlank()) {
            issues.add(ValidationIssue.Error("Package name is required and must not be empty"))
        }

        // Check for unresolved references
        resolver.findUnresolvedReferences().forEach { ref ->
            issues.add(ValidationIssue.Error("Unresolved reference: $ref"))
        }

        // Check for unused types
        resolver.findUnusedTypes().forEach { type ->
            issues.add(ValidationIssue.Warning("Type '$type' is defined but never used"))
        }

        // Check for missing type names
        schema.types.forEach { (name, type) ->
            if (type.type == "object" && type.properties.isNotEmpty() && type.required.isNotEmpty()) {
                type.required.forEach { requiredProp ->
                    if (requiredProp !in type.properties) {
                        issues.add(ValidationIssue.Error("Required property '$requiredProp' of type '$name' is not defined"))
                    }
                }
            }
        }

        // Validate resource definitions
        schema.resources.forEach { (name, resource) ->
            resource.required.forEach { requiredProp ->
                if (requiredProp !in resource.inputProperties) {
                    issues.add(ValidationIssue.Error("Required input property '$requiredProp' of resource '$name' is not defined"))
                }
            }
        }

        return issues
    }
}

/**
 * Represents a validation issue found during schema validation.
 */
sealed class ValidationIssue(open val message: String) {
    data class Error(override val message: String) : ValidationIssue(message)
    data class Warning(override val message: String) : ValidationIssue(message)

    override fun toString(): String = "${this::class.simpleName}: $message"
}


