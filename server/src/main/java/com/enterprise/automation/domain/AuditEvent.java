package com.enterprise.automation.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "audit_events", indexes = {
        // The audit page and the dashboard read newest first.
        @Index(name = "idx_audit_created", columnList = "createdAt")
})
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(length = 64)
    private String entityType;

    private Long entityId;

    @Column(length = 256)
    private String detail;

    /** Field snapshot or before/after lines. Null for run events and older rows. */
    @Column(name = "field_changes", length = 4000)
    private String changes;

    /** Workspace the definition belonged to. Null when the event is not workspace-scoped. */
    @Column(name = "workspace_id")
    private Long workspaceId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    private String actor = "system";

    public static AuditEvent of(String action, String entityType, Long entityId, String detail) {
        AuditEvent e = new AuditEvent();
        e.action = action;
        e.entityType = entityType;
        e.entityId = entityId;
        e.detail = detail;
        return e;
    }

    public Long getId() { return id; }
    public String getAction() { return action; }
    public String getEntityType() { return entityType; }
    public Long getEntityId() { return entityId; }
    public String getDetail() { return detail; }
    public String getChanges() { return changes; }
    public void setChanges(String changes) { this.changes = changes; }
    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }
    public Instant getCreatedAt() { return createdAt; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
}
