# Pulumi Kotlin Script language host

Set `runtime.name: kts` in `Pulumi.yaml`. The KTS language host delegates to the
bundled Pulumi Java host. It supplies `app-all.jar` as the default `binary`
option, using an absolute path next to the installed executable. If
`runtime.options.binary` is explicitly set, it is passed through as-is.

## Build and install

Archives target macOS, Linux, and Windows (`amd64` and `arm64`). Each one
contains both language hosts and the Kotlin runner, but **not a JVM**. Put a
`java` executable on `PATH` that can run your `app-all.jar` (use the Java
version required by the runner). No separate Pulumi Java plugin install is
needed.

This checkout does not contain the runner or its Gradle project. Obtain the
executable fat JAR at `modules/app/build/libs/app-all.jar`, or set
`KTS_RUNTIME_JAR` to its absolute path. Packaging also needs Go 1.27, Bash,
curl, tar, and `sha256sum` or `shasum`. The packager downloads and verifies the
pinned Java host archive from GitHub.

The GitHub Actions workflow builds all six archives after building the JAR. It
uploads them as workflow artifacts on every run and attaches them to a GitHub
Release when a semantic-version tag such as `0.1.0`, `v0.1.0`, or
`v0.1.0-alpha.1` is pushed. Archive filenames always use the `v` prefix.
Prerelease tags create GitHub prereleases. Tags such as `v0.1.0a` are not valid
semantic versions and are rejected.

From the repository root, build and install for your current machine:

```sh
platform="$(go env GOOS)-$(go env GOARCH)"
bash scripts/package.sh v0.1.0 "$(go env GOOS)" "$(go env GOARCH)"
pulumi plugin install language kts 0.1.0 \
  --file "dist/pulumi-language-kts-v0.1.0-$platform.tar.gz"
```

If using a prebuilt archive, run just the last command with its path and
matching version. Rebuilding the same version requires `--reinstall`. Give
Pulumi the entire archive, not just the KTS executable.

## Use

The [example](examples/hello) puts a `.pulumi.kts` script in the program
directory. Use the script filename and directory layout your runner expects:
the Java host runs `java -jar /absolute/path/to/app-all.jar` with the Pulumi
program directory as its working directory. The Java JAR executor does **not**
pass the `main` filename or `Run` arguments to the JAR; the runner must locate
the script itself. The example uses `main: .` for that reason.

```sh
cd examples/hello
pulumi login --local
pulumi stack init dev
pulumi preview
```

## Compatibility

The [Pulumi v3.279.0 language protocol][protocol] and
[Java host v1.40.6][java] are pinned together. The proxy forwards every
language RPC in that protocol, including both server-streaming RPCs. The Java
host's own feature limits still apply (for example, it skips dependency
installation for JARs and does not implement `Template`). Package discovery
uses `com.pulumi.bootstrap.internal.Main packages` on the JAR's classpath, so
discovery depends on what the runner bundles. The proxy does not inspect or
compile Kotlin scripts.

[protocol]: https://github.com/pulumi/pulumi/blob/v3.279.0/proto/pulumi/language.proto
[java]: https://github.com/pulumi/pulumi-java/releases/tag/v1.40.6
