package com.nirima.pulumi.kts

import java.io.File
import java.net.URI
import kotlin.script.experimental.annotations.KotlinScript
import kotlin.script.experimental.api.ResultWithDiagnostics
import kotlin.script.experimental.api.ScriptConfigurationRefinementContext
import kotlin.script.experimental.api.ScriptAcceptedLocation
import kotlin.script.experimental.api.ScriptCompilationConfiguration
import kotlin.script.experimental.api.SourceCode
import kotlin.script.experimental.api.acceptedLocations
import kotlin.script.experimental.api.asSuccess
import kotlin.script.experimental.api.defaultImports
import kotlin.script.experimental.api.ide
import kotlin.script.experimental.api.refineConfiguration
import kotlin.script.experimental.api.valueOrNull
import kotlin.script.experimental.dependencies.DependsOn
import kotlin.script.experimental.dependencies.ExternalDependenciesResolver
import kotlin.script.experimental.dependencies.Repository
import kotlin.script.experimental.dependencies.RepositoryCoordinates
import kotlin.script.experimental.host.FileBasedScriptSource
import kotlin.script.experimental.jvm.dependenciesFromCurrentContext
import kotlin.script.experimental.jvm.jvm
import kotlin.script.experimental.jvm.updateClasspath
import org.jetbrains.kotlin.mainKts.Import
import org.jetbrains.kotlin.mainKts.MainKtsConfigurator

private val basePulumiImports = listOf(
    "com.pulumi.Pulumi",
    "com.pulumi.core.Output"
)

@Target(AnnotationTarget.FILE)
@Retention(AnnotationRetention.SOURCE)
@Repeatable
annotation class Include(vararg val value: String)

@KotlinScript(
    fileExtension = "kts",
    filePathPattern = ".*\\.pulumi\\.kts",
    compilationConfiguration = PulumiMainKtsCompilationConfiguration::class
)
abstract class PulumiMainKtsScript : PulumiScript()

object PulumiMainKtsCompilationConfiguration : ScriptCompilationConfiguration({
    jvm {
        dependenciesFromCurrentContext(wholeClasspath = true)
    }

    ide {
        acceptedLocations(ScriptAcceptedLocation.Everywhere)
    }

    defaultImports(*basePulumiImports.toTypedArray())
    defaultImports(DependsOn::class, Repository::class)
    defaultImports(Import::class)
    defaultImports(Include::class)

    refineConfiguration {
        onAnnotations(DependsOn::class, Repository::class, Import::class, Include::class, handler = ::resolveMainKtsDependencies)
    }
}) {
    @Suppress("unused")
    private fun readResolve(): Any = PulumiMainKtsCompilationConfiguration
}

private fun resolveMainKtsDependencies(
    context: ScriptConfigurationRefinementContext
): ResultWithDiagnostics<ScriptCompilationConfiguration> {
    val scriptDir = findScriptDirectory(context.script)
    val includeClasspath = IncludeDirectiveProcessor().resolveFromSource(context.script.text, scriptDir)

    val configurator = if (scriptDir != null) {
        MainKtsConfigurator().transformResolver { resolver ->
            ScriptRelativeDependenciesResolver(scriptDir, resolver)
        }
    } else {
        MainKtsConfigurator()
    }

    val configured = configurator.invoke(context)
    if (includeClasspath.isEmpty()) {
        return configured
    }

    val baseConfiguration = configured.valueOrNull() ?: return configured
    return ScriptCompilationConfiguration(baseConfiguration) {
        jvm {
            updateClasspath(includeClasspath)
        }
    }.asSuccess()
}

private fun findScriptDirectory(source: SourceCode): File? {
    ScriptExecutionPathContext.currentScriptDir()?.let { return it }

    (source as? FileBasedScriptSource)?.file?.parentFile?.let { return it }

    val locationId = source.locationId?.trim().orEmpty()
    if (locationId.isEmpty()) {
        return null
    }

    val fromUri = runCatching {
        val uri = URI(locationId)
        if (uri.scheme.equals("file", ignoreCase = true)) File(uri) else null
    }.getOrNull()

    val file = fromUri ?: File(locationId)
    return file.parentFile?.takeIf { parent -> parent.exists() }
}

private fun looksLikeLocalRelativePath(value: String): Boolean {
    if (value.isBlank()) {
        return false
    }

    if (File(value).isAbsolute) {
        return false
    }

    val hasUriScheme = runCatching { URI(value).scheme != null }.getOrDefault(false)
    if (hasUriScheme) {
        return false
    }

    val looksLikeMavenCoordinate =
        value.count { it == ':' } >= 2 && !value.contains('/') && !value.contains('\\')
    if (looksLikeMavenCoordinate) {
        return false
    }

    return value.contains('/') || value.contains('\\') || value.endsWith(".jar") || value.startsWith(".")
}

private class ScriptRelativeDependenciesResolver(
    private val scriptDir: File,
    private val delegate: ExternalDependenciesResolver
) : ExternalDependenciesResolver {

    override fun acceptsRepository(repositoryCoordinates: RepositoryCoordinates): Boolean =
        delegate.acceptsRepository(repositoryCoordinates)

    override fun acceptsArtifact(artifactCoordinates: String): Boolean =
        delegate.acceptsArtifact(artifactCoordinates)

    override fun addRepository(
        repositoryCoordinates: RepositoryCoordinates,
        options: ExternalDependenciesResolver.Options,
        sourceCodeLocation: SourceCode.LocationWithId?
    ): ResultWithDiagnostics<Boolean> =
        delegate.addRepository(repositoryCoordinates, options, sourceCodeLocation)

    override suspend fun resolve(
        artifactCoordinates: String,
        options: ExternalDependenciesResolver.Options,
        sourceCodeLocation: SourceCode.LocationWithId?
    ): ResultWithDiagnostics<List<File>> {
        if (!looksLikeLocalRelativePath(artifactCoordinates)) {
            return delegate.resolve(artifactCoordinates, options, sourceCodeLocation)
        }

        val candidate = File(scriptDir, artifactCoordinates).normalize()
        if (candidate.exists()) {
            return delegate.resolve(candidate.absolutePath, options, sourceCodeLocation)
        }

        return delegate.resolve(artifactCoordinates, options, sourceCodeLocation)
    }
}
