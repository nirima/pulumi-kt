# pulumi-kt

Write Pulumi infrastructure as Kotlin scripts, using a generated Kotlin DSL over
Pulumi's Java SDKs. Define resources with compact, typed builder blocks while
keeping the full Kotlin language available for composition and reuse.

## Why Kotlin?

HCL is effective for declarative configuration, but more elaborate abstractions,
transformations and reuse can be awkward within a configuration language. Java
offers a full programming language and Pulumi's Java SDK, but nested builder
calls can obscure the infrastructure being described. Kotlin sits between the
two: lambda receivers and named arguments make nested definitions readable,
while functions, classes, collections and the JVM ecosystem provide ordinary
programming tools when you need them.

This project uses **Pulumi**, not Terraform: Pulumi still manages the resource
graph, state, previews, providers and deployments.

## Getting started

You need JDK 21, the [Pulumi CLI](https://www.pulumi.com/docs/install/), and
network access to build the runner and fetch provider packages. The Gradle
wrapper can provision its configured JDK toolchain. Configure a Pulumi backend
and credentials as appropriate for your environment.

Build the executable runner from a checkout:

```sh
./gradlew :app:shadowJar
```

Create a directory for your Pulumi project alongside `modules` in the checkout
(for example, `my-stack`), and add these two files:

**`my-stack/Pulumi.yaml`**

```yaml
name: kotlin-quickstart
runtime:
  name: java
  options:
    binary: ../modules/app/build/libs/app-all.jar
```

**`my-stack/main.pulumi.kts`**

```kotlin
@file:Include("command:1.2.1")

import com.pulumi.command.dsl.LocalCommand

Pulumi.run { ctx ->
    val greeting = LocalCommand("greeting") {
        create = "echo Hello from Kotlin"
    }

    ctx.export("greeting", greeting.stdout())
}
```

From `my-stack`, select a backend and create a stack, then preview and deploy:

```sh
pulumi login
pulumi stack init dev
pulumi preview
pulumi up
```

The Command provider runs the `echo` command on the machine executing the
deployment. A preview does not run the command; `pulumi up` does. Pulumi may
also download the provider plugin. Use `pulumi destroy` when finished.

The runner looks for `main.pulumi.kts` in its working directory by default.
When running the JAR directly, pass a different script path as its first
argument: `java -jar modules/app/build/libs/app-all.jar path/to/main.pulumi.kts`.
Scripts that create resources need a Pulumi deployment context, normally supplied
by the Pulumi CLI; running the JAR alone is useful for ordinary script checks.

## How it works

On script compilation, `@file:Include` resolves a Pulumi package, downloads
its schema and Java SDK, generates Kotlin DSL source from the schema, and
compiles that source into a JAR. The runner adds the generated DSL and SDK to
the script classpath, then compiles and executes the script. The resulting
resource objects are Pulumi Java SDK resources; the Pulumi engine and provider
plugins perform the actual deployment.

Artifacts are cached in `.pulumi-libs` next to the script. A first run can
therefore take longer and needs network access. Provider support depends on
the availability and compatibility of its schema and Java SDK; not every
schema shape is necessarily supported.

## DSL and scripting

- **Resources and nested blocks:** configure generated resource specs with
  Kotlin properties and lambdas.
- **Templates:** reuse a resource specification and supply per-instance overrides.
- **Mixins:** compose reusable spec lambdas with `mixin(...)` or unary `+`.
- **Inputs and outputs:** pass Pulumi outputs into resource inputs and export
  resource outputs.
- **Collections and unions:** use generated list helpers and typed overloads
  where the provider schema calls for them.
- **Options and providers:** use Pulumi's Java resource options and generated
  provider helpers.
- **Script composition:** include providers, import script fragments, and add
  Maven or local JAR dependencies.

See the [DSL guide](docs/dsl.md) for examples and merge behavior, and
[runtime and scripting](docs/runtime.md) for include syntax, caching and
classpath options.
