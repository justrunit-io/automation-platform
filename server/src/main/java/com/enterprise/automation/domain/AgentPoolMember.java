package com.enterprise.automation.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;

import java.time.Instant;

@Entity
@Table(name = "agent_pool_members",
        uniqueConstraints = @UniqueConstraint(name = "uk_pool_agent_name", columnNames = {"pool_id", "agent_name"}),
        indexes = @Index(name = "idx_pool_member_agent", columnList = "agent_name"))
public class AgentPoolMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "pool_id", nullable = false)
    private AgentPool pool;

    @NotBlank
    @Column(name = "agent_name", nullable = false, length = 128)
    private String agentName;

    @Column(nullable = false, updatable = false)
    private Instant addedAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public AgentPool getPool() { return pool; }
    public void setPool(AgentPool pool) { this.pool = pool; }
    public String getAgentName() { return agentName; }
    public void setAgentName(String agentName) { this.agentName = agentName; }
    public Instant getAddedAt() { return addedAt; }
}
