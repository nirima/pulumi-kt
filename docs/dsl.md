# DSL guide

The DSL is generated from a provider's Pulumi schema. Names, fields and types
depend on that schema; use the provider's Pulumi documentation for required
inputs and resource behavior. The snippets below use the Command provider,
included with `@file:Include("command:1.2.1")`, and run inside `Pulumi.run`.

## Resources and nested blocks

A generated resource function takes a Pulumi logical name, optional
`CustomResourceOptions`, and a spec lambda. It returns the corresponding Java
SDK resource.

```kotlin
import com.pulumi.command.dsl.RemoteCommand

val command = RemoteCommand("check-host") {
    connection {
        host = "example.com"
        user = "deploy"
    }
    create = "hostname"
}
```

Nested blocks configure nested input objects. Repeating a nested block on the
same spec configures the same nested object, so it can be built up in stages.
Required inputs are checked when the spec is converted to Java SDK arguments.

## Templates

`ResourceName_Template` captures a reusable base spec. Calling the resulting
template creates a resource; an optional lambda supplies instance overrides.

```kotlin
import com.pulumi.command.dsl.RemoteCommand_Template

val remoteCommand = RemoteCommand_Template {
    connection {
        host = "example.com"
        user = "deploy"
    }
}

val hostname = remoteCommand("hostname") {
    create = "hostname"
}
val uptime = remoteCommand("uptime") {
    create = "uptime"
    connection { user = "operator" }
}
```

For ordinary values, non-null overrides replace base scalar values and nested
objects merge recursively. List fields whose names contain `tags`, `keys`,
`labels`, `annotations`, `headers` or `variables` accumulate base items
followed by override items, without deduplication. Other lists are replaced by
a non-empty override; an empty override inherits the base list. These are
generator heuristics, not provider-specific merge rules.

An `Output` stored on a base field can take precedence over a plain-value
override for some generated field types. Avoid mixing output and plain-value
representations for the same field across template layers; inspect the
generated DSL when the distinction matters.

## Mixins

A mixin is an ordinary extension lambda for a particular generated spec.
Apply it with `mixin` or unary `+`. Mixins execute in order on the same spec;
later assignments can replace earlier ones.

```kotlin
import com.pulumi.command.dsl.RemoteCommand
import com.pulumi.command.dsl.RemoteCommandSpec

val deployHost: RemoteCommandSpec.() -> Unit = {
    connection { host = "example.com"; user = "deploy" }
}
val withCommand: RemoteCommandSpec.() -> Unit = {
    create = "hostname"
}

val check = RemoteCommand("check") {
    +deployHost
    mixin(withCommand)
}
```

## Inputs, outputs and secrets

Scalar inputs commonly accept either a literal or a Pulumi `Output`. Typed
function overloads are available for both; some scalar properties also accept
an output via assignment.

```kotlin
import com.pulumi.command.dsl.LocalCommand

val first = LocalCommand("first") {
    create = "echo hello"
}
val second = LocalCommand("second") {
    create(first.stdout().applyValue { text -> "echo Received: $text" })
}
ctx.export("result", second.stdout())
```

Passing an output as an input lets Pulumi track the dependency. Use
`ctx.config().require(...)` for configuration and
`ctx.config().requireSecret(...)` for secrets, passing secret outputs directly
to compatible inputs. Avoid printing secrets or embedding them in shell
commands. Treat external values interpolated into shell commands as untrusted
and escape or validate them appropriately.

## Collections and unions

List inputs are exposed as mutable lists; non-accumulator lists also have
list and vararg functions. For lists of nested objects, a singular helper
adds an item. Exact names come from the schema.

```kotlin
import com.pulumi.command.dsl.LocalCommand

val command = LocalCommand("shell") {
    interpreter("sh", "-c")
    create = "echo hello"
}
```

Some union inputs accept a single string or a list of strings through typed
overloads. Structural unions may provide variant-specific builder functions
and a `...Raw` function for a string alternative. Prefer typed overloads for
`Output` values: assigning an output directly to an ambiguous union is not
supported. Inspect the generated source for the available forms.

## Resource options and providers

Pass Java SDK `CustomResourceOptions` to generated resource functions or
template invocations. For example:

```kotlin
import com.pulumi.command.dsl.LocalCommand
import com.pulumi.resources.CustomResourceOptions

val first = LocalCommand("first") { create = "echo first" }
val second = LocalCommand(
    "second",
    options = CustomResourceOptions.builder().dependsOn(first).build()
) {
    create = "echo second"
}
```

When the schema defines a provider, the generator also emits a provider helper
named from the package, such as `proxmoxveProvider`. Pass an explicit provider
through `CustomResourceOptions` when needed. Pulumi configuration, components,
assets and other Java SDK APIs remain available directly from Kotlin.
