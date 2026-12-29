package pro.gravit.launcher.gui.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.application.Application;
import pro.gravit.launcher.runtime.LauncherEngine;
import pro.gravit.launcher.runtime.gui.RuntimeProvider;
import pro.gravit.launcher.runtime.utils.LauncherUpdater;
import pro.gravit.launcher.base.request.update.LauncherRequest;
import pro.gravit.utils.helper.IOHelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JOptionPane;
import java.util.concurrent.atomic.AtomicReference;

public class StdJavaRuntimeProvider implements RuntimeProvider {

    private static final Logger logger =
            LoggerFactory.getLogger(StdJavaRuntimeProvider.class);

    public static volatile Path updatePath;
    private static final AtomicReference<StdJavaRuntimeProvider> INSTANCE = new AtomicReference<>();

    public StdJavaRuntimeProvider() {
        INSTANCE.set(this);
    }

    public static StdJavaRuntimeProvider getInstance() {
        return INSTANCE.get();
    }

    public JavaFXApplication getApplication() {
        return JavaFXApplication.getInstance();
    }

    @Override
    public void run(String[] args) {
        logger.debug("Start JavaFX Application");
        if (isWindowsExecutableLauncher()) registerWindowsExecutableUpdateRestart();
        Application.launch(JavaFXApplication.class, args);
        logger.debug("Post Application.launch method invoked");
        if (updatePath != null) {
            LauncherUpdater.nothing();
            LauncherEngine.beforeExit(0);
            Path target = IOHelper.getCodeSource(LauncherUpdater.class).toAbsolutePath();
            Path updated = updatePath.toAbsolutePath();
            boolean replaced = false;
            Path staged = null;
            try {
                staged = Files.createTempFile(target.getParent(), "launcher-update-stage-", ".jar");
                Files.copy(updated, staged, StandardCopyOption.REPLACE_EXISTING);
                try {
                    Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException atomicMoveError) {
                    logger.warn("Atomic launcher replacement failed; retrying with regular replacement", atomicMoveError);
                    Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.deleteIfExists(updated);
                replaced = true;
                logger.info("Launcher update installed at {}", target);
            } catch (IOException e) {
                logger.error("Could not install launcher update; attempting to restart the existing launcher", e);
                try {
                    Files.deleteIfExists(updatePath);
                    if (staged != null) Files.deleteIfExists(staged);
                } catch (IOException cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            restartLauncher(target, args);
            if (!replaced) logger.warn("Launcher restarted without applying the downloaded update");
        }

    }

    private boolean isWindowsExecutableLauncher() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("windows")
                && !LauncherRequest.JAR_BINARY;
    }

    /**
     * LauncherBackendImpl currently relaunches updates through `java -jar`, which cannot run
     * the native Windows launcher executable. A detached helper waits for this JVM to exit,
     * installs the staged binary, then starts the replacement executable.
     */
    private void registerWindowsExecutableUpdateRestart() {
        final Path target;
        try {
            target = LauncherUpdater.getLauncherPath().toAbsolutePath();
        } catch (Throwable error) {
            logger.error("Could not determine native launcher path for restart helper", error);
            return;
        }
        long sessionStartedAt = System.currentTimeMillis();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                Path script = Files.createTempFile(Path.of(System.getProperty("java.io.tmpdir")),
                        "launcher-exe-restart-", ".ps1");
                String scriptBody = """
                        param([int]$ParentId,[string]$Target64,[long]$StartedAt)
                        $ErrorActionPreference = 'Stop'
                        $log = Join-Path $env:USERPROFILE 'LauncherRuntime-restart.log'
                        function Write-Log([string]$message) { Add-Content -LiteralPath $log -Value ((Get-Date -Format o) + ' ' + $message) }
                        try {
                            try { Wait-Process -Id $ParentId -ErrorAction Stop } catch { }
                            $target = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($Target64))
                            $started = [DateTimeOffset]::FromUnixTimeMilliseconds($StartedAt).UtcDateTime.AddSeconds(-5)
                            $update = Get-ChildItem -LiteralPath $env:TEMP -Filter 'launcher-update-*.jar' -File -ErrorAction SilentlyContinue |
                                Where-Object { $_.CreationTimeUtc -ge $started } |
                                Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
                            if ($null -eq $update) { exit 0 }
                            $staged = $target + '.restart-stage'
                            Copy-Item -LiteralPath $update.FullName -Destination $staged -Force
                            Move-Item -LiteralPath $staged -Destination $target -Force
                            Remove-Item -LiteralPath $update.FullName -Force -ErrorAction SilentlyContinue
                            Write-Log ('Installed updated launcher: ' + $target)
                            Start-Process -FilePath $target
                        } catch {
                            Write-Log ('Launcher restart/update failed: ' + $_.Exception.ToString())
                        } finally {
                            Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
                        }
                        """;
                Files.writeString(script, scriptBody, StandardCharsets.US_ASCII);
                String target64 = Base64.getEncoder().encodeToString(target.toString().getBytes(StandardCharsets.UTF_8));
                new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
                        "-ExecutionPolicy", "Bypass", "-File", script.toString(),
                        Long.toString(ProcessHandle.current().pid()), target64, Long.toString(sessionStartedAt))
                        .redirectErrorStream(true)
                        .start();
                logger.info("Registered detached updater for native launcher {}", target);
            } catch (Exception error) {
                logger.error("Could not start detached native launcher update helper", error);
            }
        }, "launcher-native-exe-update-restart"));
    }

    private void restartLauncher(Path target, String[] applicationArgs) {
        List<String> command = new ArrayList<>();
        command.add(IOHelper.resolveJavaBin(null).toString());
        command.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());
        command.add("-jar");
        command.add(target.toString());
        if (applicationArgs != null) java.util.Collections.addAll(command, applicationArgs);

        Path restartLog = Path.of(System.getProperty("user.home", ".")).toAbsolutePath().normalize()
                .resolve("LauncherRuntime-restart.log");
        try {
            Files.createDirectories(restartLog.getParent());
            Process child = new ProcessBuilder(command)
                    .directory(Path.of(System.getProperty("user.dir", ".")).toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(restartLog.toFile()))
                    .start();
            logger.info("Restarted launcher process pid={} target={} log={}", child.pid(), target, restartLog);
            if (!child.waitFor(4, java.util.concurrent.TimeUnit.SECONDS) && child.isAlive()) return;
            if (child.isAlive()) return;
            String message = "The updated launcher process exited immediately (code " + child.exitValue()
                    + "). See " + restartLog;
            logger.error(message);
            JOptionPane.showMessageDialog(null, message, "Launcher restart failed", JOptionPane.ERROR_MESSAGE);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            logger.warn("Interrupted while waiting for the restarted launcher", interrupted);
        } catch (Exception e) {
            logger.error("Failed to start the updated launcher", e);
            JOptionPane.showMessageDialog(null,
                    "Could not restart the launcher: " + e.getMessage(),
                    "Launcher restart failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    @Override
    public void preLoad() {
    }

    public void registerPrivateCommands() {
        JavaFXApplication application = JavaFXApplication.getInstance();
        if (application != null) {
            application.registerPrivateCommands();
        }
    }

    @Override
    public void init(boolean clientInstance) {
    }
}