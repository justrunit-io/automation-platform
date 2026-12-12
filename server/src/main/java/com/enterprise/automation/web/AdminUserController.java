package com.enterprise.automation.web;

import com.enterprise.automation.domain.AppUser;
import com.enterprise.automation.domain.Role;
import com.enterprise.automation.service.UserAdminService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Controller
@RequestMapping("/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final UserAdminService userAdminService;

    public AdminUserController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "20") int size,
                       @RequestParam(required = false) String q,
                       @RequestParam(required = false) String enabled,
                       Model model) {
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        Page<AppUser> result = userAdminService.search(
                q, enabledFilter,
                PageSupport.pageable(page, size, Sort.by("username")));
        model.addAttribute("pageTitle", "User management");
        model.addAttribute("activeNav", "users");
        model.addAttribute("users", result.getContent());
        model.addAttribute("allRoles", Role.values());
        model.addAttribute("enabledFilter", enabled == null ? "" : enabled);
        Map<String, String> extra = new LinkedHashMap<>();
        if (enabledFilter != null) {
            extra.put("enabled", String.valueOf(enabledFilter));
        }
        PageSupport.addPaging(model, result, q, extra);
        return "admin/users";
    }

    @PostMapping
    public String create(@RequestParam String username,
                         @RequestParam String password,
                         @RequestParam(required = false) String[] roles,
                         @RequestParam(value = "enabled", required = false) String enabledParam,
                         RedirectAttributes ra) {
        boolean enabled = enabledParam != null;
        Set<Role> roleSet = UserAdminService.parseRoles(roles);
        userAdminService.create(username, password, roleSet, enabled);
        ra.addFlashAttribute("message", "User created: " + username);
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable Long id,
                         @RequestParam(required = false) String[] roles,
                         @RequestParam(value = "enabled", required = false) String enabledParam,
                         @RequestParam(required = false) String newPassword,
                         RedirectAttributes ra) {
        boolean enabled = enabledParam != null;
        Set<Role> roleSet = UserAdminService.parseRoles(roles);
        userAdminService.update(id, roleSet, enabled, newPassword);
        ra.addFlashAttribute("message", "User updated");
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        AppUser user = userAdminService.get(id);
        userAdminService.delete(id);
        ra.addFlashAttribute("message", "User deleted: " + user.getUsername());
        return "redirect:/admin/users";
    }
}
