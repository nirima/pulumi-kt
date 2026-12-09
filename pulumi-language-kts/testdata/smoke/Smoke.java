// Exercises the real Java host's JAR executor without requiring the Kotlin runner.
public final class Smoke {
    public static void main(String[] args) throws java.io.IOException {
        if (!java.nio.file.Files.isRegularFile(java.nio.file.Path.of("main.pulumi.kts"))) {
            throw new IllegalStateException("Incorrect working directory");
        }
        java.nio.file.Files.writeString(java.nio.file.Path.of("smoke-result"), System.getenv("PULUMI_STACK"));
    }
}
