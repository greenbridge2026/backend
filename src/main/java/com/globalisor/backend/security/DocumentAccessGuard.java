package com.globalisor.backend.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

public final class DocumentAccessGuard {

    private DocumentAccessGuard() {}

    public static UserDetailsImpl getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserDetailsImpl userDetails) {
            return userDetails;
        }
        return null;
    }

    public static boolean isProtectedDownloadPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        return (path.startsWith("/api/documents/") && (path.endsWith("/view") || path.endsWith("/download")))
                || (path.startsWith("/api/draft-documents/") && (path.endsWith("/download") || path.endsWith("/download-pdf")))
                || (path.startsWith("/api/admin/intelligence/document/") && path.endsWith("/download"))
                || (path.startsWith("/api/business-intelligence/document/") && path.endsWith("/download"))
                || (path.startsWith("/api/mailbox/") && path.endsWith("/download"));
    }

    public static boolean isSuperAdmin(UserDetailsImpl user) {
        return hasRole(user, "ROLE_SUPER_ADMIN");
    }

    public static boolean isStaffOrAdmin(UserDetailsImpl user) {
        return hasRole(user, "ROLE_ADMIN") || hasRole(user, "ROLE_SUPER_ADMIN") || hasRole(user, "ROLE_STAFF");
    }

    public static boolean canAccessRecord(UserDetailsImpl user, String recordTenantId, String recordClientId, String recordClientEmail) {
        if (user == null) {
            return false;
        }
        if (!isSuperAdmin(user) && !TenantContext.matchesTenant(recordTenantId, user.getTenantId())) {
            return false;
        }
        if (isStaffOrAdmin(user)) {
            return true;
        }
        if (recordClientId != null && !recordClientId.isBlank()
                && user.getId() != null && recordClientId.trim().equalsIgnoreCase(user.getId().trim())) {
            return true;
        }
        if (recordClientEmail != null && !recordClientEmail.isBlank()
                && user.getEmail() != null && recordClientEmail.trim().equalsIgnoreCase(user.getEmail().trim())) {
            return true;
        }
        return false;
    }

    private static boolean hasRole(UserDetailsImpl user, String role) {
        if (user == null || user.getAuthorities() == null) {
            return false;
        }
        for (GrantedAuthority authority : user.getAuthorities()) {
            if (role.equalsIgnoreCase(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
