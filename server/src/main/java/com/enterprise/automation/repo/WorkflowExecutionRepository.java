package com.enterprise.automation.repo;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.WorkflowExecution;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface WorkflowExecutionRepository extends JpaRepository<WorkflowExecution, Long> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from WorkflowExecution e where e.workspaceId = :workspaceId")
    int deleteByWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from WorkflowExecution e
            where e.workflow.id in (select w.id from WorkflowDefinition w where w.workspace.id = :workspaceId)
            """)
    int deleteByWorkflowWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Modifying(flushAutomatically = true)
    @Query("delete from WorkflowExecution e where e.workflow.id = :workflowId")
    int deleteByWorkflowId(@Param("workflowId") Long workflowId);

    List<WorkflowExecution> findByStatusIn(Collection<ExecutionStatus> statuses);
    List<WorkflowExecution> findAllByOrderByStartedAtDesc(Pageable pageable);
    long countByStatus(ExecutionStatus status);

    @Query("""
            select e from WorkflowExecution e join e.workflow w
            where (:q is null or :q = ''
                or lower(w.name) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(e.triggerSource, '')) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(e.message, '')) like lower(concat('%', cast(:q as string), '%'))
                or cast(e.id as string) = :q)
              and (:status is null or e.status = :status)
              and (:adminAll = true or e.workspaceId in :workspaceIds)
              and (:filterWorkspaceId is null or e.workspaceId = :filterWorkspaceId)
            """)
    Page<WorkflowExecution> search(@Param("q") String q,
                                   @Param("status") ExecutionStatus status,
                                   @Param("adminAll") boolean adminAll,
                                   @Param("workspaceIds") Collection<Long> workspaceIds,
                                   @Param("filterWorkspaceId") Long filterWorkspaceId,
                                   Pageable pageable);

    @Query("""
            select e from WorkflowExecution e
            where (:adminAll = true or e.workspaceId in :workspaceIds)
              and (:filterWorkspaceId is null or e.workspaceId = :filterWorkspaceId)
            order by e.startedAt desc
            """)
    List<WorkflowExecution> findRecentScoped(@Param("adminAll") boolean adminAll,
                                             @Param("workspaceIds") Collection<Long> workspaceIds,
                                             @Param("filterWorkspaceId") Long filterWorkspaceId,
                                             Pageable pageable);
}
