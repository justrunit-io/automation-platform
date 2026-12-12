package com.enterprise.automation.web;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

public final class PageSupport {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private PageSupport() {}

    public static Pageable pageable(int page, int size, Sort sort) {
        int p = Math.max(0, page);
        int s = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        return PageRequest.of(p, s, sort);
    }

    public static Pageable pageable(int page, int size) {
        return pageable(page, size, Sort.unsorted());
    }

    /**
     * Adds standard paging attributes for list templates and builds {@code pageBaseUrl}
     * (path + filter query, without the page param) for pager fragment links.
     */
    public static void addPaging(Model model, Page<?> page, String q, Map<String, String> extraParams) {
        model.addAttribute("page", page);
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("currentPage", page.getNumber());
        model.addAttribute("totalPages", Math.max(page.getTotalPages(), 1));
        model.addAttribute("totalElements", page.getTotalElements());
        model.addAttribute("pageSize", page.getSize());
        model.addAttribute("hasPrev", page.hasPrevious());
        model.addAttribute("hasNext", page.hasNext());

        Map<String, String> params = new LinkedHashMap<>();
        if (StringUtils.hasText(q)) {
            params.put("q", q.trim());
        }
        if (extraParams != null) {
            extraParams.forEach((k, v) -> {
                if (StringUtils.hasText(v)) {
                    params.put(k, v);
                }
            });
        }
        params.put("size", String.valueOf(page.getSize()));
        model.addAttribute("filterParams", params);

        UriComponentsBuilder base = ServletUriComponentsBuilder.fromCurrentRequest()
                .replaceQueryParam("page")
                .replaceQueryParam("wPage");
        // Drop all query params then re-apply filter params so stale keys disappear.
        // Encode afterwards. build(true) treats the text as already encoded and rejects
        // a search for "#", a space, or "&".
        base.replaceQuery(null);
        params.forEach(base::queryParam);
        model.addAttribute("pageBaseUrl", base.build().encode().toUriString());
    }

    public static Boolean parseBoolean(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return Boolean.parseBoolean(value.trim());
    }

    public static <E extends Enum<E>> E parseEnum(Class<E> type, String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** Build a list URL with filters (no page param) for dual-pager pages. */
    public static String buildListUrl(String path, String q, int size, Map<String, String> extraParams) {
        UriComponentsBuilder base = ServletUriComponentsBuilder.fromCurrentContextPath().path(path);
        if (StringUtils.hasText(q)) {
            base.queryParam("q", q.trim());
        }
        if (extraParams != null) {
            extraParams.forEach((k, v) -> {
                if (StringUtils.hasText(v)) {
                    base.queryParam(k, v);
                }
            });
        }
        int s = size <= 0 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        base.queryParam("size", s);
        return base.build().encode().toUriString();
    }
}
