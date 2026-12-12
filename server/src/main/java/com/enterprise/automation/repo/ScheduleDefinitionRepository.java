package com.enterprise.automation.repo;

import com.enterprise.automation.domain.ScheduleDefinition;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ScheduleDefinitionRepository extends JpaRepository<ScheduleDefinition, Long> {
    List<ScheduleDefinition> findByEnabledTrue();

    boolean existsByNameAndWorkspaceId(String name, Long workspaceId);

    Optional<ScheduleDefinition> findByNameAndWorkspaceId(String name, Long workspaceId);

    List<ScheduleDefinition> findByWorkspace_IdOrderByNameAsc(Long workspaceId);

    List<ScheduleDefinition> findByWorkflow_Id(Long workflowId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ScheduleDefinition s where s.workspace.id = :workspaceId")
    int deleteByWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from ScheduleDefinition s
            where s.job.id in (select j.id from JobDefinition j where j.workspace.id = :workspaceId)
            """)
    int deleteReferencingJobsInWorkspace(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from ScheduleDefinition s
            where s.workflow.id in (select w.id from WorkflowDefinition w where w.workspace.id = :workspaceId)
            """)
    int deleteReferencingWorkflowsInWorkspace(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ScheduleDefinition s where s.job.id = :jobId")
    int deleteByJobId(@Param("jobId") Long jobId);

    @Query("""
            select s from ScheduleDefinition s
            where (:q is null or :q = ''
                or lower(s.name) like lower(concat('%', cast(:q as string), '%'))
                or lower(s.cronExpression) like lower(concat('%', cast(:q as string), '%')))
              and (:enabled is null or s.enabled = :enabled)
              and (:adminAll = true or s.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or s.workspace.id = :filterWorkspaceId)
            """)
    Page<ScheduleDefinition> search(@Param("q") String q,
                                    @Param("enabled") Boolean enabled,
                                    @Param("adminAll") boolean adminAll,
                                    @Param("workspaceIds") Collection<Long> workspaceIds,
                                    @Param("filterWorkspaceId") Long filterWorkspaceId,
                                    Pageable pageable);

    @Query("""
            select s from ScheduleDefinition s
            where (:adminAll = true or s.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or s.workspace.id = :filterWorkspaceId)
            order by s.name
            """)
    List<ScheduleDefinition> findAllScoped(@Param("adminAll") boolean adminAll,
                                           @Param("workspaceIds") Collection<Long> workspaceIds,
                                           @Param("filterWorkspaceId") Long filterWorkspaceId);
}
