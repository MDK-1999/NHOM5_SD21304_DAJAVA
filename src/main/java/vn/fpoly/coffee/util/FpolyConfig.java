package vn.fpoly.coffee.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

public final class FpolyConfig {
    private FpolyConfig() {}

    public static String environment(String key) {
        String value = environment(System::getenv, key);
        if (!key.startsWith("SMTP_")) return value;
        String host = environment(System::getenv, "SMTP_HOST");
        if (host != null && !host.isBlank()) return value;
        return SavedGmail.SETTINGS.get(key);
    }

    static String environment(Function<String, String> source, String key) {
        String current = source.apply("FPOLY_" + key);
        return current == null || current.isBlank() ? source.apply("ANNHIEN_" + key) : current;
    }

    public static Path configurationFile(String file) {
        Path home = Path.of(System.getProperty("user.home"));
        Path branded = home.resolve(".fpoly-coffee").resolve(file);
        Path previous = home.resolve(".an-nhien").resolve(file);
        return Files.notExists(branded) && Files.isRegularFile(previous) ? previous : branded;
    }

    private static final class SavedGmail {
        private static final Map<String, String> SETTINGS = load();

        private static Map<String, String> load() {
            if (!System.getProperty("os.name").startsWith("Windows")) return Map.of();
            String appData = System.getenv("LOCALAPPDATA");
            String systemRoot = System.getenv("SystemRoot");
            if (appData == null || systemRoot == null) return Map.of();
            if (!Files.isRegularFile(Path.of(appData, "CaPheFPOLY", "gmail-smtp.clixml"))) return Map.of();

            Path powershell = Path.of(systemRoot, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            // Windows can decrypt this file only under the account that saved it.
            String command = """
                    $ErrorActionPreference = 'Stop'
                    $file = Join-Path $env:LOCALAPPDATA 'CaPheFPOLY\\gmail-smtp.clixml'
                    $credential = Import-Clixml -LiteralPath $file
                    $user = $credential.UserName
                    $password = $credential.GetNetworkCredential().Password
                    if ($user -match '^[A-Za-z0-9._+%-]+@gmail\\.com$' -and $password -match '^[a-zA-Z0-9]{16}$') {
                        [Console]::WriteLine($user)
                        [Console]::WriteLine($password)
                    }
                    """;
            try {
                Process process = new ProcessBuilder(powershell.toString(), "-NoProfile", "-NonInteractive", "-Command", command)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try (var output = process.getInputStream()) {
                    if (!process.waitFor(8, TimeUnit.SECONDS) || process.exitValue() != 0) return Map.of();
                    String[] result = new String(output.readAllBytes(), StandardCharsets.US_ASCII).split("\\R");
                    if (result.length != 2) return Map.of();
                    return Map.of("SMTP_HOST", "smtp.gmail.com", "SMTP_PORT", "587", "SMTP_FROM", result[0],
                            "SMTP_USER", result[0], "SMTP_PASSWORD", result[1]);
                } finally {
                    if (process.isAlive()) process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Map.of();
            } catch (IOException e) {
                return Map.of();
            }
        }
    }
}
