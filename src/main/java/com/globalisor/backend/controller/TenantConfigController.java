package com.globalisor.backend.controller;

import com.globalisor.backend.model.TenantConfig;
import com.globalisor.backend.service.EmailService;
import com.globalisor.backend.service.TenantConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "*", maxAge = 3600)
@RestController
@RequestMapping("/api/admin/tenants")
public class TenantConfigController {

    @Autowired
    private TenantConfigService tenantConfigService;

    @Autowired
    private EmailService emailService;

    /**
     * List all tenants with masked credentials
     */
    @GetMapping
    public ResponseEntity<List<TenantConfig>> getAllTenants() {
        return ResponseEntity.ok(tenantConfigService.listAllTenantsMasked());
    }

    /**
     * Get single tenant configuration (secrets masked as ••••••••)
     */
    @GetMapping("/{tenantId}/config")
    public ResponseEntity<TenantConfig> getTenantConfig(@PathVariable String tenantId) {
        return ResponseEntity.ok(tenantConfigService.getMaskedConfig(tenantId));
    }

    /**
     * Update tenant configuration. Any plaintext API tokens or SMTP passwords will be
     * automatically encrypted with AES-256 before persisting to MongoDB.
     */
    @PutMapping("/{tenantId}/config")
    public ResponseEntity<TenantConfig> updateTenantConfig(
            @PathVariable String tenantId,
            @RequestBody Map<String, Object> payload
    ) {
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
}
