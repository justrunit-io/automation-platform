package com.enterprise.automation.engine;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class SchedulerLeaseServiceTest {

    @Autowired
    SchedulerLeaseService leaseService;

    @Test
    void sameNodeCanRenewLease() {
        assertThat(leaseService.tryAcquire()).isTrue();
        assertThat(leaseService.tryAcquire()).isTrue();
        assertThat(leaseService.getNodeId()).startsWith("node-");
    }
}
