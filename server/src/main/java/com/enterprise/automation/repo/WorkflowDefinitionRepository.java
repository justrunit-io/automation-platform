package com.enterprise.automation.repo;

import com.enterprise.automation.domain.WorkflowDefinition;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, Long> {
    Optional<WorkflowDefinition> findByName(String name);

    Optional<WorkflowDefinition> findByNameAndWorkspaceId(String name, Long workspaceId);

    List<WorkflowDefinition> findByWorkspace_IdOrderByNameAsc(Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from WorkflowStep s
            where s.workflow.id in (select w.id from WorkflowDefinition w where w.workspace.id = :workspaceId)
            """)
    int deleteStepsInWorkspace(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from WorkflowStep s
            where s.job.id in (select j.id from JobDefinition j where j.workspace.id = :workspaceId)
            """)
    int deleteStepsReferencingJobsInWorkspace(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from WorkflowDefinition w where w.workspace.id = :workspaceId")
    int deleteByWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from WorkflowStep s where s.job.id = :jobId")
    int deleteStepsByJobId(@Param("jobId") Long jobId);

    @Query("""
            select w from WorkflowDefinition w
            where (:q is null or :q = ''
                or lower(w.name) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(w.description, '')) like lower(concat('%', cast(:q as string), '%')))
              and (:enabled is null or w.enabled = :enabled)
              and (:adminAll = true or w.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or w.workspace.id = :filterWorkspaceId)
            """)
    Page<WorkflowDefinition> search(@Param("q") String q,
                                    @Param("enabled") Boolean enabled,
                                    @Param("adminAll") boolean adminAll,
                                    @Param("workspaceIds") Collection<Long> workspaceIds,
                                    @Param("filterWorkspaceId") Long filterWorkspaceId,
                                    Pageable pageable);

    @Query("""
            select w from WorkflowDefinition w
            where (:adminAll = true or w.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or w.workspace.id = :filterWorkspaceId)
            order by w.name
            """)
    List<WorkflowDefinition> findAllScoped(@Param("adminAll") boolean adminAll,
                                           @Param("workspaceIds") Collection<Long> workspaceIds,
                                           @Param("filterWorkspaceId") Long filterWorkspaceId);

    @Query("""
            select count(w) from WorkflowDefinition w
            where (:adminAll = true or w.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or w.workspace.id = :filterWorkspaceId)
            """)
    long countScoped(@Param("adminAll") boolean adminAll,
                     @Param("workspaceIds") Collection<Long> workspaceIds,
                     @Param("filterWorkspaceId") Long filterWorkspaceId);
}
