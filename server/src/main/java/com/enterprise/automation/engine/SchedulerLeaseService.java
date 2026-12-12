package com.enterprise.automation.engine;

import com.enterprise.automation.domain.SchedulerLock;
import com.enterprise.automation.repo.SchedulerLockRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class SchedulerLeaseService {

    public static final String LOCK_NAME = "PRIMARY_SCHEDULER";

    private final SchedulerLockRepository repository;
    private final String nodeId;
    private final long leaseSeconds;

    public SchedulerLeaseService(SchedulerLockRepository repository,
                                 @Value("${automation.scheduler.lease-seconds:15}") long leaseSeconds) {
        this.repository = repository;
        this.leaseSeconds = leaseSeconds;
        this.nodeId = "node-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public String getNodeId() {
        return nodeId;
    }

    @Transactional
    public boolean tryAcquire() {
        Instant now = Instant.now();
        SchedulerLock lock = repository.findById(LOCK_NAME).orElseGet(() -> {
            SchedulerLock created = new SchedulerLock();
            created.setLockName(LOCK_NAME);
            return created;
        });
        boolean free = lock.getExpiresAt() == null || lock.getExpiresAt().isBefore(now)
                || nodeId.equals(lock.getOwner());
        if (!free) {
            return false;
        }
        lock.setOwner(nodeId);
        lock.setExpiresAt(now.plusSeconds(leaseSeconds));
        repository.save(lock);
        return true;
    }
}
