package org.example.app

import com.nirima.pulumi.kts.ScriptRunner
import java.io.File
import kotlin.script.experimental.api.ScriptDiagnostic

private fun defaultScript(cwd: File): File {

    val fallback = File(cwd, "main.pulumi.kts")
    if (fallback.exists()) {
        return fallback
    }

    error("No script file provided and no default script found from ${cwd.absolutePath}")
}

fun main(args: Array<String>) {
    val cwd = File(System.getProperty("user.dir"))
    val scriptFile = args.firstOrNull()?.let(::File) ?: defaultScript(cwd)

    require(scriptFile.exists()) { "Script file not found: ${scriptFile.absolutePath}" }

    val result = ScriptRunner().execute(scriptFile)
    result.reports
        .filter { report -> report.severity >= ScriptDiagnostic.Severity.WARNING }
        .forEach { report ->
            System.err.println("[${report.severity}] ${report.message}")
        }

    val errors = result.reports.filter { report ->
        report.severity >= ScriptDiagnostic.Severity.ERROR
    }

    if (errors.isNotEmpty()) {
        val message = errors.joinToString("\n") { report -> report.message }
        throw IllegalStateException("Pulumi script failed to compile/evaluate:\n$message")
    }

}

