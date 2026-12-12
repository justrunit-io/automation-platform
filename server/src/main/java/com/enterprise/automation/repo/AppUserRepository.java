package com.enterprise.automation.repo;

import com.enterprise.automation.domain.AppUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByUsername(String username);
    boolean existsByUsername(String username);

    @Query("""
            select u from AppUser u
            where (:q is null or :q = ''
                or lower(u.username) like lower(concat('%', cast(:q as string), '%')))
              and (:enabled is null or u.enabled = :enabled)
            """)
    Page<AppUser> search(@Param("q") String q,
                         @Param("enabled") Boolean enabled,
                         Pageable pageable);
}
