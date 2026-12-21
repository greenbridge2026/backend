package com.globalisor.backend.security;

import com.globalisor.backend.model.TenantConfig;
import com.globalisor.backend.repository.TenantConfigRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

@Component
public class ApiKeyValidator {

    @Autowired(required = false)
    private TenantConfigRepository tenantConfigRepository;

    /**
     * Validates that the caller is an authenticated JWT user (rejects API-key-only and unauthenticated calls).
     * Returns null when authorized, or an error ResponseEntity (401) when blocked.
     */
    public ResponseEntity<?> validateJwtOnly() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl) {
            return null;
        }
        return ResponseEntity.status(401).body(Map.of(
                "success", false,
                "error", "Unauthorized: Authentication required (valid JWT)"
        ));
    }

    /**
     * Validates that the caller is either an authenticated JWT user or presents a valid active X-API-Key.
     * Returns null when authorized, or an error ResponseEntity (401/403/503) when blocked.
     */
    public ResponseEntity<?> validateApiKeyOrJwt(String apiKeyHeader, String tenantIdHeader) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl) {
            return null;
        }
        if (apiKeyHeader == null || apiKeyHeader.trim().isEmpty()) {
            return ResponseEntity.status(401).body(Map.of(
                    "success", false,
                    "error", "Unauthorized: Missing X-API-Key header"
            ));
        }
        if (tenantConfigRepository == null) {
            return ResponseEntity.status(503).body(Map.of(
                    "success", false,
                    "error", "Service unavailable: Tenant API key validation is not configured"
            ));
        }
        Optional<TenantConfig> tcOpt = tenantConfigRepository.findByApiKey(apiKeyHeader.trim());
        if (tcOpt.isEmpty()) {
            return ResponseEntity.status(401).body(Map.of(
                    "success", false,
                    "error", "Unauthorized: Invalid X-API-Key"
            ));
        }
        TenantConfig tc = tcOpt.get();
        if (tc.getStatus() != null && !"ACTIVE".equalsIgnoreCase(tc.getStatus())) {
            return ResponseEntity.status(403).body(Map.of(
                    "success", false,
                    "error", "Forbidden: Tenant API key is not active"
            ));
        }
        if (tenantIdHeader != null && !tenantIdHeader.trim().isEmpty()
                && !tc.getTenantId().equalsIgnoreCase(tenantIdHeader.trim())) {
            return ResponseEntity.status(403).body(Map.of(
                    "success", false,
                    "error", "Forbidden: X-Tenant-ID does not match the provided X-API-Key"
            ));
        }
        return null;
    }
}
