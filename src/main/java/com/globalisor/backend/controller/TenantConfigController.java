package com.globalisor.backend.controller;

import com.globalisor.backend.model.TenantConfig;
import com.globalisor.backend.model.User;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.security.EncryptionUtils;
import com.globalisor.backend.security.TenantContext;
import com.globalisor.backend.service.EmailService;
import com.globalisor.backend.service.TenantConfigService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/admin/tenants")
public class TenantConfigController {

    @Autowired
    private TenantConfigService tenantConfigService;

    @Autowired
    private EmailService emailService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired(required = false)
    private EncryptionUtils encryptionUtils;

    @Autowired
    private HttpServletRequest httpServletRequest;

    /**
     * List all tenants with masked credentials
     */
    @GetMapping
    public ResponseEntity<?> getAllTenants() {
        if (!TenantContext.isPlatformSuperAdmin()) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Platform Super Admin access required"));
        }
        return ResponseEntity.ok(tenantConfigService.listAllTenantsMasked());
    }

    /**
     * Get single tenant configuration (secrets masked as ••••••••)
     */
    @GetMapping("/{tenantId}/config")
    public ResponseEntity<?> getTenantConfig(@PathVariable String tenantId) {
        if (!TenantContext.canAccessTenant(tenantId, httpServletRequest)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        return ResponseEntity.ok(tenantConfigService.getMaskedConfig(tenantId));
    }

    /**
     * Update tenant configuration. Any plaintext API tokens or SMTP passwords will be
     * automatically encrypted with AES-256 before persisting to MongoDB.
     */
    @PutMapping("/{tenantId}/config")
    public ResponseEntity<?> updateTenantConfig(
            @PathVariable String tenantId,
            @RequestBody Map<String, Object> payload
    ) {
        if (!TenantContext.canAccessTenant(tenantId, httpServletRequest)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        TenantConfig updated = tenantConfigService.saveTenantConfigFromMap(tenantId, payload);
        return ResponseEntity.ok(updated);
    }

    /**
     * Test tenant email dispatch using its own stored encrypted credentials
     */
    @PostMapping("/{tenantId}/test-email")
    public ResponseEntity<?> testTenantEmail(
            @PathVariable String tenantId,
            @RequestBody Map<String, String> payload
    ) {
        if (!TenantContext.canAccessTenant(tenantId, httpServletRequest)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        String testRecipient = payload.getOrDefault("recipientEmail", "test@smartcosec.co");
        
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("tenantId", tenantId);
        metadata.put("testRun", true);

        boolean success = emailService.sendApplicationAcknowledgementEmail(
                testRecipient,
                "Tenant Admin Test",
                "SmartCoSec Multi-Tenant Verification",
                "TEST-" + System.currentTimeMillis(),
                metadata,
                null
        );

        Map<String, Object> res = new HashMap<>();
        res.put("tenantId", tenantId);
        res.put("recipient", testRecipient);
        res.put("dispatched", success);
        res.put("message", success ? "Email successfully dispatched via tenant SMTP!" : "Email logged / queued for delivery.");

        return ResponseEntity.ok(res);
    }

    /**
     * Super Admin: Provision a brand new tenant organization (+ optional Admin user & welcome email)
     */
    @PostMapping
    public ResponseEntity<?> createTenant(@RequestBody Map<String, Object> payload) {
        if (!TenantContext.isPlatformSuperAdmin()) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Platform Super Admin access required"));
        }
        try {
            // Auto-derive tenantId from tenantName if omitted
            if ((!payload.containsKey("tenantId") || payload.get("tenantId") == null || payload.get("tenantId").toString().trim().isEmpty())
                    && payload.get("tenantName") != null) {
                String derived = payload.get("tenantName").toString().trim().toLowerCase()
                        .replaceAll("[^a-z0-9]+", "-")
                        .replaceAll("^-+|-+$", "");
                payload.put("tenantId", derived);
            }

            String adminEmail = payload.get("adminEmail") != null ? payload.get("adminEmail").toString().trim().toLowerCase() : "";
            String adminPassword = payload.get("adminPassword") != null ? payload.get("adminPassword").toString() : "";
            boolean sendEmail = !Boolean.FALSE.equals(payload.get("sendWelcomeEmail"));

            // Ensure adminEmail does not overwrite an existing user in another workspace
            if (!adminEmail.isEmpty()) {
                User existingUser = null;
                if (encryptionUtils != null) {
                    try {
                        String encEmail = encryptionUtils.encryptQueryable(adminEmail);
                        if (encEmail != null) {
                            existingUser = userRepository.findByEmail(encEmail).orElse(null);
                        }
                    } catch (Exception ignored) {}
                }
                if (existingUser == null) {
                    existingUser = userRepository.findByEmailIgnoreCase(adminEmail)
                            .orElseGet(() -> userRepository.findByEmail(adminEmail).orElse(null));
                }
                if (existingUser != null) {
                    throw new IllegalArgumentException("An account with email '" + adminEmail + "' already exists in workspace '" + (existingUser.getTenantId() != null ? existingUser.getTenantId() : "globalisor") + "'. Please use a different admin email.");
                }
            }

            TenantConfig created = tenantConfigService.createTenant(payload);

            boolean adminUserCreated = false;
            boolean welcomeEmailDispatched = false;

            if (!adminEmail.isEmpty()) {
                User adminUser = new User();

                adminUser.setEmail(adminEmail);
                adminUser.setFirstName(created.getTenantName());
                adminUser.setLastName("Admin");
                adminUser.setCompanyName(created.getTenantName());
                adminUser.setRole("ADMIN");
                adminUser.setStatus("ACTIVE");
                adminUser.setTenantId(created.getTenantId());
                if (!adminPassword.isEmpty()) {
                    adminUser.setPassword(passwordEncoder.encode(adminPassword));
                    adminUser.setPlainPassword(adminPassword);
                }
                userRepository.save(adminUser);
                adminUserCreated = true;

                if (sendEmail) {
                    String explicitPortalUrl = payload.get("portalBaseUrl") != null ? payload.get("portalBaseUrl").toString().trim() : "";
                    welcomeEmailDispatched = emailService.sendTenantWelcomeEmail(
                            adminEmail,
                            created.getTenantName(),
                            created.getTenantId(),
                            created.getApiKey(),
                            adminPassword,
                            explicitPortalUrl.isEmpty() ? null : explicitPortalUrl
                    );
                }
            }

            Map<String, Object> res = new HashMap<>();
            res.put("tenantId", created.getTenantId());
            res.put("tenantName", created.getTenantName());
            res.put("apiKey", created.getApiKey());
            res.put("status", created.getStatus());
            res.put("branding", created.getBranding());
            res.put("adminEmail", adminEmail);
            res.put("adminUserCreated", adminUserCreated);
            res.put("welcomeEmailDispatched", welcomeEmailDispatched);
            return ResponseEntity.ok(res);
        } catch (IllegalArgumentException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        } catch (Exception e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", "Failed to provision tenant: " + e.getMessage());
            return ResponseEntity.internalServerError().body(err);
        }
    }

    /**
     * Super Admin: Regenerate / Rotate API Key for a tenant
     */
    @PostMapping("/{tenantId}/regenerate-key")
    public ResponseEntity<?> regenerateTenantApiKey(@PathVariable String tenantId) {
        if (!TenantContext.canAccessTenant(tenantId, httpServletRequest)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
        }
        try {
            Map<String, String> res = tenantConfigService.regenerateApiKey(tenantId);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    /**
     * Super Admin: Toggle status (ACTIVE vs SUSPENDED)
     */
    @PutMapping("/{tenantId}/status")
    public ResponseEntity<?> updateTenantStatus(
            @PathVariable String tenantId,
            @RequestBody Map<String, String> payload
    ) {
        if (!TenantContext.isPlatformSuperAdmin()) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Platform Super Admin access required"));
        }
        try {
            String status = payload != null ? payload.get("status") : "ACTIVE";
            TenantConfig updated = tenantConfigService.updateTenantStatus(tenantId, status);
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    /**
     * Super Admin: Delete tenant
     */
    @DeleteMapping("/{tenantId}")
    public ResponseEntity<?> deleteTenant(@PathVariable String tenantId) {
        if (!TenantContext.isPlatformSuperAdmin()) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Platform Super Admin access required"));
        }
        try {
            tenantConfigService.deleteTenant(tenantId);
            Map<String, Object> res = new HashMap<>();
            res.put("message", "Tenant '" + tenantId + "' successfully deleted.");
            return ResponseEntity.ok(res);
        } catch (IllegalArgumentException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    /**
     * Super Admin: Global cross-tenant analytics, volume distribution & activity stream
     */
    @GetMapping("/analytics")
    public ResponseEntity<?> getSuperAdminAnalytics() {
        if (!TenantContext.isPlatformSuperAdmin()) {
            return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Platform Super Admin access required"));
        }
        return ResponseEntity.ok(tenantConfigService.getSuperAdminAnalytics());
    }
}
