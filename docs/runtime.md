# Runtime and scripting

## Including providers

Put each include on its own line at the top of a `.pulumi.kts` script:

```kotlin
@file:Include("command:1.2.1")
@file:Include("pulumi/daniel_muehlbachler_pietrzykowski/proxmoxve:8.7.0")

import com.pulumi.command.dsl.*
import io.muehlbachler.pulumi.proxmoxve.dsl.*
```

Accepted forms are `name`, `name:version`, `publisher/name:version` and
`source/publisher/name:version`. Source and publisher default to `pulumi`;
the version defaults to `latest`. Pin versions for reproducible projects.
The DSL package normally appends `.dsl` to the Java SDK package, which is
derived from the schema's Java base package and package name.

Includes download the schema and Java SDK from the Pulumi Registry and Maven,
generate Kotlin source, and compile a DSL JAR. The cache is located at
`.pulumi-libs/<source>/<publisher>/<name>/<version>/` relative to the script.
Existing `java-sdk.jar` and `kotlin/dsl.jar` files are reused, including under
`latest`, so `latest` is not refreshed automatically on each run. Remove the
specific cached version directory if you deliberately want to regenerate it.
Keep this cache out of source control.

An include materialization failure is reported as a warning; compilation can
then fail if the required DSL symbols are unavailable. Set
`PULUMI_INCLUDE_DEBUG=true` for generated-DSL compiler classpath diagnostics.
Including a package does not itself configure credentials or replace the
Pulumi provider plugin.

## Composing scripts and dependencies

Standard Kotlin scripting annotations are available:

```kotlin
@file:Include("command:1.2.1")
@file:Import("./resources.pulumi.kts")
@file:Repository("https://repo.maven.apache.org/maven2")
@file:DependsOn("com.example:shared-infrastructure:1.0.0")
```

Use `@file:Import` for script fragments, and `@file:DependsOn` for Maven
artifacts or local JARs. Relative import and local dependency paths are resolved
from the script location. An included provider supplies the generated DSL and
Java SDK to the script classpath; include the providers needed by your program.
The runner imports `Pulumi` and `Output` by default, but provider DSL symbols
must be imported explicitly.

## Prebuilding a runtime bundle

The Gradle codegen module can prepare a bundle separately from script execution:

```sh
./gradlew :codegen:assemblePulumiRuntimeBundle \
  -PpulumiRuntime.source=pulumi \
  -PpulumiRuntime.publisher=pulumi \
  -PpulumiRuntime.name=command \
  -PpulumiRuntime.version=1.2.1 \
  -PpulumiRuntime.compile=true
```

This downloads the schema and Java SDK, generates source, compiles the DSL and
writes `modules/codegen/build/runtime-bundles/pulumi/pulumi/command/1.2.1/runtime-classpath.txt`.
Without `-PpulumiRuntime.compile=true`, the task generates source but does not
compile the DSL or write the manifest. Set the environment variable
`PULUMI_RUNTIME_CLASSPATH_FILE` to the manifest's absolute path, or pass
`-Dpulumi.runtime.classpath.file=/absolute/path/to/runtime-classpath.txt` to
the runner JVM, to add the listed JARs to the script classpath. This is an
alternative to materializing that provider with `@file:Include`.

For a reusable library compiled against an included DSL, make the generated
DSL and Java SDK compile-time dependencies rather than embedding them, and
make them available to the script at runtime.
