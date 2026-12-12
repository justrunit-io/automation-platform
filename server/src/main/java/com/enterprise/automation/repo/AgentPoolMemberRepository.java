package com.enterprise.automation.repo;

import com.enterprise.automation.domain.AgentPoolMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AgentPoolMemberRepository extends JpaRepository<AgentPoolMember, Long> {
    List<AgentPoolMember> findByPoolIdOrderByAgentNameAsc(Long poolId);

    boolean existsByPoolIdAndAgentName(Long poolId, String agentName);

    Optional<AgentPoolMember> findByPoolIdAndAgentName(Long poolId, String agentName);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from AgentPoolMember m where m.pool.id = :poolId")
    int deleteByPoolId(@Param("poolId") Long poolId);
}
