package com.enterprise.automation.repo;

import com.enterprise.automation.domain.WorkspaceMember;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WorkspaceMemberRepository extends JpaRepository<WorkspaceMember, Long> {
    Optional<WorkspaceMember> findByWorkspaceIdAndUsername(Long workspaceId, String username);

    List<WorkspaceMember> findByUsernameOrderByWorkspace_NameAsc(String username);

    List<WorkspaceMember> findByWorkspaceIdOrderByUsernameAsc(Long workspaceId);

    @Query("select m.workspace.id from WorkspaceMember m where m.username = :username")
    List<Long> findWorkspaceIdsByUsername(@Param("username") String username);

    @Query("""
            select m.workspace.id from WorkspaceMember m
            where m.username = :username
              and m.memberRole in :roles
            """)
    List<Long> findWorkspaceIdsByUsernameAndRoles(@Param("username") String username,
                                                   @Param("roles") Collection<WorkspaceMemberRole> roles);

    boolean existsByWorkspaceIdAndUsername(Long workspaceId, String username);

    void deleteByWorkspaceIdAndUsername(Long workspaceId, String username);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from WorkspaceMember m where m.workspace.id = :workspaceId")
    int deleteByWorkspaceId(@Param("workspaceId") Long workspaceId);
}
