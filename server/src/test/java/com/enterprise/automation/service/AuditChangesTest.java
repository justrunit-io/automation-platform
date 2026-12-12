package com.enterprise.automation.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditChangesTest {

    @Test
    void between_sameValues_reportsNoFieldChanges() {
        Map<String, String> fields = Map.of("name", "nightly", "payload", "echo hi");
        assertThat(AuditChanges.between(fields, fields)).isEqualTo("no field changes");
    }

    @Test
    void between_blankAndEmpty_areTheSameValue() {
        Map<String, String> before = Map.of("description", "  ");
        Map<String, String> after = Map.of("description", "");
        assertThat(AuditChanges.between(before, after)).isEqualTo("no field changes");
    }

    @Test
    void between_changedPayload_showsOldAndNew() {
        Map<String, String> before = Map.of("payload", "echo a");
        Map<String, String> after = Map.of("payload", "echo a\necho b");
        assertThat(AuditChanges.between(before, after))
                .isEqualTo("payload: \"echo a\" -> \"echo a\\necho b\"");
    }

    @Test
    void snapshot_skipsBlankFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "nightly");
        fields.put("description", "  ");
        fields.put("payload", "echo hi");
        assertThat(AuditChanges.snapshot(fields)).isEqualTo("name: nightly\npayload: echo hi");
    }

    @Test
    void snapshot_clipsLongValue() {
        String snapshot = AuditChanges.snapshot(Map.of("payload", "x".repeat(500)));
        assertThat(snapshot).startsWith("payload: ");
        assertThat(snapshot).endsWith("…");
        assertThat(snapshot.length()).isLessThan(AuditChanges.VALUE_LIMIT + 20);
    }

    @Test
    void between_clipsTheWholeChangeText() {
        Map<String, String> before = new LinkedHashMap<>();
        Map<String, String> after = new LinkedHashMap<>();
        for (int i = 0; i < 40; i++) {
            before.put("field" + i, "a");
            after.put("field" + i, "b".repeat(300));
        }
        String diff = AuditChanges.between(before, after);
        assertThat(diff).hasSize(AuditChanges.TEXT_LIMIT);
        assertThat(diff).endsWith("…");
    }
}
