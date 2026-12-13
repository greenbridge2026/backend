package com.globalisor.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Central API Firewall Filter running immediately after AuthTokenFilter.
 * Enforces valid JWT or valid active X-API-Key across all /api/** endpoints
 * except explicit public auth, WebSocket, public catalog GETs, and inline document view/download links.
 */
public class ApiFirewallFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ApiFirewallFilter.class);

    private static final List<String> PUBLIC_ANY_METHOD_PREFIXES = List.of(
            "/api/auth",
            "/api/ws",
            "/api/staff/verify"
    );

    private static final List<String> PUBLIC_READ_ONLY_GET_PREFIXES = List.of(
            "/api/blogs",
            "/api/packages",
            "/api/countries",
            "/api/ssic-activities",
            "/api/static-content",
            "/api/catalog",
            "/api/prereg-sections",
            "/api/services"
    );

    private final ApiKeyValidator apiKeyValidator;

    public ApiFirewallFilter(ApiKeyValidator apiKeyValidator) {
        this.apiKeyValidator = apiKeyValidator;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }
        if (path == null || !path.startsWith("/api/")) {
            return true;
        }
        if (PUBLIC_ANY_METHOD_PREFIXES.stream().anyMatch(path::startsWith)) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method)) {
            if (PUBLIC_READ_ONLY_GET_PREFIXES.stream().anyMatch(path::startsWith)) {
                return true;
            }
            // Browser <a> / <img> links for viewing/downloading documents cannot attach custom headers
            if ((path.startsWith("/api/documents/") && (path.endsWith("/view") || path.endsWith("/download")))
                    || path.contains("/draft-documents/") && (path.endsWith("/download") || path.endsWith("/download-pdf"))
                    || (path.startsWith("/api/business-intelligence/document/") && path.endsWith("/download"))
                    || (path.startsWith("/api/mailbox/") && path.endsWith("/download"))) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String apiKey = request.getHeader("X-API-Key");
        String tenantId = request.getHeader("X-Tenant-ID");

        if (apiKeyValidator != null) {
            ResponseEntity<?> errorResponse = apiKeyValidator.validateApiKeyOrJwt(apiKey, tenantId);
            if (errorResponse != null) {
                log.warn("[FIREWALL-BLOCK] Method: {} | URI: {} | Status: {} | IP: {} | Reason: {}",
                        request.getMethod(), path, errorResponse.getStatusCode().value(),
                        request.getRemoteAddr(), errorResponse.getBody());
                response.setStatus(errorResponse.getStatusCode().value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                if (errorResponse.getBody() instanceof java.util.Map<?, ?> map && map.get("error") != null) {
                    String errText = String.valueOf(map.get("error")).replace("\"", "\\\"");
                    response.getWriter().write("{\"success\":false,\"error\":\"" + errText + "\"}");
                } else {
                    String msg = String.valueOf(errorResponse.getBody()).replace("\"", "\\\"");
                    response.getWriter().write("{\"success\":false,\"error\":\"" + msg + "\"}");
                }
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
