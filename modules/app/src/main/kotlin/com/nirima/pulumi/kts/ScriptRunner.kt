package com.nirima.pulumi.kts

import java.io.File
import kotlin.script.experimental.api.EvaluationResult
import kotlin.script.experimental.api.ResultWithDiagnostics
import kotlin.script.experimental.api.ScriptCompilationConfiguration
import kotlin.script.experimental.api.ScriptEvaluationConfiguration
import kotlin.script.experimental.host.FileScriptSource
import kotlin.script.experimental.jvm.jvm
import kotlin.script.experimental.jvm.updateClasspath
import kotlin.script.experimental.jvmhost.BasicJvmScriptingHost
import kotlin.script.experimental.jvmhost.createJvmCompilationConfigurationFromTemplate

class ScriptRunner(
    private val host: BasicJvmScriptingHost = BasicJvmScriptingHost(),
    private val compilationConfiguration: ScriptCompilationConfiguration =
        createJvmCompilationConfigurationFromTemplate<PulumiMainKtsScript>()
) {
    private val includeDirectiveProcessor = IncludeDirectiveProcessor()

    fun execute(script: File, context: PulumiScriptContext? = null): ResultWithDiagnostics<EvaluationResult> {
        // Context is currently reserved for future script receiver wiring.
        @Suppress("UNUSED_VARIABLE")
        val ignoredContext = context
        val evaluationConfiguration = ScriptEvaluationConfiguration {}
        val processed = includeDirectiveProcessor.preprocess(script)
        val effectiveCompilationConfiguration = withRuntimeClasspath(
            base = compilationConfiguration,
            scriptIncludeClasspath = processed.extraClasspath,
        )

        return try {
            ScriptExecutionPathContext.withScriptDir(script.parentFile) {
                host.eval(
                    FileScriptSource(processed.scriptFile),
                    effectiveCompilationConfiguration,
                    evaluationConfiguration
                )
            }
        } finally {
            processed.tempFile?.delete()
        }


    }

    private fun withRuntimeClasspath(
        base: ScriptCompilationConfiguration,
        scriptIncludeClasspath: List<File>,
    ): ScriptCompilationConfiguration {
        val extraClasspath = (resolveRuntimeClasspathEntries() + scriptIncludeClasspath)
            .distinctBy { it.absolutePath }
        if (extraClasspath.isEmpty()) {
            return base
        }

        val mergedClasspath = (currentProcessClasspathEntries() + extraClasspath)
            .distinctBy { it.absolutePath }

        return ScriptCompilationConfiguration(base) {
            jvm {
                updateClasspath(mergedClasspath)
            }
        }
    }

    private fun currentProcessClasspathEntries(): List<File> =
        System.getProperty("java.class.path")
            .split(File.pathSeparatorChar)
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(::File)
            .filter(File::exists)
            .toList()

    private fun resolveRuntimeClasspathEntries(): List<File> {
        val manifestPath = System.getProperty(RUNTIME_CLASSPATH_FILE_PROPERTY)
            ?.takeIf { it.isNotBlank() }
            ?: System.getenv(RUNTIME_CLASSPATH_FILE_ENV)
                ?.takeIf { it.isNotBlank() }
            ?: return emptyList()

        val manifestFile = File(manifestPath)
        if (!manifestFile.exists()) {
            System.err.println("[WARNING] Runtime classpath manifest not found: ${manifestFile.absolutePath}")
            return emptyList()
        }

        return manifestFile
            .readLines()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map(::File)
            .filter { it.exists() }
            .toList()
    }

    companion object {
        const val RUNTIME_CLASSPATH_FILE_PROPERTY = "pulumi.runtime.classpath.file"
        const val RUNTIME_CLASSPATH_FILE_ENV = "PULUMI_RUNTIME_CLASSPATH_FILE"
    }
}