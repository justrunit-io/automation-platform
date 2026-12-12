package com.enterprise.automation.repo;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface JobDefinitionRepository extends JpaRepository<JobDefinition, Long> {
    Optional<JobDefinition> findByName(String name);

    boolean existsByNameAndWorkspaceId(String name, Long workspaceId);

    Optional<JobDefinition> findByNameAndWorkspaceId(String name, Long workspaceId);

    List<JobDefinition> findByWorkspace_IdOrderByNameAsc(Long workspaceId);

    long countByWorkspaceIdIn(Collection<Long> workspaceIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from JobDefinition j where j.workspace.id = :workspaceId")
    int deleteByWorkspaceId(@Param("workspaceId") Long workspaceId);

    @Query("""
            select j from JobDefinition j
            where (:q is null or :q = ''
                or lower(j.name) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(j.description, '')) like lower(concat('%', cast(:q as string), '%'))
                or lower(coalesce(j.payload, '')) like lower(concat('%', cast(:q as string), '%')))
              and (:type is null or j.jobType = :type)
              and (:enabled is null or j.enabled = :enabled)
              and (:adminAll = true or j.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or j.workspace.id = :filterWorkspaceId)
            """)
    Page<JobDefinition> search(@Param("q") String q,
                                @Param("type") JobType type,
                                @Param("enabled") Boolean enabled,
                                @Param("adminAll") boolean adminAll,
                                @Param("workspaceIds") Collection<Long> workspaceIds,
                                @Param("filterWorkspaceId") Long filterWorkspaceId,
                                Pageable pageable);

    @Query("""
            select j from JobDefinition j
            where (:adminAll = true or j.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or j.workspace.id = :filterWorkspaceId)
            order by j.name
            """)
    List<JobDefinition> findAllScoped(@Param("adminAll") boolean adminAll,
                                      @Param("workspaceIds") Collection<Long> workspaceIds,
                                      @Param("filterWorkspaceId") Long filterWorkspaceId);

    @Query("""
            select count(j) from JobDefinition j
            where (:adminAll = true or j.workspace.id in :workspaceIds)
              and (:filterWorkspaceId is null or j.workspace.id = :filterWorkspaceId)
            """)
    long countScoped(@Param("adminAll") boolean adminAll,
                     @Param("workspaceIds") Collection<Long> workspaceIds,
                     @Param("filterWorkspaceId") Long filterWorkspaceId);
}
