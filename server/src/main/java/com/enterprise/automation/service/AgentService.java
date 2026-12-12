package com.enterprise.automation.service;

import com.enterprise.automation.domain.Agent;
import com.enterprise.automation.domain.AgentStatus;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.repo.AgentRepository;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.security.WorkspaceAccess;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

@Service
public class AgentService {

    private final AgentRepository repository;
    private final JobExecutionRepository jobExecutionRepository;
    private final AuditService auditService;
    private final WorkspaceAccess workspaceAccess;

    public AgentService(AgentRepository repository,
                        JobExecutionRepository jobExecutionRepository,
                        AuditService auditService,
                        WorkspaceAccess workspaceAccess) {
        this.repository = repository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.auditService = auditService;
        this.workspaceAccess = workspaceAccess;
    }

    /** Startup has no user. A signed-in caller must be an operator or admin. */
    private void requireOperator() {
        if (workspaceAccess.isSystem() || workspaceAccess.isOperator()) {
            return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Operator only");
    }

    @Transactional(readOnly = true)
    public List<Agent> findAll() {
        return repository.findAll();
    }

    @Transactional
    public Agent register(String name, String hostname, int capacity) {
        requireOperator();
        Agent agent = repository.findByName(name).orElseGet(Agent::new);
        boolean created = agent.getId() == null;
        agent.setName(name);
        agent.setHostname(hostname);
        agent.setCapacity(capacity);
        agent.setStatus(AgentStatus.ONLINE);
        agent.setLastHeartbeat(Instant.now());
        Agent saved = repository.save(agent);
        auditService.record(created ? "REGISTER" : "RECONNECT", "Agent", saved.getId(), name);
        return saved;
    }

    @Transactional
    public Agent heartbeat(String name) {
        Agent agent = repository.findByName(name)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found: " + name));
        agent.setLastHeartbeat(Instant.now());
        agent.setStatus(AgentStatus.ONLINE);
        return agent;
    }

    /**
     * Heartbeat plus a row lock. Claim holds this until the execution is reserved,
     * so a second poller for the same name waits and then sees the updated load.
     */
    @Transactional
    public Agent lockForClaim(String name) {
        Agent agent = repository.lockByName(name)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found: " + name));
        agent.setLastHeartbeat(Instant.now());
        agent.setStatus(AgentStatus.ONLINE);
        return agent;
    }

    /**
     * Load is the number of RUNNING executions on this agent. The stored field is only a display copy.
     */
    @Transactional
    public int reconcileRunningJobs(Long agentId) {
        Agent agent = repository.findById(agentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found: " + agentId));
        int counted = countedRunning(agentId);
        agent.setRunningJobs(counted);
        return counted;
    }

    @Transactional
    public void reconcileAllRunningJobs() {
        for (Agent agent : repository.findAll()) {
            int counted = countedRunning(agent.getId());
            if (agent.getRunningJobs() != counted) {
                agent.setRunningJobs(counted);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<JobExecution> runningExecutions(Long agentId) {
        List<JobExecution> running = jobExecutionRepository.findByAgentIdAndStatusIn(
                agentId, EnumSet.of(ExecutionStatus.RUNNING));
        for (JobExecution exec : running) {
            if (exec.getJob() != null && exec.getJob().getWorkspace() != null) {
                exec.getJob().getWorkspace().getName();
            }
        }
        running.sort(Comparator.comparing(
                JobExecution::getStartedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        return running;
    }

    private int countedRunning(Long agentId) {
        long running = jobExecutionRepository.countByAgentIdAndStatusIn(
                agentId, EnumSet.of(ExecutionStatus.RUNNING));
        if (running > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) running;
    }

    /**
     * Marks agents with a stale heartbeat OFFLINE and zeros capacity counters.
     *
     * @return agents that transitioned ONLINE → OFFLINE this call (for orphan recovery)
     */
    @Transactional
    public List<Agent> markStaleAgentsOffline(Instant olderThan) {
        List<Agent> newlyOffline = new java.util.ArrayList<>();
        for (Agent agent : repository.findAll()) {
            if (agent.getLastHeartbeat() == null || agent.getLastHeartbeat().isBefore(olderThan)) {
                if (agent.getStatus() != AgentStatus.OFFLINE) {
                    agent.setStatus(AgentStatus.OFFLINE);
                    agent.setRunningJobs(0);
                    newlyOffline.add(agent);
                }
            }
        }
        return newlyOffline;
    }

    /** Keep built-in/local agents ONLINE for UI and local execution mode. */
    @Transactional
    public void touchAllAgentsOnline() {
        Instant now = Instant.now();
        for (Agent agent : repository.findAll()) {
            agent.setStatus(AgentStatus.ONLINE);
            agent.setLastHeartbeat(now);
        }
    }

    @Transactional(readOnly = true)
    public Optional<Agent> selectAgent(String preferredName) {
        if (preferredName != null && !preferredName.isBlank()) {
            return repository.findByName(preferredName)
                    .filter(a -> a.getStatus() == AgentStatus.ONLINE)
                    .filter(a -> a.getRunningJobs() < a.getCapacity());
        }
        return repository.findByStatus(AgentStatus.ONLINE).stream()
                .filter(a -> a.getRunningJobs() < a.getCapacity())
                .min(Comparator.comparingInt(Agent::getRunningJobs));
    }

    /** Local-mode fallback: any agent with capacity, even if briefly offline. */
    @Transactional
    public Optional<Agent> selectAgentForLocalExecution(String preferredName) {
        Optional<Agent> online = selectAgent(preferredName);
        if (online.isPresent()) {
            return online;
        }
        if (preferredName != null && !preferredName.isBlank()) {
            return repository.findByName(preferredName).map(a -> {
                a.setStatus(AgentStatus.ONLINE);
                a.setLastHeartbeat(Instant.now());
                return a;
            });
        }
        return repository.findAll().stream()
                .min(Comparator.comparingInt(Agent::getRunningJobs))
                .map(a -> {
                    a.setStatus(AgentStatus.ONLINE);
                    a.setLastHeartbeat(Instant.now());
                    return a;
                });
    }

    @Transactional(readOnly = true)
    public Agent get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found: " + id));
    }

    @Transactional(readOnly = true)
    public Agent getByName(String name) {
        return repository.findByName(name)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found: " + name));
    }

    /**
     * Remove an agent registration. Active (QUEUED/RUNNING) work on the agent is rejected
     * unless {@code force} is true. Historical executions keep their rows; agent_id is cleared.
     */
    @Transactional
    public void delete(Long id, boolean force) {
        requireOperator();
        reconcileRunningJobs(id);
        Agent agent = get(id);
        long active = jobExecutionRepository.countByAgentIdAndStatusIn(
                id, EnumSet.of(ExecutionStatus.QUEUED, ExecutionStatus.RUNNING, ExecutionStatus.WAITING));
        if (active > 0 && !force) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Agent has " + active + " active execution(s). Wait for completion or delete with force=true.");
        }
        if (agent.getRunningJobs() > 0 && !force) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Agent reports running jobs (" + agent.getRunningJobs()
                            + "). Wait for completion or delete with force=true.");
        }
        jobExecutionRepository.clearAgentReference(id);
        String name = agent.getName();
        repository.delete(agent);
        auditService.record("DELETE", "Agent", id, name);
    }

    @Transactional
    public void deleteByName(String name, boolean force) {
        delete(getByName(name).getId(), force);
    }
}
