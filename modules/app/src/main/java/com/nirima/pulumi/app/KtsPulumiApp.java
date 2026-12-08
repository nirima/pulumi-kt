package com.nirima.pulumi.app;

import com.pulumi.Context;
import com.pulumi.Pulumi;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import javax.script.ScriptException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class KtsPulumiApp {
    private static final String SCRIPT_ENV_VAR = "PULUMI_KTS_FILE";
    private static final String SCRIPT_PROPERTY = "pulumi.kts.file";
    private static final String DEFAULT_SCRIPT_RESOURCE = "/scripts/main.main.kts";

    public static void main(String[] args) {
        Pulumi.run(ctx -> runScript(ctx, resolveScriptSource(args)));
    }

    private static ScriptSource resolveScriptSource(String[] args) {
        if (args.length > 0 && !args[0].isBlank()) {
            return ScriptSource.file(Path.of(args[0]));
        }

        String propertyValue = System.getProperty(SCRIPT_PROPERTY);
        if (propertyValue != null && !propertyValue.isBlank()) {
            return ScriptSource.file(Path.of(propertyValue));
        }

        String envValue = System.getenv(SCRIPT_ENV_VAR);
        if (envValue != null && !envValue.isBlank()) {
            return ScriptSource.file(Path.of(envValue));
        }

        return ScriptSource.resource(DEFAULT_SCRIPT_RESOURCE);
    }

    private static void runScript(Context ctx, ScriptSource source) {
        String script;
        try {
            script = source.read();
        } catch (IOException e) {
            throw new RuntimeException("Failed to load Kotlin script from " + source.describe(), e);
        }

        ScriptEngine engine = new ScriptEngineManager().getEngineByExtension("kts");
        if (engine == null) {
            throw new IllegalStateException("Kotlin script engine not found. Ensure kotlin-scripting-jsr223 is on the classpath.");
        }

        // Expose Pulumi context so scripts can define resources and exports.
        engine.put("ctx", ctx);
        engine.put("context", ctx);

        if (script.startsWith("package ")) {
            int firstNewline = script.indexOf('\n');
            if (firstNewline != -1) {
                script = script.substring(firstNewline + 1);
            }
        }

        try {
            engine.eval(script);
        } catch (ScriptException e) {
            throw new RuntimeException("Failed executing Kotlin script from " + source.describe(), e);
        }
    }

    private record ScriptSource(Path filePath, String resourcePath) {
        static ScriptSource file(Path filePath) {
            return new ScriptSource(filePath, null);
        }

        static ScriptSource resource(String resourcePath) {
            return new ScriptSource(null, resourcePath);
        }

        String describe() {
            return filePath != null ? filePath.toAbsolutePath().toString() : resourcePath;
        }

        String read() throws IOException {
            if (filePath != null) {
                return Files.readString(filePath, StandardCharsets.UTF_8);
            }

            try (InputStream is = KtsPulumiApp.class.getResourceAsStream(resourcePath)) {
                if (is == null) {
                    throw new IOException("Resource not found: " + resourcePath);
                }
                return new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }
}

