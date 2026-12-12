package com.enterprise.automation.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorTextTest {

    @Test
    void redact_assignedSecretOrBearerOrUserInfo_replacesTheValue() {
        String raw = "connect password=s3cret-value Authorization: Bearer abcdefghijklmnop "
                + "url=https://user:hunter2@db.example/app "
                + "body {\"token\":\"jwt-value\"}";

        String cleaned = ErrorText.redact(raw);

        assertThat(cleaned).doesNotContain("s3cret-value");
        assertThat(cleaned).doesNotContain("abcdefghijklmnop");
        assertThat(cleaned).doesNotContain("hunter2");
        assertThat(cleaned).doesNotContain("jwt-value");
        assertThat(cleaned).contains("password=[redacted]");
        assertThat(cleaned).contains("[redacted]");
        assertThat(cleaned).contains(":[redacted]@");
        assertThat(cleaned).contains("\"token\":\"[redacted]\"");
    }

    @Test
    void detail_blankMessage_saysNothingFurtherWasRecorded() {
        assertThat(ErrorText.detail("  ")).isEqualTo("No further detail was recorded.");
    }

    @Test
    void trace_longStack_keepsTheMessageAndStopsAfterTheCap() {
        Throwable error = new IllegalStateException("password=s3cret-value");

        String trace = ErrorText.trace(error);

        assertThat(trace).contains("IllegalStateException");
        assertThat(trace).contains("password=[redacted]");
        assertThat(trace).doesNotContain("s3cret-value");
        assertThat(trace.lines().count()).isLessThanOrEqualTo(ErrorText.MAX_TRACE_LINES + 1);
    }
}
