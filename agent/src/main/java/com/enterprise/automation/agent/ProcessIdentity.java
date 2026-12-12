package com.enterprise.automation.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Unix user of this process. A root agent can run a destructive shell command,
 * so command execution is allowed only after the user id is confirmed non-zero.
 */
final class ProcessIdentity {

    static final String COMMAND_REFUSED =
            "COMMAND refused: this agent must run as an unprivileged user, not root.";

    enum Privilege {
        UNPRIVILEGED,
        ROOT,
        UNKNOWN
    }

    private ProcessIdentity() {}

    static Privilege detect() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return Privilege.UNPRIVILEGED;
        }
        try {
            Privilege fromProc = fromStatus(Files.readString(Path.of("/proc/self/status")));
            if (fromProc != Privilege.UNKNOWN) {
                return fromProc;
            }
        } catch (IOException ignored) {
            // Fall through to id(1). Some locked-down hosts do not mount /proc.
        }
        return fromIdCommand();
    }

    static Privilege fromStatus(String status) {
        if (status == null || status.isBlank()) {
            return Privilege.UNKNOWN;
        }
        for (String line : status.split("\\R")) {
            if (!line.startsWith("Uid:")) {
                continue;
            }
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 2) {
                return Privilege.UNKNOWN;
            }
            try {
                return Integer.parseInt(parts[1]) == 0 ? Privilege.ROOT : Privilege.UNPRIVILEGED;
            } catch (NumberFormatException ex) {
                return Privilege.UNKNOWN;
            }
        }
        return Privilege.UNKNOWN;
    }

    private static Privilege fromIdCommand() {
        try {
            Process process = new ProcessBuilder("id", "-u").redirectErrorStream(true).start();
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Privilege.UNKNOWN;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return Integer.parseInt(output) == 0 ? Privilege.ROOT : Privilege.UNPRIVILEGED;
        } catch (Exception ex) {
            return Privilege.UNKNOWN;
        }
    }
}
