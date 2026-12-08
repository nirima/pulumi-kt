package com.nirima.pulumi.kts

import java.io.File

internal object ScriptExecutionPathContext {
    private val currentScriptDir = ThreadLocal<File?>()

    fun currentScriptDir(): File? = currentScriptDir.get()

    fun <T> withScriptDir(scriptDir: File?, action: () -> T): T {
        val previous = currentScriptDir.get()
        currentScriptDir.set(scriptDir)
        return try {
            action()
        } finally {
            currentScriptDir.set(previous)
        }
    }
}

