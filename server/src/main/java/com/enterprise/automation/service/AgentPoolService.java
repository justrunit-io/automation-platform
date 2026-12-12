package com.enterprise.automation.service;

import com.enterprise.automation.domain.AgentPool;
import com.enterprise.automation.domain.AgentPoolMember;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.repo.AgentPoolMemberRepository;
import com.enterprise.automation.repo.AgentPoolRepository;
import com.enterprise.automation.repo.WorkspaceRepository;
import com.enterprise.automation.security.WorkspaceAccess;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Service
public class AgentPoolService {

    private final AgentPoolRepository poolRepository;
    private final AgentPoolMemberRepository memberRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceAccess workspaceAccess;
    private final AuditService auditService;

    public AgentPoolService(AgentPoolRepository poolRepository,
                            AgentPoolMemberRepository memberRepository,
                            WorkspaceRepository workspaceRepository,
                            WorkspaceAccess workspaceAccess,
                            AuditService auditService) {
        this.poolRepository = poolRepository;
        this.memberRepository = memberRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceAccess = workspaceAccess;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<AgentPool> list() {
        return poolRepository.findAllByOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public AgentPool get(Long id) {
        return poolRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent pool not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<AgentPoolMember> members(Long poolId) {
        get(poolId);
        return memberRepository.findByPoolIdOrderByAgentNameAsc(poolId);
    }

    @Transactional(readOnly = true)
    public List<Workspace> workspacesUsing(Long poolId) {
        get(poolId);
        return workspaceRepository.findByAgentPool_IdOrderByNameAsc(poolId);
    }

    @Transactional(readOnly = true)
    public boolean isMember(Long poolId, String agentName) {
        if (poolId == null || !StringUtils.hasText(agentName)) {
            return false;
        }
        return memberRepository.existsByPoolIdAndAgentName(poolId, agentName);
    }

    /** Agent name to the pool names that include it, for the Agents page. */
    @Transactional(readOnly = true)
    public Map<String, List<String>> poolNamesByAgent() {
        Map<String, List<String>> byAgent = new LinkedHashMap<>();
        for (AgentPool pool : poolRepository.findAllByOrderByNameAsc()) {
            for (AgentPoolMember member : memberRepository.findByPoolIdOrderByAgentNameAsc(pool.getId())) {
                byAgent.computeIfAbsent(member.getAgentName(), key -> new ArrayList<>()).add(pool.getName());
            }
        }
        return byAgent;
    }

    @Transactional
    public AgentPool create(String name, String description) {
        requireAdmin();
        String trimmed = requireName(name);
        if (poolRepository.findByNameIgnoreCase(trimmed).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Agent pool already exists: " + trimmed);
        }
        AgentPool pool = new AgentPool();
        pool.setName(trimmed);
        pool.setDescription(cleanDescription(description));
        AgentPool saved = poolRepository.save(pool);
        auditService.record("CREATE", "AgentPool", saved.getId(), saved.getName());
        return saved;
    }

    @Transactional
    public AgentPoolMember addMember(Long poolId, String agentName) {
        requireAdmin();
        AgentPool pool = get(poolId);
        String name = requireAgentName(agentName);
        if (memberRepository.existsByPoolIdAndAgentName(poolId, name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Agent already in pool: " + name);
        }
        AgentPoolMember member = new AgentPoolMember();
        member.setPool(pool);
        member.setAgentName(name);
        AgentPoolMember saved = memberRepository.save(member);
        auditService.record("ADD_MEMBER", "AgentPool", poolId, name);
        return saved;
    }

    @Transactional
    public void removeMember(Long poolId, String agentName) {
        requireAdmin();
        get(poolId);
        String name = requireAgentName(agentName);
        AgentPoolMember member = memberRepository.findByPoolIdAndAgentName(poolId, name)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not in pool: " + name));
        memberRepository.delete(member);
        auditService.record("REMOVE_MEMBER", "AgentPool", poolId, name);
    }

    @Transactional
    public void delete(Long id) {
        requireAdmin();
        AgentPool pool = get(id);
        List<Workspace> users = workspaceRepository.findByAgentPool_IdOrderByNameAsc(id);
        if (!users.isEmpty()) {
            String names = String.join(", ", users.stream().map(Workspace::getName).toList());
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Pool is assigned to " + names + ". Clear that assignment first.");
        }
        memberRepository.deleteByPoolId(id);
        poolRepository.deleteById(id);
        auditService.record("DELETE", "AgentPool", id, pool.getName());
    }

    /** Names an agent may claim for, used when explaining a queued job. */
    @Transactional(readOnly = true)
    public Set<String> memberNames(Long poolId) {
        Set<String> names = new TreeSet<>();
        for (AgentPoolMember member : memberRepository.findByPoolIdOrderByAgentNameAsc(poolId)) {
            names.add(member.getAgentName());
        }
        return names;
    }

    private void requireAdmin() {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
    }

    private static String requireName(String name) {
        if (!StringUtils.hasText(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name required");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is too long");
        }
        return trimmed;
    }

    private static String requireAgentName(String agentName) {
        String name = requireName(agentName);
        if (name.indexOf(',') >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter one agent name. Add each host separately.");
        }
        return name;
    }

    private static String cleanDescription(String description) {
        if (!StringUtils.hasText(description)) {
            return null;
        }
        String trimmed = description.trim();
        if (trimmed.length() > 512) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Description is too long");
        }
        return trimmed;
    }
}
