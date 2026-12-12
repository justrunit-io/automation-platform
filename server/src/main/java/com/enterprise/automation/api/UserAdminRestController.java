package com.enterprise.automation.api;

import com.enterprise.automation.domain.AppUser;
import com.enterprise.automation.domain.Role;
import com.enterprise.automation.dto.PageResponse;
import com.enterprise.automation.service.UserAdminService;
import com.enterprise.automation.web.PageSupport;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class UserAdminRestController {

    private final UserAdminService userAdminService;

    public UserAdminRestController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @GetMapping
    public PageResponse<Map<String, Object>> list(@RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size,
                                                  @RequestParam(required = false) String q,
                                                  @RequestParam(required = false) String enabled) {
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        return PageResponse.of(userAdminService.search(
                        q, enabledFilter,
                        PageSupport.pageable(page, size, Sort.by("username")))
                .map(this::toDto));
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        String username = String.valueOf(body.get("username"));
        String password = String.valueOf(body.get("password"));
        boolean enabled = body.get("enabled") == null || Boolean.parseBoolean(String.valueOf(body.get("enabled")));
        Set<Role> roles = parseRoles(body.get("roles"));
        return toDto(userAdminService.create(username, password, roles, enabled));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        boolean enabled = body.get("enabled") == null || Boolean.parseBoolean(String.valueOf(body.get("enabled")));
        Set<Role> roles = parseRoles(body.get("roles"));
        String password = body.get("password") == null ? null : String.valueOf(body.get("password"));
        if (password != null && (password.isBlank() || "null".equals(password))) {
            password = null;
        }
        return toDto(userAdminService.update(id, roles, enabled, password));
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id) {
        userAdminService.delete(id);
        return Map.of("status", "deleted");
    }

    private Map<String, Object> toDto(AppUser u) {
        return Map.of(
                "id", u.getId(),
                "username", u.getUsername(),
                "enabled", u.isEnabled(),
                "roles", u.getRoles().stream().map(Enum::name).sorted().toList(),
                "createdAt", u.getCreatedAt().toString()
        );
    }

    @SuppressWarnings("unchecked")
    private Set<Role> parseRoles(Object rolesObj) {
        if (rolesObj instanceof List<?> list) {
            String[] names = list.stream().map(String::valueOf).toArray(String[]::new);
            return UserAdminService.parseRoles(names);
        }
        if (rolesObj instanceof String s) {
            return UserAdminService.parseRoles(s.split(","));
        }
        return UserAdminService.parseRoles("VIEWER");
    }
}
