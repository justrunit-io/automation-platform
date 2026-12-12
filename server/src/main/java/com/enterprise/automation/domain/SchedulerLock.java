package com.enterprise.automation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Single-row lease so only one app node runs the scheduler tick in HA. */
@Entity
@Table(name = "scheduler_locks")
public class SchedulerLock {

    @Id
    @Column(length = 64)
    private String lockName;

    @Column(length = 128)
    private String owner;

    private Instant expiresAt;

    public String getLockName() { return lockName; }
    public void setLockName(String lockName) { this.lockName = lockName; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
