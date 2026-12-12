package com.enterprise.automation.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "definition_plans")
public class DefinitionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16)
    private String mode;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(nullable = false, length = 128)
    private String actor;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Uploaded file, or a snapshot document when this plan is a restore. */
    @Column(nullable = false, columnDefinition = "text")
    private String fileJson;

    private Long snapshotId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public String getFileJson() { return fileJson; }
    public void setFileJson(String fileJson) { this.fileJson = fileJson; }
    public Long getSnapshotId() { return snapshotId; }
    public void setSnapshotId(Long snapshotId) { this.snapshotId = snapshotId; }
}
