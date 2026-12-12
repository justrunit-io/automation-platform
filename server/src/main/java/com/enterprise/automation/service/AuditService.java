package com.enterprise.automation.service;

import com.enterprise.automation.domain.AuditEvent;
import com.enterprise.automation.repo.AuditEventRepository;
import com.enterprise.automation.security.WorkspaceAccess;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class AuditService {

    static final List<String> KNOWN_TYPES = List.of(
            "Agent",
            "AgentPool",
            "AppUser",
            "JobDefinition",
            "JobExecution",
            "ScheduleDefinition",
            "WorkflowDefinition",
            "WorkflowExecution",
            "Workspace",
            "WorkspaceMember",
            "DefinitionSnapshot");

    private final AuditEventRepository repository;
    private final WorkspaceAccess workspaceAccess;
    private final EntityManager entityManager;

    public AuditService(AuditEventRepository repository,
                        WorkspaceAccess workspaceAccess,
                        EntityManager entityManager) {
        this.repository = repository;
        this.workspaceAccess = workspaceAccess;
        this.entityManager = entityManager;
    }

    @Transactional
    public void record(String action, String entityType, Long entityId, String detail) {
        record(action, entityType, entityId, detail, null, null);
    }

    @Transactional
    public void record(String action, String entityType, Long entityId, String detail, String changes) {
        record(action, entityType, entityId, detail, changes, null);
    }

    @Transactional
    public void record(String action, String entityType, Long entityId, String detail,
                       String changes, Long workspaceId) {
        AuditEvent event = AuditEvent.of(action, entityType, entityId, detail);
        event.setActor(workspaceAccess.actorName());
        event.setChanges(AuditChanges.limit(changes));
        event.setWorkspaceId(workspaceId);
        repository.save(event);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> recent(int limit) {
        return repository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, limit));
    }

    /**
     * Every signed-in user can review the trail. Field values are returned only for
     * workspaces that person can already see. Administrators see every diff.
     */
    @Transactional(readOnly = true)
    public Page<AuditEvent> search(String q, String actor, String entityType,
                                   Instant fromInclusive, Instant toExclusive,
                                   Pageable pageable) {
        boolean admin = workspaceAccess.adminAll();
        Set<Long> visible = admin ? Set.of() : workspaceAccess.visibleWorkspaceIds();
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<AuditEvent> page = repository.findAll(
                specification(q, actor, entityType, fromInclusive, toExclusive, admin, visible), sorted);
        if (!admin) {
            for (AuditEvent event : page.getContent()) {
                Long workspaceId = event.getWorkspaceId();
                if (workspaceId == null || !visible.contains(workspaceId)) {
                    entityManager.detach(event);
                    event.setChanges(null);
                }
            }
        }
        return page;
    }

    @Transactional(readOnly = true)
    public List<String> entityTypes() {
        LinkedHashSet<String> types = new LinkedHashSet<>(KNOWN_TYPES);
        types.addAll(repository.findDistinctEntityTypes());
        return types.stream().sorted().toList();
    }

    @Transactional(readOnly = true)
    public List<String> actors() {
        return repository.findDistinctActors();
    }

    private static Specification<AuditEvent> specification(String q, String actor, String entityType,
                                                           Instant fromInclusive, Instant toExclusive,
                                                           boolean admin, Set<Long> visible) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (StringUtils.hasText(q)) {
                String pattern = likePattern(q);
                List<Predicate> text = new ArrayList<>();
                text.add(cb.like(cb.lower(root.get("action")), pattern, '\\'));
                text.add(cb.like(cb.lower(cb.coalesce(root.get("entityType"), "")), pattern, '\\'));
                text.add(cb.like(cb.lower(cb.coalesce(root.get("detail"), "")), pattern, '\\'));
                text.add(cb.like(cb.lower(cb.coalesce(root.get("actor"), "")), pattern, '\\'));
                Predicate changes = cb.like(cb.lower(cb.coalesce(root.get("changes"), "")), pattern, '\\');
                if (admin) {
                    text.add(changes);
                } else if (!visible.isEmpty()) {
                    text.add(cb.and(root.get("workspaceId").in(visible), changes));
                }
                predicates.add(cb.or(text.toArray(Predicate[]::new)));
            }
            if (StringUtils.hasText(actor)) {
                predicates.add(cb.like(cb.lower(cb.coalesce(root.get("actor"), "")), likePattern(actor), '\\'));
            }
            if (StringUtils.hasText(entityType)) {
                predicates.add(cb.equal(root.get("entityType"), entityType.trim()));
            }
            if (fromInclusive != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInclusive));
            }
            if (toExclusive != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), toExclusive));
            }
            if (predicates.isEmpty()) {
                return cb.conjunction();
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String likePattern(String raw) {
        String escaped = raw.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
