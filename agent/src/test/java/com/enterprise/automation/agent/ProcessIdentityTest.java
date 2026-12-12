package com.enterprise.automation.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProcessIdentityTest {

    @Test
    void statusLine_rootUid_isRoot() {
        assertEquals(ProcessIdentity.Privilege.ROOT,
                ProcessIdentity.fromStatus("Name:\tagent\nUid:\t0\t0\t0\t0\n"));
    }

    @Test
    void statusLine_appUid_isUnprivileged() {
        assertEquals(ProcessIdentity.Privilege.UNPRIVILEGED,
                ProcessIdentity.fromStatus("Uid:\t100\t100\t100\t100\n"));
    }

    @Test
    void statusLine_missingUid_isUnknown() {
        assertEquals(ProcessIdentity.Privilege.UNKNOWN, ProcessIdentity.fromStatus("Name:\tagent\n"));
        assertEquals(ProcessIdentity.Privilege.UNKNOWN, ProcessIdentity.fromStatus(null));
    }
}
