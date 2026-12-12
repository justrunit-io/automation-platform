package com.enterprise.automation.engine;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runs a COMMAND job payload as a real OS process.
 * <p>
 * Payload is executed via the platform shell ({@code /bin/sh -c} on Unix,
 * {@code cmd.exe /c} on Windows). Timeout is enforced; stdout/stderr are merged.
 * Optional {@link Process} callback supports cancel/kill registration.
 */
public final class CommandRunner {

    private static final int MAX_OUTPUT_BYTES = 64_000;

    private CommandRunner() {}

    public static Result run(String payload, int timeoutSeconds) throws Exception {
        return run(payload, timeoutSeconds, null);
    }

    public static Result run(String payload, int timeoutSeconds, Consumer<Process> onStart) throws Exception {
        String command = payload == null ? "" : payload.trim();
        if (command.isEmpty()) {
            return Result.fail("COMMAND job requires a non-empty payload (shell command text)");
        }
        List<String> argv = shellCommand(command);
        ProcessBuilder pb = new ProcessBuilder(argv);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        if (onStart != null) {
            onStart.accept(process);
        }
        try {
            int timeout = Math.max(1, timeoutSeconds);
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readNBytes(MAX_OUTPUT_BYTES), StandardCharsets.UTF_8);
            }
            if (!finished) {
                process.destroyForcibly();
                return Result.fail("COMMAND timed out after " + timeout + "s\n" + output);
            }
            int code = process.exitValue();
            String log = "argv=" + argv + "\nexitCode=" + code + "\n" + output;
            if (code == 0) {
                return Result.ok(log);
            }
            // Destroyed by cancel often yields non-zero / signal exit
            if (!process.isAlive() && wasLikelyKilled(code)) {
                return Result.fail("COMMAND cancelled/killed\n" + log);
            }
            return Result.fail(log);
        } finally {
            // no-op; registry clear is caller's responsibility
        }
    }

    private static boolean wasLikelyKilled(int code) {
        // 128+SIGTERM(15)=143, SIGKILL(9)=137 on Unix; Windows varies
        return code == 137 || code == 143 || code == 1;
    }

    static List<String> shellCommand(String command) {
        List<String> argv = new ArrayList<>(3);
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            argv.add("cmd.exe");
            argv.add("/c");
            argv.add(command);
        } else {
            argv.add("/bin/sh");
            argv.add("-c");
            argv.add(command);
        }
        return argv;
    }

    public record Result(boolean success, String log, String error) {
        public static Result ok(String log) {
            return new Result(true, log, null);
        }

        public static Result fail(String error) {
            return new Result(false, null, error);
        }
    }
}
