package com.enterprise.automation.web;

import com.enterprise.automation.domain.AuditEvent;
import com.enterprise.automation.service.AuditService;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

@Controller
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping("/audit")
    public String list(@RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "20") int size,
                       @RequestParam(required = false) String q,
                       @RequestParam(required = false) String actor,
                       @RequestParam(required = false) String entityType,
                       @RequestParam(required = false) String from,
                       @RequestParam(required = false) String to,
                       Model model) {
        Instant fromInclusive = null;
        Instant toExclusive = null;
        String filterError = null;
        try {
            if (StringUtils.hasText(from)) {
                fromInclusive = startOfUtcDay(from);
            }
            if (StringUtils.hasText(to)) {
                toExclusive = startOfUtcDay(to).plus(java.time.Duration.ofDays(1));
            }
        } catch (DateTimeParseException ex) {
            filterError = "Use dates as YYYY-MM-DD.";
            fromInclusive = null;
            toExclusive = null;
        }
        if (filterError == null && fromInclusive != null && toExclusive != null && !fromInclusive.isBefore(toExclusive)) {
            filterError = "The start date must be on or before the end date.";
            fromInclusive = null;
            toExclusive = null;
        }

        Page<AuditEvent> result = auditService.search(
                q, actor, entityType, fromInclusive, toExclusive,
                PageSupport.pageable(page, size));
        model.addAttribute("pageTitle", "Audit");
        model.addAttribute("activeNav", "audit");
        model.addAttribute("events", result.getContent());
        model.addAttribute("entityTypes", auditService.entityTypes());
        model.addAttribute("actors", auditService.actors());
        model.addAttribute("actor", actor == null ? "" : actor);
        model.addAttribute("entityType", entityType == null ? "" : entityType);
        model.addAttribute("from", from == null ? "" : from);
        model.addAttribute("to", to == null ? "" : to);
        if (filterError != null) {
            model.addAttribute("message", filterError);
        }

        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("actor", actor);
        extra.put("entityType", entityType);
        extra.put("from", from);
        extra.put("to", to);
        PageSupport.addPaging(model, result, q, extra);
        return "audit/list";
    }

    private static Instant startOfUtcDay(String raw) {
        try {
            return LocalDate.parse(raw.trim()).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeException ex) {
            throw new DateTimeParseException("Invalid date", raw, 0);
        }
    }
}
