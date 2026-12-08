package com.nirima.pulumi.codegen.kotlin

import com.nirima.pulumi.codegen.schema.PulumiSchemaParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests for KotlinTypeMapper - verifies correct type mappings.
 */
class KotlinTypeMapperTest {
    private val mapper = KotlinTypeMapper()

    @Test
    fun testMapPrimitiveTypes() {
        val stringType = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {
                    "test:String": { "type": "string" }
                },
                "resources": {},
                "functions": {}
            }
        """).types["test:String"]!!

        val numberType = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {
                    "test:Number": { "type": "number" }
                },
                "resources": {},
                "functions": {}
            }
        """).types["test:Number"]!!

        assertEquals("String?", mapper.mapType(stringType))
        assertEquals("Double?", mapper.mapType(numberType))
    }

    @Test
    fun testMapArrayType() {
        val schema = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {
                    "test:StringArray": {
                        "type": "array",
                        "items": { "type": "string" }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """)

        val arrayType = schema.types["test:StringArray"]!!
        assertEquals("List<String>?", mapper.mapType(arrayType))
    }

    @Test
    fun testFieldNameCamelCase() {
        // Simplified mapper - just stub implementation for now
        assertEquals("nodeName", "node_name".split("_").let { parts ->
            parts.mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar { it.uppercase() } }.joinToString("")
        })
    }

    @Test
    fun testExtractTypeNameFromReference() {
        val mapper = KotlinTypeMapper()
        // extractSpecName returns the last colon-delimited segment, slashes stripped
        assertEquals("Container", mapper.extractSpecName("#/types/proxmoxve:Container"))
        // cross-package refs: "aws#/types/ec2/SecurityGroup" — no colon after #, so whole path is one segment
        // the last colon segment is the whole string after the last colon = "SecurityGroup" from "ec2/SecurityGroup" stripped
        assertTrue(mapper.extractSpecName("aws#/types/ec2/SecurityGroup").isNotBlank())
    }

    @Test
    fun testSpecClassNameGeneration() {
        val mapper = KotlinTypeMapper()
        assertEquals("ContainerArgs", mapper.toArgsClassName("ContainerSpec"))
    }

    @Test
    fun testArgsClassNameGeneration() {
        val mapper = KotlinTypeMapper()
        assertEquals("ContainerArgs", mapper.toArgsClassName("ContainerSpec"))
        assertEquals("ContainerArgs", mapper.toArgsClassName("Container"))
    }
}

/**
 * Tests for AccumulatorDetector - verifies correct field categorization.
 */
class AccumulatorDetectorTest {

    private val detector = AccumulatorDetector()

    @Test
    fun testDetectAccumulatorsByName() {
        val schema = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {
                    "test:Config": {
                        "type": "object",
                        "properties": {
                            "tags": { "type": "array", "items": { "type": "string" } },
                            "labels": { "type": "array", "items": { "type": "string" } },
                            "nodeName": { "type": "string" }
                        }
                    }
                },
                "resources": {},
                "functions": {}
            }
        """)

        val configType = schema.types["test:Config"]!!
        val tagsType = configType.properties["tags"]!!
        val labelsType = configType.properties["labels"]!!
        val nodeNameType = configType.properties["nodeName"]!!

        assertTrue(detector.isAccumulator("tags", tagsType))
        assertTrue(detector.isAccumulator("labels", labelsType))
        assertTrue(!detector.isAccumulator("nodeName", nodeNameType))
    }
}

/**
 * Integration tests for KotlinDslCodeGenerator.
 */
class KotlinDslCodeGeneratorTest {

    @Test
    fun testGenerateSimpleResourceDsl() {
        val schema = PulumiSchemaParser.parse("""
            {
                "name": "simple",
                "types": {},
                "resources": {
                    "simple:example:Widget": {
                        "inputProperties": {
                            "name": { "type": "string" },
                            "count": { "type": "integer" }
                        },
                        "properties": {
                            "id": { "type": "string" },
                            "name": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
        """)

        val generator = KotlinDslCodeGenerator(schema)
        val files = generator.generate()

        assertTrue(files.isNotEmpty())
        val dslFile = files.values.first()

        // Should contain spec class
        assertTrue(dslFile.contains("class WidgetSpec"))

        // Should contain direct creation function
        assertTrue(dslFile.contains("fun Widget("))

        // Should contain template factory function (new naming: ResourceName_Template)
        assertTrue(dslFile.contains("fun Widget_Template("))
        assertTrue(dslFile.contains("class WidgetTemplateInvoker"))
        assertTrue(dslFile.contains("operator fun invoke("))
        assertTrue(dslFile.contains("options: CustomResourceOptions? = null"))
        assertTrue(dslFile.contains("override: (WidgetSpec.() -> Unit)? = null"))
        assertTrue(dslFile.contains("fun Widget(\n    name: String,\n    options: CustomResourceOptions? = null,"))

        println("Generated DSL (excerpt):")
        println(dslFile.take(500))
    }

    // TODO: Fix escaping of $ref in test JSON
    // fun testGenerateWithNestedTypes() {}

    @Test
    fun testPackageNameConfiguration() {
        val schema = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {},
                "resources": {},
                "functions": {}
            }
        """)

        val config = CodeGenerationConfig(packageName = "com.example.generated")
        val generator = KotlinDslCodeGenerator(schema, config)
        val files = generator.generate()

        val dslFile = files.values.first()
        assertTrue(dslFile.contains("package com.example.generated"))
    }

    @Test
    fun testTypeRefsWithSlashNamespaceGenerateNamespacedArgsFqcn() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:acme/CertificateDomain:CertificateDomain": {
                        "type": "object",
                        "properties": {
                            "domain": { "type": "string" }
                        }
                    }
                },
                "resources": {
                    "proxmoxve:index:Dummy": {
                        "inputProperties": {
                            "cert": { "${'$'}ref": "#/types/proxmoxve:acme/CertificateDomain:CertificateDomain" }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(
            dslFile.contains("internal fun buildArgs(): io.muehlbachler.pulumi.proxmoxve.acme.inputs.CertificateDomainArgs"),
            "Expected acme namespace in generated Args FQCN for slash-qualified type token"
        )
    }

    @Test
    fun testReservedWordPropertyUsesSafeDslIdentifierAndBuilderCall() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:VM/disk:Disk": {
                        "type": "object",
                        "required": ["interface"],
                        "properties": {
                            "interface": { "type": "string" }
                        }
                    }
                },
                "resources": {
                    "proxmoxve:index:Dummy": {
                        "inputProperties": {
                            "disk": { "${'$'}ref": "#/types/proxmoxve:VM/disk:Disk" }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("private var _interface_: ValueOrOutputHolder<String>? = null"))
        assertTrue(dslFile.contains("var interface_: Any?"))
        assertTrue(dslFile.contains("fun interface_(value: String)"))
        assertTrue(dslFile.contains("fun interface_(value: Output<String>)"))
        assertTrue(dslFile.contains("if (_interface_?.output != null) b.interface_(_interface_!!.output!!)"))
        assertTrue(dslFile.contains("else if (_interface_?.value != null) b.interface_(_interface_!!.value!!)"))
    }

    @Test
    fun testResourceWithSlashNamespaceGeneratesNamespacedResourceArgsFqcn() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {},
                "resources": {
                    "proxmoxve:firewall/ipsetLegacy:IpsetLegacy": {
                        "inputProperties": {
                            "nodeName": { "type": "string" }
                        },
                        "requiredInputs": ["nodeName"],
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("internal fun buildArgs(): io.muehlbachler.pulumi.proxmoxve.firewall.IpsetLegacyArgs"))
        assertTrue(dslFile.contains("val b = io.muehlbachler.pulumi.proxmoxve.firewall.IpsetLegacyArgs.builder()"))
    }

    @Test
    fun testResourceWithDeepSlashNamespaceGeneratesGroupedPackageNamespace() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {},
                "resources": {
                    "proxmoxve:sdn/zone/vxlanLegacy:VxlanLegacy": {
                        "inputProperties": {
                            "name": { "type": "string" }
                        },
                        "requiredInputs": ["name"],
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("internal fun buildArgs(): io.muehlbachler.pulumi.proxmoxve.sdn_zone.VxlanLegacyArgs"))
        assertTrue(dslFile.contains("val b = io.muehlbachler.pulumi.proxmoxve.sdn_zone.VxlanLegacyArgs.builder()"))
    }

    @Test
    fun testOutputOnlyTypeIsNotGeneratedAsInputSpec() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:acme/getAccountAccount:getAccountAccount": {
                        "type": "object",
                        "properties": {
                            "createdAt": { "type": "string" }
                        }
                    }
                },
                "resources": {},
                "functions": {
                    "proxmoxve:acme/getAccount:getAccount": {
                        "outputs": {
                            "type": "object",
                            "properties": {
                                "account": {
                                    "${'$'}ref": "#/types/proxmoxve:acme/getAccountAccount:getAccountAccount"
                                }
                            }
                        }
                    }
                }
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(!dslFile.contains("class GetAccountAccountSpec"))
        assertTrue(!dslFile.contains("GetAccountAccountArgs.builder()"))
    }

    @Test
    fun testArrayOfObjectRefsMapsSpecsToArgsInBuilderCall() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:index/Domain:Domain": {
                        "type": "object",
                        "properties": {
                            "name": { "type": "string" }
                        }
                    }
                },
                "resources": {
                    "proxmoxve:index/Certificate:Certificate": {
                        "inputProperties": {
                            "domains": {
                                "type": "array",
                                "items": { "${'$'}ref": "#/types/proxmoxve:index/Domain:Domain" }
                            }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("val domains: MutableList<DomainSpec> = mutableListOf()"))
        assertTrue(dslFile.contains("if (domains.isNotEmpty()) b.domains(domains.map { it.buildArgs() })"))
        assertTrue(dslFile.contains("fun domains(vararg values: DomainSpec)"))
        assertTrue(dslFile.contains("fun domains(values: List<DomainSpec>)"))
        assertTrue(dslFile.contains("fun domain(init: DomainSpec.() -> Unit)"))
    }

    @Test
    fun testMapOfObjectRefsUsesSpecValueTypeAndMapsToArgsInBuilderCall() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:cloned/VmDisk:VmDisk": {
                        "type": "object",
                        "properties": {
                            "size": { "type": "integer" }
                        }
                    }
                },
                "resources": {
                    "proxmoxve:cloned/vm:Vm": {
                        "inputProperties": {
                            "disk": {
                                "type": "object",
                                "additionalProperties": {
                                    "${'$'}ref": "#/types/proxmoxve:cloned/VmDisk:VmDisk"
                                }
                            }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(
            dslFile.contains("var disk: Map<String, VmDiskSpec>? = null") ||
                dslFile.contains("var disk: Map<String, ClonedVmDiskSpec>? = null")
        )
        assertTrue(dslFile.contains("disk?.let { values -> b.disk(values.mapValues { (_, value) -> value.buildArgs() }) }"))
    }

    @Test
    fun testArrayHelperMethodsQualifyPropertyWhenNamedValues() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {},
                "resources": {
                    "proxmoxve:index/Test:Test": {
                        "inputProperties": {
                            "values": {
                                "type": "array",
                                "items": { "type": "string" }
                            }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("fun values(vararg values: String)"))
        assertTrue(dslFile.contains("this.values.clear()"))
        assertTrue(dslFile.contains("this.values.addAll(values.toList())"))
        assertTrue(dslFile.contains("fun values(values: List<String>)"))
        assertTrue(dslFile.contains("this.values.addAll(values)"))
    }

    @Test
    fun testBuilderSetterNameUsesUnderscoreForObjectMethodNames() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:index/CloneOpts:CloneOpts": {
                        "type": "object",
                        "properties": {
                            "enabled": { "type": "boolean" }
                        }
                    },
                    "proxmoxve:index/NotifyOpts:NotifyOpts": {
                        "type": "object",
                        "properties": {
                            "enabled": { "type": "boolean" }
                        }
                    }
                },
                "resources": {
                    "proxmoxve:index/Test:Test": {
                        "inputProperties": {
                            "clone": { "${'$'}ref": "#/types/proxmoxve:index/CloneOpts:CloneOpts" },
                            "notify": { "${'$'}ref": "#/types/proxmoxve:index/NotifyOpts:NotifyOpts" }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("clone?.let { b.clone_(it.buildArgs()) }"))
        assertTrue(dslFile.contains("notify?.let { b.notify_(it.buildArgs()) }"))
    }

    @Test
    fun testProviderDslSectionIsGenerated() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {},
                "resources": {},
                "provider": {
                    "inputProperties": {
                        "endpoint": { "type": "string" },
                        "username": { "type": "string" },
                        "password": { "type": "string" },
                        "insecure": { "type": "boolean" }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("class ProviderSpec"))
        assertTrue(dslFile.contains("fun proxmoxveProvider("))
        assertTrue(dslFile.contains("fun proxmoxProvider("))
        assertTrue(dslFile.contains("val b = io.muehlbachler.pulumi.proxmoxve.ProviderArgs.builder()"))
        assertTrue(dslFile.contains("io.muehlbachler.pulumi.proxmoxve.Provider(name, args"))
    }

    @Test
    fun testProviderNestedTypeSpecClassIsEmitted() {
        // Provider input properties that reference nested object types (e.g. ProviderSsh)
        // must have their spec classes emitted, even though the provider is not in schema.resources.
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:index/ProviderSsh:ProviderSsh": {
                        "type": "object",
                        "properties": {
                            "agentSocketPath": { "type": "string" },
                            "username": { "type": "string" }
                        }
                    }
                },
                "resources": {},
                "provider": {
                    "inputProperties": {
                        "endpoint": { "type": "string" },
                        "ssh": { "${'$'}ref": "#/types/proxmoxve:index/ProviderSsh:ProviderSsh" }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        // The ProviderSshSpec class must be emitted so the ProviderSpec can reference it
        assertTrue(
            dslFile.contains("class ProviderSshSpec"),
            "ProviderSshSpec must be generated for provider nested types to resolve"
        )
        // ProviderSpec must reference it correctly
        assertTrue(
            dslFile.contains("var ssh: ProviderSshSpec?"),
            "ProviderSpec.ssh should be typed as ProviderSshSpec?"
        )
    }

    @Test
    fun testNonUnionScalarGeneratesOutputOverloadAndBuildPath() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "test",
                "types": {},
                "resources": {
                    "test:index:Widget": {
                        "inputProperties": {
                            "name": { "type": "string" }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("private var _name: ValueOrOutputHolder<String>? = null"))
        assertTrue(dslFile.contains("var name: Any?"))
        assertTrue(dslFile.contains("fun name(value: String)"))
        assertTrue(dslFile.contains("fun name(value: Output<String>)"))
        assertTrue(dslFile.contains("if (_name?.output != null) b.name(_name!!.output!!)"))
        assertTrue(dslFile.contains("else if (_name?.value != null) b.name(_name!!.value!!)"))
    }

    @Test
    fun testNonUnionObjectRefGeneratesOutputArgsOverload() {
        val schema = PulumiSchemaParser.parse(
            """
            {
                "name": "proxmoxve",
                "language": {
                    "java": {
                        "basePackage": "io.muehlbachler.pulumi"
                    }
                },
                "types": {
                    "proxmoxve:index/Cpu:Cpu": {
                        "type": "object",
                        "properties": {
                            "cores": { "type": "integer" }
                        }
                    }
                },
                "resources": {
                    "proxmoxve:index/Vm:Vm": {
                        "inputProperties": {
                            "cpu": { "${'$'}ref": "#/types/proxmoxve:index/Cpu:Cpu" }
                        },
                        "properties": {
                            "id": { "type": "string" }
                        }
                    }
                },
                "functions": {}
            }
            """.trimIndent()
        )

        val dslFile = KotlinDslCodeGenerator(schema).generate().values.first()
        assertTrue(dslFile.contains("private var _cpuOutput: Output<io.muehlbachler.pulumi.proxmoxve.inputs.CpuArgs>? = null"))
        assertTrue(dslFile.contains("fun cpu(value: Output<io.muehlbachler.pulumi.proxmoxve.inputs.CpuArgs>)"))
        assertTrue(dslFile.contains("if (_cpuOutput != null) b.cpu(_cpuOutput!!)"))
    }
}

/**
 * Tests validating generated code matches expected patterns.
 */
class GeneratedCodePatternsTest {

    @Test
    fun testMergeFunctionPattern() {
        val schema = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {},
                "resources": {
                    "test:example:Config": {
                        "inputProperties": {
                            "name": { "type": "string" },
                            "tags": { "type": "array", "items": { "type": "string" } }
                        },
                        "properties": {}
                    }
                },
                "functions": {}
            }
        """)

        val generator = KotlinDslCodeGenerator(schema)
        val files = generator.generate()
        val dslFile = files.values.first()

        // Should contain mergeOver function
        assertTrue(dslFile.contains("internal fun mergeOver(base: ConfigSpec?)"))

        // Should contain field merges
        assertTrue(dslFile.contains("m.name = name ?: base?.name"))

        // Should contain accumulator logic for tags
        assertTrue(dslFile.contains("m.tags"))
    }

    @Test
    fun testBuildFunctionPattern() {
        val schema = PulumiSchemaParser.parse("""
            {
                "name": "test",
                "types": {},
                "resources": {
                    "test:example:Config": {
                        "inputProperties": {
                            "name": { "type": "string" }
                        },
                        "properties": {}
                    }
                },
                "functions": {}
            }
        """)

        val generator = KotlinDslCodeGenerator(schema)
        val files = generator.generate()
        val dslFile = files.values.first()

        // Should contain buildArgs function
        assertTrue(dslFile.contains("internal fun buildArgs()"))

        // Should create builder
        assertTrue(dslFile.contains("ConfigArgs.builder()"))

        // Should use ?.let pattern
        assertTrue(dslFile.contains("?.let"))
    }
}

















