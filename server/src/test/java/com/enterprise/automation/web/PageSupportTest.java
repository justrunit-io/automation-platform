package com.enterprise.automation.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ConcurrentModel;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PageSupportTest {

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void pageUrl_hashSpaceAndAmpersand_areEncoded() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/audit");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        ConcurrentModel model = new ConcurrentModel();
        PageSupport.addPaging(model, new PageImpl<>(List.of(), PageRequest.of(0, 20), 21),
                "ticket #42", Map.of("actor", "a&b"));

        String url = (String) model.getAttribute("pageBaseUrl");
        assertThat(url).contains("q=ticket%20%2342");
        assertThat(url).contains("actor=a%26b");
        assertThat(url).doesNotContain("#");
        assertThat(url).doesNotContain("a&b");
    }

    @Test
    void listUrl_hash_isEncoded() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/executions");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        String url = PageSupport.buildListUrl("/executions", "a#b", 20, Map.of());

        assertThat(url).contains("q=a%23b");
        assertThat(url).doesNotContain("#");
    }
}
