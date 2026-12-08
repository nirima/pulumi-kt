package com.nirima.pulumi.codegen.schema

import com.nirima.pulumi.codegen.kotlin.CodeGenerationConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LanguageConfigTest {

    // ─── javaLanguageConfig() ─────────────────────────────────────────────────

    @Test
    fun javaConfigDecodesBasePackage() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi","buildFiles":"gradle"}}}"""
        )
        val cfg = schema.javaLanguageConfig()
        assertEquals("io.muehlbachler.pulumi", cfg?.basePackage)
        assertEquals("gradle", cfg?.buildFiles)
    }

    @Test
    fun javaConfigReturnsNullWhenAbsent() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"command","types":{},"resources":{},"functions":{}}"""
        )
        assertNull(schema.javaLanguageConfig())
    }

    @Test
    fun javaConfigToleratesUnknownFields() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"test","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"com.example","unknownFutureField":"ignored"}}}"""
        )
        assertEquals("com.example", schema.javaLanguageConfig()?.basePackage)
    }

    // ─── kotlinLanguageConfig() ───────────────────────────────────────────────

    @Test
    fun kotlinConfigReturnsNullWhenAbsent() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"}}}"""
        )
        assertNull(schema.kotlinLanguageConfig())
    }

    @Test
    fun kotlinConfigDecodesDslPackage() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"test","types":{},"resources":{},"functions":{},"language":{"kotlin":{"dslPackage":"com.custom.dsl"}}}"""
        )
        assertEquals("com.custom.dsl", schema.kotlinLanguageConfig()?.dslPackage)
    }

    @Test
    fun kotlinConfigDecodesDslSuffix() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"test","types":{},"resources":{},"functions":{},"language":{"kotlin":{"dslSuffix":"kt"}}}"""
        )
        assertEquals("kt", schema.kotlinLanguageConfig()?.dslSuffix)
    }

    // ─── javaPackageName() ────────────────────────────────────────────────────

    @Test
    fun javaPackageNameUsesBasePackageFromSchema() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"}}}"""
        )
        assertEquals("io.muehlbachler.pulumi.proxmoxve", schema.javaPackageName())
    }

    @Test
    fun javaPackageNameDefaultsToComPulumiWhenNoBasePackage() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"command","types":{},"resources":{},"functions":{}}"""
        )
        assertEquals("com.pulumi.command", schema.javaPackageName())
    }

    // ─── kotlinDslPackageName() ───────────────────────────────────────────────

    @Test
    fun kotlinDslPackageAppendsDslSuffixToJavaPackage() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"}}}"""
        )
        assertEquals("io.muehlbachler.pulumi.proxmoxve.dsl", schema.kotlinDslPackageName())
    }

    @Test
    fun kotlinDslPackageDefaultsToComPulumiWhenNoJavaBasePackage() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"command","types":{},"resources":{},"functions":{}}"""
        )
        assertEquals("com.pulumi.command.dsl", schema.kotlinDslPackageName())
    }

    @Test
    fun kotlinDslPackageUsesExplicitDslPackageFromKotlinSection() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"},"kotlin":{"dslPackage":"com.example.custom.dsl"}}}"""
        )
        assertEquals("com.example.custom.dsl", schema.kotlinDslPackageName())
    }

    @Test
    fun kotlinDslPackageUsesCustomSuffixFromKotlinSection() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"},"kotlin":{"dslSuffix":"kt"}}}"""
        )
        assertEquals("io.muehlbachler.pulumi.proxmoxve.kt", schema.kotlinDslPackageName())
    }

    // ─── CodeGenerationConfig.fromSchema() ───────────────────────────────────

    @Test
    fun fromSchemaDerivesPackageFromJavaBasePackage() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"}}}"""
        )
        val cfg = CodeGenerationConfig.fromSchema(schema)
        assertEquals("io.muehlbachler.pulumi.proxmoxve.dsl", cfg.packageName)
    }

    @Test
    fun fromSchemaDerivesPackageWhenNoJavaSection() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"command","types":{},"resources":{},"functions":{}}"""
        )
        val cfg = CodeGenerationConfig.fromSchema(schema)
        assertEquals("com.pulumi.command.dsl", cfg.packageName)
    }

    @Test
    fun fromSchemaRespectsProgrammaticOverrideForPackageName() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"}}}"""
        )
        val overrides = CodeGenerationConfig(packageName = "com.mycompany.proxmox.dsl")
        val cfg = CodeGenerationConfig.fromSchema(schema, overrides)
        assertEquals("com.mycompany.proxmox.dsl", cfg.packageName)
    }

    @Test
    fun fromSchemaPrefersDslPackageFromKotlinSectionOverJavaDerived() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"},"kotlin":{"dslPackage":"com.explicit.dsl"}}}"""
        )
        val cfg = CodeGenerationConfig.fromSchema(schema)
        assertEquals("com.explicit.dsl", cfg.packageName)
    }

    @Test
    fun fromSchemaAcceptsKotlinConfigOverrideDirectly() {
        val schema = PulumiSchemaParser.parse(
            """{"name":"proxmoxve","types":{},"resources":{},"functions":{},"language":{"java":{"basePackage":"io.muehlbachler.pulumi"}}}"""
        )
        val overrides = CodeGenerationConfig(
            kotlinConfig = KotlinLanguageConfig(dslSuffix = "generated")
        )
        // The override carries dslSuffix but no explicit packageName, so
        // fromSchema recomputes using kotlinDslPackageName which uses default dsl
        // (because overrides.packageName is the data class default "io.muehlbachler.pulumi.dsl",
        // which differs from the schema-derived value — so the override wins here)
        val cfg = CodeGenerationConfig.fromSchema(schema, overrides)
        // The explicit kotlinConfig is preserved in the result
        assertEquals(KotlinLanguageConfig(dslSuffix = "generated"), cfg.kotlinConfig)
    }
}


