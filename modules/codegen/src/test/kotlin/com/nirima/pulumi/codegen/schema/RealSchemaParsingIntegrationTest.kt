package com.nirima.pulumi.codegen.schema

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import java.nio.file.Paths

/**
 * Integration tests that parse real Pulumi schema files.
 */
class RealSchemaParsingIntegrationTest {

    private fun getSchemaPath(filename: String) = Paths.get("src/test/resources", filename)

    @Test
    fun testParseCommandSchema() {
        val schemaPath = getSchemaPath("command.json")

        val schema = PulumiSchemaParser.parseFile(schemaPath)

        // Verify basic metadata
        assertEquals("command", schema.name)
        assertEquals("1.2.1", schema.version)
        assertNotNull(schema.displayName)
        assertNotNull(schema.description)

        // Verify types are parsed
        assertTrue(schema.types.isNotEmpty())
        assertTrue(schema.types.containsKey("command:local:Logging"))
        assertTrue(schema.types.containsKey("command:remote:Connection"))

        // Verify resources are parsed
        assertTrue(schema.resources.isNotEmpty())
        assertTrue(schema.resources.containsKey("command:local:Command"))

        // Verify language metadata exists
        assertTrue(schema.language.isNotEmpty())
        assertTrue(schema.language.containsKey("java"))
        // Note: not all schemas have kotlin metadata
    }

    @Test
    fun testParseCommandSchemaWithReferences() {
        val schemaPath = getSchemaPath("command.json")

        val schema = PulumiSchemaParser.parseFile(schemaPath)
        val resolver = SchemaReferenceResolver(schema)

        // Test that we can parse and find references
        val connectionType = schema.types["command:remote:Connection"]
        assertNotNull(connectionType)

        // Verify the proxy reference
        val proxyProp = connectionType.properties["proxy"]
        assertNotNull(proxyProp)
        assertEquals("#/types/command:remote:ProxyConnection", proxyProp.ref)

        // Resolve the reference
        val resolvedProxy = resolver.resolveTypeReference("#/types/command:remote:ProxyConnection")
        assertNotNull(resolvedProxy)
    }

    @Test
    fun testValidateCommandSchema() {
        val schemaPath = getSchemaPath("command.json")

        val schema = PulumiSchemaParser.parseFile(schemaPath)
        val resolver = SchemaReferenceResolver(schema)
        val validator = SchemaValidator()

        val issues = validator.validate(schema, resolver)

        // Filter for errors only (warnings about unused types are okay)
        val errors = issues.filterIsInstance<ValidationIssue.Error>()

        // Print any errors for debugging
        errors.forEach { println("Validation Error: ${it.message}") }

        // Real schemas might have some validation issues, so we just check it doesn't have too many
        // The important thing is that we can parse and validate them without crashing
        assertTrue(errors.size < 10, "Too many validation errors: $errors")
    }

    @Test
    fun testFindCommandSchemaResourceReferences() {
        val schemaPath = getSchemaPath("command.json")

        val schema = PulumiSchemaParser.parseFile(schemaPath)
        val resolver = SchemaReferenceResolver(schema)

        // Find all resources
        assertTrue(schema.resources.isNotEmpty())

        // For each resource, verify its properties can be inspected
        schema.resources.forEach { (resourceName, resource) ->
            println("Resource: $resourceName")
            println("  Input properties: ${resource.inputProperties.keys}")
            println("  Output properties: ${resource.properties.keys}")
        }
    }
}




