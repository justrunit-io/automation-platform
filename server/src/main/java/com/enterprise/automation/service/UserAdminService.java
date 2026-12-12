package com.enterprise.automation.service;

import com.enterprise.automation.domain.AppUser;
import com.enterprise.automation.domain.Role;
import com.enterprise.automation.repo.AppUserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class UserAdminService {

    private final AppUserRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final WorkspaceService workspaceService;

    public UserAdminService(AppUserRepository repository,
                            PasswordEncoder passwordEncoder,
                            AuditService auditService,
                            WorkspaceService workspaceService) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.workspaceService = workspaceService;
    }

    @Transactional(readOnly = true)
    public List<AppUser> findAll() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public Page<AppUser> search(String q, Boolean enabled, Pageable pageable) {
        String query = StringUtils.hasText(q) ? q.trim() : null;
        return repository.search(query, enabled, pageable);
    }

    @Transactional(readOnly = true)
    public AppUser get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    @Transactional
    public AppUser create(String username, String rawPassword, Set<Role> roles, boolean enabled) {
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username required");
        }
        if (rawPassword == null || rawPassword.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters");
        }
        if (repository.existsByUsername(username.trim())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");
        }
        AppUser user = new AppUser();
        user.setUsername(username.trim());
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setEnabled(enabled);
        user.setRoles(normalizeRoles(roles));
        AppUser saved = repository.save(user);
        workspaceService.ensurePersonalWorkspace(saved.getUsername());
        auditService.record("CREATE", "AppUser", saved.getId(), saved.getUsername());
        return saved;
    }

    @Transactional
    public AppUser update(Long id, Set<Role> roles, boolean enabled, String newPasswordOrBlank) {
        AppUser user = get(id);
        user.setEnabled(enabled);
        user.setRoles(normalizeRoles(roles));
        if (newPasswordOrBlank != null && !newPasswordOrBlank.isBlank()) {
            if (newPasswordOrBlank.length() < 6) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters");
            }
            user.setPasswordHash(passwordEncoder.encode(newPasswordOrBlank));
        }
        auditService.record("UPDATE", "AppUser", id, user.getUsername());
        return user;
    }

    @Transactional
    public void delete(Long id) {
        AppUser user = get(id);
        if ("admin".equalsIgnoreCase(user.getUsername())) {
            long admins = repository.findAll().stream()
                    .filter(u -> u.getRoles().contains(Role.ADMIN) && u.isEnabled())
                    .count();
            if (admins <= 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot delete the last enabled admin user");
            }
        }
        repository.delete(user);
        auditService.record("DELETE", "AppUser", id, user.getUsername());
    }

    public static Set<Role> parseRoles(String... roleNames) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        if (roleNames == null) {
            return roles;
        }
        for (String name : roleNames) {
            if (name == null || name.isBlank()) {
                continue;
            }
            roles.add(Role.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        }
        return normalizeRoles(roles);
    }

    private static Set<Role> normalizeRoles(Set<Role> roles) {
        Set<Role> out = EnumSet.noneOf(Role.class);
        if (roles != null) {
            out.addAll(roles);
        }
        if (out.isEmpty()) {
            out.add(Role.VIEWER);
        }
        if (out.contains(Role.ADMIN)) {
            out.add(Role.OPERATOR);
            out.add(Role.VIEWER);
        } else if (out.contains(Role.OPERATOR)) {
            out.add(Role.VIEWER);
        }
        return out;
    }
}
