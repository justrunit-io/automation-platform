package com.enterprise.automation.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

@Entity
@Table(name = "workspaces", indexes = {
        @Index(name = "idx_workspace_slug", columnList = "slug", unique = true)
})
public class Workspace {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Column(nullable = false, length = 128)
    private String name;

    @NotBlank
    @Column(nullable = false, unique = true, length = 128)
    private String slug;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkspaceType type = WorkspaceType.GROUP;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** When set, jobs in this workspace with no preferred agent run only on these agents. */
    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "agent_pool_id")
    private AgentPool agentPool;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public WorkspaceType getType() { return type; }
    public void setType(WorkspaceType type) { this.type = type; }
    public Instant getCreatedAt() { return createdAt; }
    public AgentPool getAgentPool() { return agentPool; }
    public void setAgentPool(AgentPool agentPool) { this.agentPool = agentPool; }
}
