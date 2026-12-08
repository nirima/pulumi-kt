import org.gradle.api.file.DuplicatesStrategy

plugins {
    // Apply the shared build logic from a convention plugin.
    // The shared code is located in `buildSrc/src/main/kotlin/kotlin-jvm.gradle.kts`.
    id("buildsrc.convention.kotlin-jvm")
    id("com.gradleup.shadow") version "9.2.2"
    // Apply the Application plugin to add support for building an executable JVM application.
    application
}

dependencies {
    implementation(project(":codegen"))
    implementation(libs.pulumi)

    implementation("org.jetbrains.kotlin:kotlin-scripting-common")
    implementation("org.jetbrains.kotlin:kotlin-scripting-dependencies")
    implementation("org.jetbrains.kotlin:kotlin-scripting-dependencies-maven")
    implementation("org.jetbrains.kotlin:kotlin-main-kts")
    implementation("org.jetbrains.kotlin:kotlin-scripting-jvm")
    implementation("org.jetbrains.kotlin:kotlin-scripting-jvm-host")
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:${libs.versions.kotlin.get()}")

    testImplementation(kotlin("test"))
}

application {
    // Define the Fully Qualified Name for the application main class
    // (Note that Kotlin compiles `App.kt` to a class with FQN `com.example.app.AppKt`.)
    mainClass = "org.example.app.AppKt"
}

tasks.shadowJar {
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    mergeServiceFiles()

    manifest {
        attributes["Main-Class"] = "org.example.app.AppKt"
    }
}


//
//tasks.register<Jar>("uberJar") {
//    group = "build"
//    description = "Builds a standalone executable jar with runtime dependencies."
//
//    archiveClassifier.set("all")
//    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
//
//    manifest {
//        attributes["Main-Class"] = "org.example.app.AppKt"
//    }
//
//    from(sourceSets.main.get().output)
//    dependsOn(configurations.runtimeClasspath)
//
//    from({
//        configurations.runtimeClasspath.get().filter { it.exists() }.map { dependency ->
//            if (dependency.isDirectory) dependency else zipTree(dependency)
//        }
//    })
//}
//
