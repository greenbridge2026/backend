package com.globalisor.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Resolves and enforces the active tenant boundary for admin/staff/client requests.
 */
public final class TenantContext {

    public static final String DEFAULT_TENANT = "globalisor";

    private TenantContext() {}

    public static String normalizeTenantId(String tenantId) {
        if (tenantId == null || tenantId.trim().isEmpty()) {
            return DEFAULT_TENANT;
        }
        return tenantId.trim().toLowerCase();
    }

    /**
     * Resolves the active tenant ID for the current request:
     * 1. Authenticated user's assigned tenantId (cannot be spoofed via header).
     * 2. Fallback to X-Tenant-ID request header (for unauthenticated or permitAll dev requests).
     * 3. Default to "globalisor".
     */
    public static String resolveTenantId(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserDetailsImpl userDetails) {
            return normalizeTenantId(userDetails.getTenantId());
        }
        if (request != null) {
            String headerTenant = request.getHeader("X-Tenant-ID");
            if (headerTenant != null && !headerTenant.trim().isEmpty()) {
                return normalizeTenantId(headerTenant);
            }
        }
        return DEFAULT_TENANT;
    }

    public static boolean matchesTenant(String recordTenantId, String activeTenantId) {
        return normalizeTenantId(recordTenantId).equalsIgnoreCase(normalizeTenantId(activeTenantId));
    }
}
