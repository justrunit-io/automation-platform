package com.enterprise.automation.web;

import com.enterprise.automation.domain.AgentPool;
import com.enterprise.automation.service.AgentPoolService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/agent-pools")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAgentPoolController {

    private final AgentPoolService agentPoolService;

    public AdminAgentPoolController(AgentPoolService agentPoolService) {
        this.agentPoolService = agentPoolService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("pageTitle", "Agent pools");
        model.addAttribute("activeNav", "agent-pools");
        model.addAttribute("pools", agentPoolService.list());
        return "admin/agent-pools";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        AgentPool pool = agentPoolService.get(id);
        model.addAttribute("pageTitle", "Agent pool · " + pool.getName());
        model.addAttribute("activeNav", "agent-pools");
        model.addAttribute("pool", pool);
        model.addAttribute("members", agentPoolService.members(id));
        model.addAttribute("workspaces", agentPoolService.workspacesUsing(id));
        return "admin/agent-pool-detail";
    }

    @PostMapping
    public String create(@RequestParam String name,
                         @RequestParam(required = false) String description,
                         RedirectAttributes ra) {
        AgentPool pool = agentPoolService.create(name, description);
        ra.addFlashAttribute("message", "Agent pool created: " + pool.getName());
        return "redirect:/admin/agent-pools/" + pool.getId();
    }

    @PostMapping("/{id}/members")
    public String addMember(@PathVariable Long id,
                            @RequestParam String agentName,
                            RedirectAttributes ra) {
        try {
            agentPoolService.addMember(id, agentName);
            ra.addFlashAttribute("message", "Agent added: " + agentName.trim());
        } catch (ResponseStatusException ex) {
            ra.addFlashAttribute("message", ex.getReason());
        }
        return "redirect:/admin/agent-pools/" + id;
    }

    @PostMapping("/{id}/members/remove")
    public String removeMember(@PathVariable Long id,
                               @RequestParam String agentName,
                               RedirectAttributes ra) {
        agentPoolService.removeMember(id, agentName);
        ra.addFlashAttribute("message", "Agent removed: " + agentName.trim());
        return "redirect:/admin/agent-pools/" + id;
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        AgentPool pool = agentPoolService.get(id);
        try {
            agentPoolService.delete(id);
            ra.addFlashAttribute("message", "Agent pool deleted: " + pool.getName());
            return "redirect:/admin/agent-pools";
        } catch (ResponseStatusException ex) {
            ra.addFlashAttribute("message", ex.getReason() != null ? ex.getReason() : ex.getStatusCode().toString());
            return "redirect:/admin/agent-pools/" + id;
        }
    }
}
