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
            "/api/services",
            "/api/onboarding-config/published"
    );

    private static final List<String> API_KEY_ALLOWED_PREFIXES = List.of(
            "/api/name-check",
            "/api/requirements/public/",
            "/api/onboarding/ocr-extract",
            "/api/utils/postal-lookup"
    );

    private final ApiKeyValidator apiKeyValidator;
    private final RateLimitService rateLimitService;

    public ApiFirewallFilter(ApiKeyValidator apiKeyValidator) {
        this(apiKeyValidator, null);
    }

    public ApiFirewallFilter(ApiKeyValidator apiKeyValidator, RateLimitService rateLimitService) {
        this.apiKeyValidator = apiKeyValidator;
        this.rateLimitService = rateLimitService;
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
        // Always require JWT validation for issuing short-lived download tokens
        if ("/api/auth/download-token".equals(path)) {
            return false;
        }
        if (PUBLIC_ANY_METHOD_PREFIXES.stream().anyMatch(path::startsWith)) {
            return true;
        }
        if ("GET".equalsIgnoreCase(method)) {
            if (PUBLIC_READ_ONLY_GET_PREFIXES.stream().anyMatch(path::startsWith)) {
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

        if (rateLimitService != null) {
            String clientIp = rateLimitService.extractClientIp(request);
            if (path.startsWith("/api/name-check") && !rateLimitService.allowRequest("namecheck:" + clientIp, 60, 60_000L)) {
                log.warn("[FIREWALL-RATELIMIT] Method: {} | URI: {} | IP: {}", request.getMethod(), path, clientIp);
                response.setStatus(429);
                response.setHeader("Retry-After", "60");
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write("{\"success\":false,\"error\":\"Too many requests. Please slow down and try again later.\"}");
                return;
            }
            if (path.startsWith("/api/requirements/public/submit")) {
                if (!rateLimitService.allowRequest("pubsubmit:2m:" + clientIp, 2, 2L * 60L * 1000L)) {
                    log.warn("[FIREWALL-RATELIMIT] Method: {} | URI: {} | IP: {} | Window: 2m", request.getMethod(), path, clientIp);
                    response.setStatus(429);
                    response.setHeader("Retry-After", "120");
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.getWriter().write("{\"success\":false,\"error\":\"Too many submissions. Please wait 2 minutes before trying again.\"}");
                    return;
                }
                if (!rateLimitService.allowRequest("pubsubmit:15m:" + clientIp, 10, 15L * 60L * 1000L)) {
                    log.warn("[FIREWALL-RATELIMIT] Method: {} | URI: {} | IP: {} | Window: 15m", request.getMethod(), path, clientIp);
                    response.setStatus(429);
                    response.setHeader("Retry-After", "900");
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.getWriter().write("{\"success\":false,\"error\":\"Too many requests. Please slow down and try again later.\"}");
                    return;
                }
            }
            if (path.startsWith("/api/onboarding/ocr-extract") && !rateLimitService.allowRequest("ocr:" + clientIp, 15, 10L * 60L * 1000L)) {
                log.warn("[FIREWALL-RATELIMIT] Method: {} | URI: {} | IP: {}", request.getMethod(), path, clientIp);
                response.setStatus(429);
                response.setHeader("Retry-After", "600");
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write("{\"success\":false,\"error\":\"Too many OCR requests. Please try again in 10 minutes.\"}");
                return;
            }
        }

        if (apiKeyValidator != null) {
            boolean allowApiKey = API_KEY_ALLOWED_PREFIXES.stream().anyMatch(path::startsWith);
            ResponseEntity<?> errorResponse = allowApiKey
                    ? apiKeyValidator.validateApiKeyOrJwt(apiKey, tenantId)
                    : apiKeyValidator.validateJwtOnly();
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
