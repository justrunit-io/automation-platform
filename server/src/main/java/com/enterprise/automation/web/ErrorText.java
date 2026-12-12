package com.enterprise.automation.web;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.regex.Pattern;

/**
 * Removes passwords, tokens, and other credentials from text shown on the error page.
 */
public final class ErrorText {

    static final int MAX_DETAIL = 2_000;
    static final int MAX_TRACE_LINES = 40;

    private static final Pattern ASSIGNED_SECRET = Pattern.compile(
            "(?i)\\b(password|passwd|pwd|secret|client_secret|api[_-]?key|access[_-]?token|refresh[_-]?token|id[_-]?token|authorization|credentials?|token)\\b"
                    + "(\\s*[:=]\\s*)(\"[^\"]*\"|'[^']*'|\\S+)");
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(\"(?:password|passwd|pwd|secret|client_secret|api[_-]?key|access[_-]?token|refresh[_-]?token|id[_-]?token|authorization|credentials?|token)\"\\s*:\\s*)\"[^\"]*\"");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern USERINFO = Pattern.compile("(://[^\\s/@:]{1,80}):([^\\s/@]{1,200})@");

    private ErrorText() {}

    public static String redact(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = USERINFO.matcher(raw).replaceAll("$1:[redacted]@");
        cleaned = BEARER.matcher(cleaned).replaceAll("Bearer [redacted]");
        cleaned = JSON_SECRET.matcher(cleaned).replaceAll("$1\"[redacted]\"");
        cleaned = ASSIGNED_SECRET.matcher(cleaned).replaceAll("$1$2[redacted]");
        if (cleaned.length() > MAX_DETAIL) {
            return cleaned.substring(0, MAX_DETAIL) + "…";
        }
        return cleaned;
    }

    public static String detail(String raw) {
        String cleaned = redact(raw);
        return cleaned.isEmpty() ? "No further detail was recorded." : cleaned;
    }

    public static String trace(Throwable error) {
        StringWriter buffer = new StringWriter();
        error.printStackTrace(new PrintWriter(buffer));
        String[] lines = buffer.toString().split("\\R");
        StringBuilder out = new StringBuilder();
        int limit = Math.min(lines.length, MAX_TRACE_LINES);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(redact(lines[i]));
        }
        if (lines.length > limit) {
            out.append("\n…");
        }
        return out.toString();
    }
}
