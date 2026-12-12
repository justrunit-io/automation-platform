package com.enterprise.automation.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.web.servlet.error.ErrorAttributes;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.request.ServletWebRequest;

import java.util.LinkedHashMap;
import java.util.Map;

@Controller
@RequestMapping("${server.error.path:${error.path:/error}}")
public class AppErrorController implements ErrorController {

    private final ErrorAttributes errorAttributes;

    public AppErrorController(ErrorAttributes errorAttributes) {
        this.errorAttributes = errorAttributes;
    }

    @RequestMapping(produces = MediaType.TEXT_HTML_VALUE)
    public String page(HttpServletRequest request, HttpServletResponse response, Model model) {
        ErrorView view = ErrorView.from(request, errorAttributes);
        response.setStatus(view.status());
        model.addAttribute("pageTitle", view.headline());
        model.addAttribute("status", view.status());
        model.addAttribute("headline", view.headline());
        model.addAttribute("summary", view.summary());
        model.addAttribute("exceptionName", view.exceptionName());
        model.addAttribute("detail", view.detail());
        model.addAttribute("trace", view.trace());
        model.addAttribute("path", view.path());
        return "error";
    }

    @RequestMapping
    public ResponseEntity<Map<String, Object>> body(HttpServletRequest request) {
        ErrorView view = ErrorView.from(request, errorAttributes);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", view.status());
        body.put("error", view.reason());
        if (view.path() != null) {
            body.put("path", view.path());
        }
        body.put("message", view.detail() != null ? view.detail() : view.summary());
        return ResponseEntity.status(view.status()).body(body);
    }

    record ErrorView(int status, String reason, String headline, String summary,
                     String path, String exceptionName, String detail, String trace) {

        static ErrorView from(HttpServletRequest request, ErrorAttributes errorAttributes) {
            ServletWebRequest webRequest = new ServletWebRequest(request);
            Throwable error = errorAttributes.getError(webRequest);
            Map<String, Object> attributes = errorAttributes.getErrorAttributes(
                    webRequest, ErrorAttributeOptions.defaults());
            int status = status(attributes);
            HttpStatus httpStatus = HttpStatus.resolve(status);
            String reason = httpStatus != null ? httpStatus.getReasonPhrase() : "Error";
            String path = pathWithoutQuery(attributes.get("path"));
            String exceptionName = error == null ? null : error.getClass().getSimpleName();
            String detail = error == null ? null : ErrorText.detail(error.getMessage());
            String trace = admin() && status >= 500 && error != null ? ErrorText.trace(error) : null;
            return new ErrorView(status, reason, headline(status), summary(status),
                    path, exceptionName, detail, trace);
        }

        private static int status(Map<String, Object> attributes) {
            Object value = attributes.get("status");
            if (value instanceof Integer code && HttpStatus.resolve(code) != null) {
                return code;
            }
            return HttpStatus.INTERNAL_SERVER_ERROR.value();
        }

        private static String pathWithoutQuery(Object value) {
            if (value == null) {
                return null;
            }
            String path = String.valueOf(value);
            int query = path.indexOf('?');
            return query >= 0 ? path.substring(0, query) : path;
        }

        private static boolean admin() {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null) {
                return false;
            }
            return authentication.getAuthorities().stream()
                    .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        }

        private static String headline(int status) {
            return switch (status) {
                case 400 -> "Request not valid";
                case 403 -> "Access denied";
                case 404 -> "Page not found";
                default -> "System error";
            };
        }

        private static String summary(int status) {
            return switch (status) {
                case 400 -> "The page could not use that request. Check the values and try again.";
                case 403 -> "This account cannot open that page.";
                case 404 -> "That address is not a page in Just Run It.";
                default -> "The application hit an unexpected error and did not finish the request.";
            };
        }
    }
}
