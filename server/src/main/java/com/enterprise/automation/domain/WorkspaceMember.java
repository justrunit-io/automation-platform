package com.enterprise.automation.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

@Entity
@Table(name = "workspace_members",
        uniqueConstraints = @UniqueConstraint(name = "uk_workspace_username",
                columnNames = {"workspace_id", "username"}),
        indexes = {
                @Index(name = "idx_ws_member_user", columnList = "username")
        })
public class WorkspaceMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.EAGER)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    /** Principal name (local username or OIDC name). */
    @NotBlank
    @Column(nullable = false, length = 128)
    private String username;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkspaceMemberRole memberRole = WorkspaceMemberRole.MEMBER;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Workspace getWorkspace() { return workspace; }
    public void setWorkspace(Workspace workspace) { this.workspace = workspace; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public WorkspaceMemberRole getMemberRole() { return memberRole; }
    public void setMemberRole(WorkspaceMemberRole memberRole) { this.memberRole = memberRole; }
    public Instant getCreatedAt() { return createdAt; }
}
