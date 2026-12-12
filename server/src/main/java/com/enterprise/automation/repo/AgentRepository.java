package com.enterprise.automation.repo;

import com.enterprise.automation.domain.Agent;
import com.enterprise.automation.domain.AgentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AgentRepository extends JpaRepository<Agent, Long> {
    Optional<Agent> findByName(String name);
    List<Agent> findByStatus(AgentStatus status);

    /** Serializes claims for one agent name so two pollers cannot both pass the capacity check. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Agent a where a.name = :name")
    Optional<Agent> lockByName(@Param("name") String name);
}
