package com.enterprise.automation.repo;

import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WorkspaceRepository extends JpaRepository<Workspace, Long> {
    Optional<Workspace> findBySlug(String slug);
    Optional<Workspace> findByType(WorkspaceType type);
    List<Workspace> findByTypeOrderByNameAsc(WorkspaceType type);
    boolean existsBySlug(String slug);

    List<Workspace> findByAgentPool_IdOrderByNameAsc(Long agentPoolId);
}
