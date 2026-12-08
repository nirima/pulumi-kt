package com.nirima.pulumi.codegen.schema

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tests for Pulumi schema parsing and reference resolution.
 */
class PulumiSchemaParserTest {

    @Test
    fun testParseBasicSchema() {
        val json = """
            {
                "name": "test-package",
                "displayName": "Test Package",
                "version": "1.0.0",
                "description": "A test package",
                "types": {},
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)

        assertEquals("test-package", schema.name)
        assertEquals("Test Package", schema.displayName)
        assertEquals("1.0.0", schema.version)
        assertEquals("A test package", schema.description)
    }

    @Test
    fun testParsePrimitiveTypes() {
        val json = """
            {
                "name": "test",
                "types": {
                    "string:type": {
                        "type": "string",
                        "description": "A string type"
                    },
                    "number:type": {
                        "type": "number",
                        "description": "A number type"
                    },
                    "boolean:type": {
                        "type": "boolean",
                        "description": "A boolean type"
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)

        assertEquals(3, schema.types.size)
        assertEquals("string", schema.types["string:type"]?.type)
        assertEquals("number", schema.types["number:type"]?.type)
        assertEquals("boolean", schema.types["boolean:type"]?.type)
    }

    @Test
    fun testParseObjectType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:Config": {
                        "type": "object",
                        "description": "Configuration object",
                        "properties": {
                            "host": {
                                "type": "string",
                                "description": "The host"
                            },
                            "port": {
                                "type": "integer",
                                "description": "The port",
                                "default": 8080
                            }
                        },
                        "required": ["host"]
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val configType = schema.types["test:Config"]

        assertNotNull(configType)
        assertEquals("object", configType.type)
        assertEquals(2, configType.properties.size)
        assertEquals(1, configType.required.size)
        assertEquals("host", configType.required[0])
    }

    @Test
    fun testParseEnumType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:Status": {
                        "type": "string",
                        "enum": [
                            {
                                "value": "pending",
                                "description": "Pending state"
                            },
                            {
                                "value": "active",
                                "description": "Active state"
                            },
                            {
                                "value": "deleted",
                                "description": "Deleted state"
                            }
                        ]
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val statusType = schema.types["test:Status"]

        assertNotNull(statusType)
        assertEquals(3, statusType.enum.size)
        assertEquals("pending", statusType.enum[0].value)
        assertEquals("Deleted state", statusType.enum[2].description)
    }

    @Test
    fun testParseArrayType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:StringArray": {
                        "type": "array",
                        "description": "Array of strings",
                        "items": {
                            "type": "string"
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val arrayType = schema.types["test:StringArray"]

        assertNotNull(arrayType)
        assertEquals("array", arrayType.type)
        assertNotNull(arrayType.items)
        assertEquals("string", arrayType.items?.type)
    }

    @Test
    fun testParseMapType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:StringMap": {
                        "type": "object",
                        "additionalProperties": {
                            "type": "string"
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val mapType = schema.types["test:StringMap"]

        assertNotNull(mapType)
        assertEquals("object", mapType.type)
        assertNotNull(mapType.additionalProperties)
        assertEquals("string", mapType.additionalProperties?.type)
    }

    @Test
    fun testParseUnionType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:StringOrNumber": {
                        "oneOf": [
                            {"type": "string"},
                            {"type": "number"}
                        ]
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val unionType = schema.types["test:StringOrNumber"]

        assertNotNull(unionType)
        assertEquals(2, unionType.oneOf.size)
        assertEquals("string", unionType.oneOf[0].type)
        assertEquals("number", unionType.oneOf[1].type)
    }

    @Test
    fun testParseLocalReference() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:Base": {
                        "type": "object",
                        "properties": {
                            "id": {"type": "string"}
                        }
                    },
                    "test:Derived": {
                        "${'$'}ref": "#/types/test:Base"
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val derivedType = schema.types["test:Derived"]

        assertNotNull(derivedType)
        assertEquals("#/types/test:Base", derivedType.ref)
    }

    @Test
    fun testParseResource() {
        val json = """
            {
                "name": "test",
                "types": {},
                "resources": {
                    "test:instance": {
                        "description": "A test resource",
                        "inputProperties": {
                            "name": {
                                "type": "string",
                                "description": "The instance name"
                            }
                        },
                        "properties": {
                            "id": {
                                "type": "string",
                                "description": "The instance ID"
                            },
                            "status": {
                                "type": "string",
                                "description": "Current status"
                            }
                        },
                        "required": ["name"],
                        "requiredInputs": ["name"]
                    }
                },
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val resource = schema.resources["test:instance"]

        assertNotNull(resource)
        assertEquals("A test resource", resource.description)
        assertEquals(1, resource.inputProperties.size)
        assertEquals(2, resource.properties.size)
        // `required` = output-required properties (guaranteed after create)
        assertEquals(1, resource.required.size)
        assertEquals("name", resource.required[0])
        // `requiredInputs` = input-required properties (user must supply)
        assertEquals(1, resource.requiredInputs.size)
        assertEquals("name", resource.requiredInputs[0])
    }

    @Test
    fun testParseFunction() {
        val json = """
            {
                "name": "test",
                "types": {},
                "resources": {},
                "functions": {
                    "test:readData": {
                        "description": "Read data",
                        "inputs": {
                            "type": "object",
                            "properties": {
                                "id": {"type": "string"}
                            }
                        },
                        "outputs": {
                            "type": "object",
                            "properties": {
                                "data": {"type": "string"}
                            }
                        }
                    }
                }
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val function = schema.functions["test:readData"]

        assertNotNull(function)
        assertEquals("Read data", function.description)
        assertNotNull(function.inputs)
        assertNotNull(function.outputs)
    }

    @Test
    fun testParseNestedObject() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:Outer": {
                        "type": "object",
                        "properties": {
                            "inner": {
                                "type": "object",
                                "properties": {
                                    "value": {"type": "string"}
                                }
                            }
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val outerType = schema.types["test:Outer"]

        assertNotNull(outerType)
        assertNotNull(outerType.properties["inner"])
        assertEquals("object", outerType.properties["inner"]?.type)
    }

    @Test
    fun testParseLanguageSpecificMetadata() {
        val json = """
            {
                "name": "test",
                "types": {},
                "resources": {},
                "functions": {},
                "language": {
                    "java": {
                        "packageName": "com.example.test"
                    },
                    "kotlin": {
                        "packageName": "com.example.test"
                    }
                }
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)

        assertTrue(schema.language.containsKey("java"))
        assertTrue(schema.language.containsKey("kotlin"))
    }
}

/**
 * Tests for reference resolution.
 */
class SchemaReferenceResolverTest {

    @Test
    fun testResolveLocalTypeReference() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {
                    "test:Base": {
                        "type": "string",
                        "description": "Base type"
                    },
                    "test:Derived": {
                        "${'$'}ref": "#/types/test:Base"
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val resolved = resolver.resolveTypeReference("#/types/test:Base")

        assertEquals("string", resolved.type)
        assertEquals("Base type", resolved.description)
    }

    @Test
    fun testResolveCrossPackageReference() {
        val mainSchema = PulumiSchemaParser.parse(
            """
            {
                "name": "main",
                "types": {
                    "main:Config": {
                        "${'$'}ref": "external#/types/external:Base"
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val externalSchema = PulumiSchemaParser.parse(
            """
            {
                "name": "external",
                "types": {
                    "external:Base": {
                        "type": "object",
                        "properties": {
                            "value": {"type": "string"}
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(mainSchema, mapOf("external" to externalSchema))
        val resolved = resolver.resolveTypeReference("external#/types/external:Base")

        assertEquals("object", resolved.type)
        assertTrue(resolved.properties.containsKey("value"))
    }

    @Test
    fun testUnresolvedLocalReference() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {},
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)

        assertFails {
            resolver.resolveTypeReference("#/types/nonexistent:Type")
        }
    }

    @Test
    fun testUnresolvedCrossPackageReference() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {},
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)

        assertFails {
            resolver.resolveTypeReference("nonexistent#/types/Type")
        }
    }

    @Test
    fun testResolveResourceReference() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {},
                "resources": {
                    "test:instance": {
                        "description": "Test resource",
                        "inputProperties": {},
                        "properties": {}
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val resolved = resolver.resolveResourceReference("#/resources/test:instance")

        assertEquals("Test resource", resolved.description)
    }

    @Test
    fun testFindUnresolvedReferences() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {
                    "test:Valid": {
                        "${'$'}ref": "#/types/test:Base"
                    },
                    "test:Invalid": {
                        "${'$'}ref": "#/types/nonexistent:Type"
                    },
                    "test:Base": {
                        "type": "string"
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val unresolved = resolver.findUnresolvedReferences()

        assertTrue(unresolved.contains("#/types/nonexistent:Type"))
    }

    @Test
    fun testFindUnusedTypes() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {
                    "test:Used": {
                        "type": "string"
                    },
                    "test:Unused": {
                        "type": "string"
                    }
                },
                "resources": {
                    "test:instance": {
                        "inputProperties": {
                            "type": {
                                "${'$'}ref": "#/types/test:Used"
                            }
                        },
                        "properties": {}
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val unused = resolver.findUnusedTypes()

        assertTrue(unused.contains("test:Unused"))
        assertTrue(!unused.contains("test:Used"))
    }
}

/**
 * Tests for schema validation.
 */
class SchemaValidatorTest {

    @Test
    fun testValidateValidSchema() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {
                    "test:Base": {
                        "type": "string"
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val validator = SchemaValidator()
        val issues = validator.validate(schema, resolver)

        // Should not have any errors, only warnings for unused types maybe
        val errors = issues.filterIsInstance<ValidationIssue.Error>()
        assertEquals(0, errors.size)
    }

    @Test
    fun testValidateUnresolvedReferences() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {
                    "test:Invalid": {
                        "${'$'}ref": "#/types/nonexistent:Type"
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val validator = SchemaValidator()
        val issues = validator.validate(schema, resolver)

        val errors = issues.filterIsInstance<ValidationIssue.Error>()
        assertTrue(errors.isNotEmpty())
        assertTrue(errors.any { "Unresolved reference" in it.message })
    }

    @Test
    fun testValidateMissingRequiredProperty() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {
                    "test:Config": {
                        "type": "object",
                        "properties": {
                            "name": {"type": "string"}
                        },
                        "required": ["name", "missing"]
                    }
                },
                "resources": {},
                "functions": {}
            }
            """.trimIndent()
        )

        val resolver = SchemaReferenceResolver(schema)
        val validator = SchemaValidator()
        val issues = validator.validate(schema, resolver)

        val errors = issues.filterIsInstance<ValidationIssue.Error>()
        assertTrue(errors.any { "missing" in it.message })
    }
}

/**
 * Tests for recursive and complex types.
 */
class ComplexTypeParsingTest {

    @Test
    fun testRecursiveType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:Node": {
                        "type": "object",
                        "properties": {
                            "value": {"type": "string"},
                            "children": {
                                "type": "array",
                                "items": {
                                    "${'$'}ref": "#/types/test:Node"
                                }
                            }
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val nodeType = schema.types["test:Node"]

        assertNotNull(nodeType)
        assertNotNull(nodeType.properties["children"]?.items?.ref)
        assertEquals("#/types/test:Node", nodeType.properties["children"]?.items?.ref)
    }

    @Test
    fun testNestedArrayOfObjects() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:NestedArray": {
                        "type": "array",
                        "items": {
                            "type": "array",
                            "items": {
                                "type": "object",
                                "properties": {
                                    "value": {"type": "string"}
                                }
                            }
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val arrayType = schema.types["test:NestedArray"]

        assertNotNull(arrayType)
        assertNotNull(arrayType.items?.items)
        assertEquals("object", arrayType.items?.items?.type)
    }

    @Test
    fun testComplexUnionType() {
        val json = """
            {
                "name": "test",
                "types": {
                    "test:Complex": {
                        "oneOf": [
                            {
                                "type": "object",
                                "properties": {
                                    "type": {"type": "string"},
                                    "value": {"type": "string"}
                                }
                            },
                            {"type": "string"},
                            {"type": "number"}
                        ]
                    }
                },
                "resources": {},
                "functions": {}
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)
        val complexType = schema.types["test:Complex"]

        assertNotNull(complexType)
        assertEquals(3, complexType.oneOf.size)
    }

    @Test
    fun testParameterizedPackage() {
        val json = """
            {
                "name": "test",
                "types": {},
                "resources": {},
                "functions": {},
                "parameterization": {
                    "variables": {
                        "version": {
                            "type": "string",
                            "description": "API version"
                        }
                    }
                }
            }
        """.trimIndent()

        val schema = PulumiSchemaParser.parse(json)

        assertNotNull(schema.parameterization)
        assertTrue(schema.parameterization?.variables?.containsKey("version") ?: false)
    }
}


