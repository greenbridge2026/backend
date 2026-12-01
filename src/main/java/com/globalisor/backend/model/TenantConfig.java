package com.globalisor.backend.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "tenant_configs")
public class TenantConfig {

    @Id
    private String id;

    @Indexed(unique = true)
    private String tenantId; // e.g. "globalisor", "smartaudit", "acmecorp"

    @Indexed
    private String apiKey; // e.g. "sc_live_globalisor_9f8a7b6c5d4e3f2a1b0c"

    private String tenantName = "Globalisor Corporate Services";
    private String status = "ACTIVE"; // "ACTIVE", "INACTIVE", "SUSPENDED"

    private BrandingConfig branding = new BrandingConfig();
    private EmailConfig emailConfig = new EmailConfig();
    private PaymentGatewayConfig paymentGateway = new PaymentGatewayConfig();

    private Date createdAt = new Date();
    private Date updatedAt = new Date();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BrandingConfig {
        private String brandName = "Globalisor Corporate Services";
        private String portalBaseUrl = "http://localhost:5173";
        private String supportEmail = "info@globalisor.com";
        private String footerText = "SmartCoSec Multi-Tenant Corporate Management Software";
        private String logoUrl;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EmailConfig {
        private boolean enabled = true;
        private String smtpHost = "smtp.office365.com";
        private int smtpPort = 587;
        private String smtpUsername = "info@globalisor.com";

        /**
         * Encrypted with AES-256 using EncryptionUtils
         */
        private String encryptedSmtpPassword;

        private String fromEmail = "info@globalisor.com";
        private String fromName = "Globalisor Corporate Services";
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PaymentGatewayConfig {
        private boolean enabled = true;
        private String provider = "WISE"; // "WISE", "STRIPE", "HITPAY"
        private String environment = "LIVE"; // "SANDBOX", "LIVE"
        private String currency = "SGD";

        private String businessProfileId;
        private String paymentHandleUrl = "https://wise.com/pay/me/globalisor";
        private String payNowUen;

        /**
         * Encrypted with AES-256 using EncryptionUtils
         */
        private String encryptedApiToken;
        private String encryptedWebhookSecret;

        private Map<String, String> bankDetails = new HashMap<>();
    }
}
