package com.enterprise.automation.repo;

import com.enterprise.automation.domain.SchedulerLock;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SchedulerLockRepository extends JpaRepository<SchedulerLock, String> {
}
