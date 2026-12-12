package com.enterprise.automation.repo;

import com.enterprise.automation.domain.DefinitionSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DefinitionSnapshotRepository extends JpaRepository<DefinitionSnapshot, Long> {
    List<DefinitionSnapshot> findTop20ByOrderByCreatedAtDesc();
}
