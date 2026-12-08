import org.openapitools.generator.gradle.plugin.tasks.GenerateTask
import org.gradle.jvm.tasks.Jar

plugins {
    id("buildsrc.convention.kotlin-jvm")
    alias(libs.plugins.kotlinPluginSerialization)
    id("org.openapi.generator") version "7.7.0"
}

dependencies {
    implementation(libs.kotlinpoet)
    implementation(libs.bundles.kotlinxEcosystem)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("io.gsonfire:gson-fire:1.9.0")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("javax.annotation:javax.annotation-api:1.3.2")

    testImplementation(kotlin("test"))
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("junit:junit:4.13.2")
}

sourceSets {
    named("main") {
        java.srcDir(layout.buildDirectory.dir("generated/pulumi-openapi/src/main/java"))
    }
}

tasks.named<GenerateTask>("openApiGenerate") {
    generatorName.set("java")
    inputSpec.set(layout.projectDirectory.file("openapi/pulumi-spec.json").asFile.absolutePath)
    outputDir.set(layout.buildDirectory.dir("generated/pulumi-openapi").get().asFile.absolutePath)
    apiPackage.set("com.nirima.pulumi.codegen.openapi.client.api")
    modelPackage.set("com.nirima.pulumi.codegen.openapi.client.model")
    invokerPackage.set("com.nirima.pulumi.codegen.openapi.client.invoker")
    configOptions.set(
        mapOf(
            "library" to "okhttp-gson",
            "dateLibrary" to "java8",
            "sourceFolder" to "src/main/java",
            "hideGenerationTimestamp" to "true",
            "useOneOfInterfaces" to "false",
            "useRuntimeException" to "true",
            "serializableModel" to "true",
        )
    )
}

tasks.named("compileKotlin") {
    dependsOn("openApiGenerate")
}

tasks.named("compileJava") {
    dependsOn("openApiGenerate")
}

tasks.register("generatePulumiRegistryClient") {
    group = "codegen"
    description = "Generate the Pulumi registry Java client from the stored OpenAPI spec"
    dependsOn("openApiGenerate")
}

tasks.register<JavaExec>("downloadPulumiSchema") {
    group = "codegen"
    description = "Download a Pulumi package schema JSON to disk using the cached schema download client"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.nirima.pulumi.codegen.openapi.PulumiSchemaDownloadCliKt")
}

val runtimeSource = providers.gradleProperty("pulumiRuntime.source").orElse("pulumi")
val runtimePublisher = providers.gradleProperty("pulumiRuntime.publisher").orElse("pulumi")
val runtimePackageName = providers.gradleProperty("pulumiRuntime.name").orElse("command")
val runtimeVersion = providers.gradleProperty("pulumiRuntime.version").orElse("1.2.1")
val runtimeDslPackage = providers.gradleProperty("pulumiRuntime.dslPackage")
val runtimeBaseUrl = providers.gradleProperty("pulumiRuntime.baseUrl")
val runtimeMavenRepo = providers.gradleProperty("pulumiRuntime.mavenRepo")
val runtimeForceRefresh = providers.gradleProperty("pulumiRuntime.forceRefresh").map(String::toBoolean).orElse(false)
val runtimeCompile = providers.gradleProperty("pulumiRuntime.compile").map(String::toBoolean).orElse(false)

val runtimeBundlePath = providers.provider {
    "runtime-bundles/${runtimeSource.get()}/${runtimePublisher.get()}/${runtimePackageName.get()}/${runtimeVersion.get()}"
}
val runtimeBundleDir = layout.buildDirectory.dir(runtimeBundlePath)
val runtimeSchemaPath = runtimeBundleDir.map { it.file("schema.json").asFile }
val runtimeSdkJarPath = runtimeBundleDir.map { it.file("java-sdk.jar").asFile }
val runtimeGeneratedSrcDir = runtimeBundleDir.map { it.dir("generated-src/main/kotlin").asFile }
val runtimeClasspathManifestPath = runtimeBundleDir.map { it.file("runtime-classpath.txt").asFile }

sourceSets {
    create("runtimeDsl") {
        java.srcDir(runtimeGeneratedSrcDir)
    }
}

dependencies {
    add("runtimeDslImplementation", libs.pulumi)
    add("runtimeDslImplementation", files(runtimeSdkJarPath))
}

tasks.register<JavaExec>("preparePulumiRuntimeBundle") {
    group = "codegen"
    description = "Download schema JSON and Java SDK jar for a Pulumi package runtime bundle"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.nirima.pulumi.codegen.openapi.PulumiSchemaDownloadCliKt")

    val argsList = mutableListOf(
        runtimeSource.get(),
        runtimePublisher.get(),
        runtimePackageName.get(),
        runtimeVersion.get(),
        "--output",
        runtimeSchemaPath.get().absolutePath,
        "--java-sdk-output",
        runtimeSdkJarPath.get().absolutePath,
        "--cache-dir",
        layout.buildDirectory.dir("downloaded-schemas").get().asFile.absolutePath,
    )
    runtimeBaseUrl.orNull?.let {
        argsList += listOf("--base-url", it)
    }
    runtimeMavenRepo.orNull?.let {
        argsList += listOf("--maven-repo", it)
    }
    if (runtimeForceRefresh.get()) {
        argsList += "--force-refresh"
    }
    args = argsList
}

tasks.register<JavaExec>("generatePulumiRuntimeDslSources") {
    group = "codegen"
    description = "Generate Kotlin DSL sources for the prepared Pulumi runtime bundle"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.nirima.pulumi.codegen.CodegenCliKt")
    dependsOn("preparePulumiRuntimeBundle")

    val argsList = mutableListOf(
        runtimeSchemaPath.get().absolutePath,
        "--output-dir",
        runtimeGeneratedSrcDir.get().absolutePath,
    )
    runtimeDslPackage.orNull?.let {
        argsList += listOf("--package", it)
    }
    args = argsList
}

tasks.named("compileRuntimeDslKotlin") {
    dependsOn("generatePulumiRuntimeDslSources")
}

tasks.register<Jar>("runtimeDslJar") {
    group = "codegen"
    description = "Compile generated runtime DSL sources and package them into a jar"
    archiveClassifier.set("runtime-dsl")
    from(sourceSets["runtimeDsl"].output)
    dependsOn("runtimeDslClasses")
}

val runtimeDslJarArchive = tasks.named<Jar>("runtimeDslJar").flatMap { it.archiveFile }

tasks.register<JavaExec>("writePulumiRuntimeClasspath") {
    group = "codegen"
    description = "Write classpath manifest for runtime DSL jar and downloaded Java SDK jar"
    dependsOn("runtimeDslJar", "preparePulumiRuntimeBundle")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.nirima.pulumi.codegen.runtime.RuntimeClasspathManifestCliKt")
    args(
        runtimeClasspathManifestPath.get().absolutePath,
        runtimeDslJarArchive.get().asFile.absolutePath,
        runtimeSdkJarPath.get().absolutePath,
    )
}

tasks.register("assemblePulumiRuntimeBundle") {
    group = "codegen"
    description = "End-to-end runtime bundle pipeline: download schema/sdk and generate DSL, with optional compile/jar packaging"
    dependsOn("generatePulumiRuntimeDslSources")
    if (runtimeCompile.get()) {
        dependsOn("writePulumiRuntimeClasspath")
    }
}
