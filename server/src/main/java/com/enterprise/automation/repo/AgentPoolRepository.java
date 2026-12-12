package com.enterprise.automation.repo;

import com.enterprise.automation.domain.AgentPool;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentPoolRepository extends JpaRepository<AgentPool, Long> {
    Optional<AgentPool> findByNameIgnoreCase(String name);

    List<AgentPool> findAllByOrderByNameAsc();
}
