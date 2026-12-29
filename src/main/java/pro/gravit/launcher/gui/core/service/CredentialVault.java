package pro.gravit.launcher.gui.core.service;

import pro.gravit.launcher.runtime.client.DirBridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** Stores credentials encrypted with Windows DPAPI for the current user. */
public final class CredentialVault {
    private static final int MAX_CREDENTIAL_DATA_BYTES = 1024 * 1024;
    private static final long MAX_ENCRYPTED_FILE_BYTES = 2L * 1024 * 1024;
    private static final String PROTECT = "$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; $s=[Console]::In.ReadToEnd(); $b=[Text.Encoding]::UTF8.GetBytes($s); $e=[Security.Cryptography.ProtectedData]::Protect($b,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser); [Console]::Out.Write([Convert]::ToBase64String($e))";
    private static final String UNPROTECT = "$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; $s=[Console]::In.ReadToEnd(); $e=[Convert]::FromBase64String($s); $b=[Security.Cryptography.ProtectedData]::Unprotect($e,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser); [Console]::Out.Write([Convert]::ToBase64String($b))";
    private static final Path FILE = DirBridge.dir.resolve("saved-login.dpapi");

    private CredentialVault() { }

    public static boolean isSupported() {
        return System.getProperty("os.name", "").toLowerCase().contains("windows");
    }

    public static boolean hasCredentials() {
        return isSupported() && Files.isRegularFile(FILE);
    }

    public static Credentials load() throws IOException {
        if (!hasCredentials()) return null;
        if (Files.size(FILE) > MAX_ENCRYPTED_FILE_BYTES) {
            throw new IOException("Saved credential file exceeds the size limit");
        }
        byte[] encryptedData;
        try (var input = Files.newInputStream(FILE)) {
            encryptedData = input.readNBytes((int) MAX_ENCRYPTED_FILE_BYTES + 1);
        }
        if (encryptedData.length > MAX_ENCRYPTED_FILE_BYTES) {
            throw new IOException("Saved credential file exceeds the size limit");
        }
        String encoded = new String(encryptedData, StandardCharsets.US_ASCII).trim();
        String clear = runPowerShell(UNPROTECT, encoded);
        final String[] values;
        try {
            values = new String(Base64.getDecoder().decode(clear), StandardCharsets.UTF_8).split("\\n", 2);
        } catch (IllegalArgumentException malformedData) {
            throw new IOException("Saved credentials contain invalid encoded data", malformedData);
        }
        if (values.length != 2 || values[0].isBlank()) return null;
        return new Credentials(values[0], values[1]);
    }

    public static void save(String login, String password) throws IOException {
        if (!isSupported()) throw new IOException("Secure password storage is supported on Windows only");
        if (login == null || password == null) throw new IOException("Login and password must not be null");
        byte[] credentialData = (login + "\n" + password).getBytes(StandardCharsets.UTF_8);
        if (credentialData.length > MAX_CREDENTIAL_DATA_BYTES) {
            throw new IOException("Saved credentials exceed the size limit");
        }
        String payload = Base64.getEncoder().encodeToString(credentialData);
        String encrypted = runPowerShell(PROTECT, payload);
        Path parent = FILE.getParent();
        Files.createDirectories(parent);
        Path staged = Files.createTempFile(parent, "saved-login-", ".tmp");
        try {
            Files.writeString(staged, encrypted, StandardCharsets.US_ASCII);
            try {
                Files.move(staged, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    public static void clear() throws IOException {
        Files.deleteIfExists(FILE);
    }

    private static String runPowerShell(String script, String input) throws IOException {
        Process process = new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", script)
                .redirectErrorStream(true).start();
        CompletableFuture<byte[]> outputFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return process.getInputStream().readAllBytes();
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        try {
            try (var stdin = process.getOutputStream()) {
                stdin.write(input.getBytes(StandardCharsets.UTF_8));
            }
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("Windows credential encryption timed out");
            }
            String output = new String(outputFuture.get(1, TimeUnit.SECONDS), StandardCharsets.UTF_8).trim();
            if (process.exitValue() != 0 || output.isEmpty()) {
                throw new IOException("Windows credential encryption failed: " + output);
            }
            return output;
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while accessing Windows credential storage", e);
        } catch (ExecutionException | java.util.concurrent.TimeoutException e) {
            process.destroyForcibly();
            throw new IOException("Could not read Windows credential encryption output", e);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                try {
                    process.waitFor(1, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    public record Credentials(String login, String password) { }
}
