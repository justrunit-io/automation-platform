package com.enterprise.automation.repo;

import com.enterprise.automation.domain.Agent;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobExecution;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface JobExecutionRepository extends JpaRepository<JobExecution, Long> {
    List<JobExecution> findByStatusInOrderByQueuedAtAsc(Collection<ExecutionStatus> statuses);

    /**
     * One agent wins the queued row. A second claim updates zero rows and must try another execution.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update JobExecution e
               set e.status = :running,
                   e.agent = :agent,
                   e.startedAt = :startedAt
             where e.id = :id
               and e.status = :queued
            """)
    int claimIfQueued(@Param("id") Long id,
                      @Param("agent") Agent agent,
                      @Param("startedAt") Instant startedAt,
                      @Param("running") ExecutionStatus running,
                      @Param("queued") ExecutionStatus queued);

    long countByStatus(ExecutionStatus status);

    long countByJobIdAndStatusIn(Long jobId, Collection<ExecutionStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from JobExecution e where e.workspaceId = :workspaceId")
    int deleteByWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from JobExecution e
            where e.job.id in (select j.id from JobDefinition j where j.workspace.id = :workspaceId)
            """)
    int deleteByJobWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from JobExecution e where e.job.id = :jobId")
    int deleteByJobId(@Param("jobId") Long jobId);

    List<JobExecution> findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(Long workflowExecutionId);

    List<JobExecution> findAllByOrderByQueuedAtDesc(Pageable pageable);

    @Query("select e from JobExecution e order by e.queuedAt desc")
    List<JobExecution> findRecent(Pageable pageable);

    @Query("""
            select e from JobExecution e join e.job j
            where (:q is null or :q = ''
                or lower(j.name) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(e.triggerSource, '')) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(e.errorMessage, '')) like lower(concat('%', cast(:q as string), '%'))
                or cast(e.id as string) = :q)
              and (:status is null or e.status = :status)
              and (:adminAll = true or e.workspaceId in :workspaceIds)
              and (:filterWorkspaceId is null or e.workspaceId = :filterWorkspaceId)
            """)
    Page<JobExecution> search(@Param("q") String q,
                              @Param("status") ExecutionStatus status,
                              @Param("adminAll") boolean adminAll,
                              @Param("workspaceIds") Collection<Long> workspaceIds,
                              @Param("filterWorkspaceId") Long filterWorkspaceId,
                              Pageable pageable);

    @Query("""
            select e from JobExecution e
            where (:adminAll = true or e.workspaceId in :workspaceIds)
              and (:filterWorkspaceId is null or e.workspaceId = :filterWorkspaceId)
            order by e.queuedAt desc
            """)
    List<JobExecution> findRecentScoped(@Param("adminAll") boolean adminAll,
                                        @Param("workspaceIds") Collection<Long> workspaceIds,
                                        @Param("filterWorkspaceId") Long filterWorkspaceId,
                                        Pageable pageable);

    @Query("""
            select count(e) from JobExecution e
            where e.status = :status
              and (:adminAll = true or e.workspaceId in :workspaceIds)
              and (:filterWorkspaceId is null or e.workspaceId = :filterWorkspaceId)
            """)
    long countByStatusScoped(@Param("status") ExecutionStatus status,
                             @Param("adminAll") boolean adminAll,
                             @Param("workspaceIds") Collection<Long> workspaceIds,
                             @Param("filterWorkspaceId") Long filterWorkspaceId);

    long countByAgentIdAndStatusIn(Long agentId, Collection<ExecutionStatus> statuses);

    List<JobExecution> findByAgentIdAndStatusIn(Long agentId, Collection<ExecutionStatus> statuses);

    List<JobExecution> findByStatus(ExecutionStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update JobExecution e set e.agent = null where e.agent.id = :agentId")
    int clearAgentReference(@Param("agentId") Long agentId);
}
