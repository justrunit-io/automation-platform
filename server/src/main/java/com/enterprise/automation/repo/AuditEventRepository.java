package com.enterprise.automation.repo;

import com.enterprise.automation.domain.AuditEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long>, JpaSpecificationExecutor<AuditEvent> {
    List<AuditEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);

    List<AuditEvent> findByEntityTypeAndEntityIdOrderByIdDesc(String entityType, Long entityId);

    @Query("""
            select distinct a.entityType from AuditEvent a
            where a.entityType is not null and a.entityType <> ''
            order by a.entityType
            """)
    List<String> findDistinctEntityTypes();

    @Query("""
            select distinct a.actor from AuditEvent a
            where a.actor is not null and a.actor <> ''
            order by a.actor
            """)
    List<String> findDistinctActors();
}
