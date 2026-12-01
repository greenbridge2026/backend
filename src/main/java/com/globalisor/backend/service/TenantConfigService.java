package com.globalisor.backend.service;

import com.globalisor.backend.model.Requirement;
import com.globalisor.backend.model.TenantConfig;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.repository.TenantConfigRepository;
import com.globalisor.backend.security.EncryptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.security.SecureRandom;
import java.util.*;

@Service
public class TenantConfigService {

    private static final Logger logger = LoggerFactory.getLogger(TenantConfigService.class);
    private static final String MASKED_SECRET = "••••••••";

    @Autowired
    private TenantConfigRepository tenantConfigRepository;

    @Autowired
    private RequirementRepository requirementRepository;

    @Autowired
    private EncryptionUtils encryptionUtils;

    @Autowired(required = false)
    private MongoTemplate mongoTemplate;

    @Value("${mail.host:}")
    private String defaultMailHost;

    @Value("${mail.port:587}")
    private int defaultMailPort;

    @Value("${mail.username:}")
    private String defaultMailUsername;

    @Value("${mail.password:}")
    private String defaultMailPassword;

    @Value("${mail.from:info@smartcosec.co}")
    private String defaultMailFrom;

    @Value("${mail.from-name:Globalisor Corporate Services}")
    private String defaultMailFromName;

    @PostConstruct
    public void init() {
        try {
            ensureDefaultTenantInitialized("globalisor");
            backfillLegacyTenantIds();
        } catch (Exception e) {
            logger.warn("Failed to auto-seed default globalisor tenant: {}", e.getMessage());
        }
    }

    /**
     * Backfills missing/empty tenantId fields on legacy documents to "globalisor".
     */
    public void backfillLegacyTenantIds() {
        if (mongoTemplate == null) return;
        List<String> collections = Arrays.asList("users", "requirements", "onboarding", "kyc", "tasks", "client_documents");
        Query missingTenantQuery = new Query(new Criteria().orOperator(
                Criteria.where("tenantId").exists(false),
                Criteria.where("tenantId").is(null),
                Criteria.where("tenantId").is("")
        ));
        Update setGlobalisor = new Update().set("tenantId", "globalisor");

        for (String collection : collections) {
            try {
                var result = mongoTemplate.updateMulti(missingTenantQuery, setGlobalisor, collection);
                if (result.getModifiedCount() > 0) {
                    logger.info("Backfilled tenantId='globalisor' on {} legacy records in [{}]", result.getModifiedCount(), collection);
                }
            } catch (Exception e) {
                logger.warn("Could not backfill tenantId on collection [{}]: {}", collection, e.getMessage());
            }
        }
    }

    /**
     * Initializes default Globalisor tenant if not already present.
     */
    public TenantConfig ensureDefaultTenantInitialized(String tenantId) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();

        Optional<TenantConfig> existing = tenantConfigRepository.findByTenantId(normalizedId);
        if (existing.isPresent()) {
            TenantConfig cfg = existing.get();
            if (cfg.getApiKey() == null || cfg.getApiKey().trim().isEmpty()) {
                cfg.setApiKey("sc_live_" + normalizedId + "_9f8a7b6c5d4e3f2a1b0c");
                cfg = tenantConfigRepository.save(cfg);
            }
            return cfg;
        }

        logger.info("Initializing new tenant configuration for [{}] in database...", normalizedId);

        TenantConfig.BrandingConfig branding = new TenantConfig.BrandingConfig();
        branding.setBrandName("Globalisor Corporate Services");
        branding.setPortalBaseUrl("http://localhost:5173");
        branding.setSupportEmail("info@globalisor.com");
        branding.setFooterText("SmartCoSec Multi-Tenant Corporate Management Software");

        String encryptedDefaultPassword = null;
        if (defaultMailPassword != null && !defaultMailPassword.trim().isEmpty()) {
            try {
                encryptedDefaultPassword = encryptionUtils.encryptStrong(defaultMailPassword.trim());
            } catch (Exception e) {
                logger.warn("Could not encrypt default mail password: {}", e.getMessage());
            }
        }

        TenantConfig.EmailConfig emailConfig = new TenantConfig.EmailConfig();
        emailConfig.setEnabled(true);
        emailConfig.setSmtpHost(defaultMailHost != null && !defaultMailHost.isEmpty() ? defaultMailHost : "smtp.office365.com");
        emailConfig.setSmtpPort(defaultMailPort > 0 ? defaultMailPort : 587);
        emailConfig.setSmtpUsername(defaultMailUsername != null && !defaultMailUsername.isEmpty() ? defaultMailUsername : "info@globalisor.com");
        emailConfig.setEncryptedSmtpPassword(encryptedDefaultPassword);
        emailConfig.setFromEmail(defaultMailFrom != null && !defaultMailFrom.isEmpty() ? defaultMailFrom : "info@smartcosec.co");
        emailConfig.setFromName(defaultMailFromName != null && !defaultMailFromName.isEmpty() ? defaultMailFromName : "Globalisor Corporate Services");

        Map<String, String> defaultBank = new HashMap<>();
        defaultBank.put("bankName", "DBS Bank Singapore");
        defaultBank.put("accountName", "Globalisor Corporate Services Pte. Ltd.");
        defaultBank.put("currency", "SGD");

        TenantConfig.PaymentGatewayConfig paymentGateway = new TenantConfig.PaymentGatewayConfig();
        paymentGateway.setEnabled(true);
        paymentGateway.setProvider("WISE");
        paymentGateway.setEnvironment("LIVE");
        paymentGateway.setCurrency("SGD");
        paymentGateway.setPaymentHandleUrl("https://wise.com/pay/me/globalisor");
        paymentGateway.setBankDetails(defaultBank);

        TenantConfig config = new TenantConfig();
        config.setTenantId(normalizedId);
        config.setApiKey("sc_live_" + normalizedId + "_9f8a7b6c5d4e3f2a1b0c");
        config.setTenantName("Globalisor Corporate Services");
        config.setStatus("ACTIVE");
        config.setBranding(branding);
        config.setEmailConfig(emailConfig);
        config.setPaymentGateway(paymentGateway);
        config.setCreatedAt(new Date());
        config.setUpdatedAt(new Date());

        return tenantConfigRepository.save(config);
    }

    /**
     * Retrieves decrypted configuration for internal service execution (Email sending, Wise API calls).
     */
    public TenantConfig getDecryptedConfig(String tenantId) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
        TenantConfig config = ensureDefaultTenantInitialized(normalizedId);

        TenantConfig decrypted = copyConfig(config);

        if (decrypted.getEmailConfig() != null && decrypted.getEmailConfig().getEncryptedSmtpPassword() != null) {
            try {
                String plain = encryptionUtils.decryptStrong(decrypted.getEmailConfig().getEncryptedSmtpPassword());
                decrypted.getEmailConfig().setEncryptedSmtpPassword(plain);
            } catch (Exception e) {
                logger.error("Failed to decrypt SMTP password for tenant [{}]: {}", normalizedId, e.getMessage());
            }
        }

        if (decrypted.getPaymentGateway() != null) {
            if (decrypted.getPaymentGateway().getEncryptedApiToken() != null) {
                try {
                    String plainToken = encryptionUtils.decryptStrong(decrypted.getPaymentGateway().getEncryptedApiToken());
                    decrypted.getPaymentGateway().setEncryptedApiToken(plainToken);
                } catch (Exception e) {
                    logger.error("Failed to decrypt Wise API Token for tenant [{}]: {}", normalizedId, e.getMessage());
                }
            }

            if (decrypted.getPaymentGateway().getEncryptedWebhookSecret() != null) {
                try {
                    String plainWebhook = encryptionUtils.decryptStrong(decrypted.getPaymentGateway().getEncryptedWebhookSecret());
                    decrypted.getPaymentGateway().setEncryptedWebhookSecret(plainWebhook);
                } catch (Exception e) {
                    logger.error("Failed to decrypt Webhook secret for tenant [{}]: {}", normalizedId, e.getMessage());
                }
            }
        }

        return decrypted;
    }

    /**
     * Retrieves masked configuration for safe display in Admin Web UI.
     */
    public TenantConfig getMaskedConfig(String tenantId) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
        TenantConfig config = ensureDefaultTenantInitialized(normalizedId);

        TenantConfig masked = copyConfig(config);

        if (masked.getEmailConfig() != null && masked.getEmailConfig().getEncryptedSmtpPassword() != null && !masked.getEmailConfig().getEncryptedSmtpPassword().isEmpty()) {
            masked.getEmailConfig().setEncryptedSmtpPassword(MASKED_SECRET);
        }

        if (masked.getPaymentGateway() != null) {
            if (masked.getPaymentGateway().getEncryptedApiToken() != null && !masked.getPaymentGateway().getEncryptedApiToken().isEmpty()) {
                masked.getPaymentGateway().setEncryptedApiToken(MASKED_SECRET);
            }
            if (masked.getPaymentGateway().getEncryptedWebhookSecret() != null && !masked.getPaymentGateway().getEncryptedWebhookSecret().isEmpty()) {
                masked.getPaymentGateway().setEncryptedWebhookSecret(MASKED_SECRET);
            }
        }

        return masked;
    }

    /**
     * Saves or updates tenant config, securely encrypting any updated plaintext secrets.
     */
    public TenantConfig saveTenantConfig(String tenantId, TenantConfig updateRequest) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
        TenantConfig existing = ensureDefaultTenantInitialized(normalizedId);

        if (updateRequest.getTenantName() != null) existing.setTenantName(updateRequest.getTenantName());
        if (updateRequest.getStatus() != null) existing.setStatus(updateRequest.getStatus());
        if (updateRequest.getBranding() != null) existing.setBranding(updateRequest.getBranding());

        // Update Email Config
        if (updateRequest.getEmailConfig() != null) {
            TenantConfig.EmailConfig newEmail = updateRequest.getEmailConfig();
            TenantConfig.EmailConfig currentEmail = existing.getEmailConfig() != null ? existing.getEmailConfig() : new TenantConfig.EmailConfig();

            currentEmail.setEnabled(newEmail.isEnabled());
            if (newEmail.getSmtpHost() != null) currentEmail.setSmtpHost(newEmail.getSmtpHost());
            if (newEmail.getSmtpPort() > 0) currentEmail.setSmtpPort(newEmail.getSmtpPort());
            if (newEmail.getSmtpUsername() != null) currentEmail.setSmtpUsername(newEmail.getSmtpUsername());
            if (newEmail.getFromEmail() != null) currentEmail.setFromEmail(newEmail.getFromEmail());
            if (newEmail.getFromName() != null) currentEmail.setFromName(newEmail.getFromName());

            // If a new password is provided (and not the masked string), encrypt it!
            String submittedPassword = newEmail.getEncryptedSmtpPassword();
            if (submittedPassword != null && !submittedPassword.trim().isEmpty() && !submittedPassword.equals(MASKED_SECRET)) {
                currentEmail.setEncryptedSmtpPassword(encryptionUtils.encryptStrong(submittedPassword.trim()));
                logger.info("Successfully encrypted new SMTP password for tenant [{}]", normalizedId);
            }

            existing.setEmailConfig(currentEmail);
        }

        // Update Payment Gateway Config
        if (updateRequest.getPaymentGateway() != null) {
            TenantConfig.PaymentGatewayConfig newPg = updateRequest.getPaymentGateway();
            TenantConfig.PaymentGatewayConfig currentPg = existing.getPaymentGateway() != null ? existing.getPaymentGateway() : new TenantConfig.PaymentGatewayConfig();

            currentPg.setEnabled(newPg.isEnabled());
            if (newPg.getProvider() != null) currentPg.setProvider(newPg.getProvider());
            if (newPg.getEnvironment() != null) currentPg.setEnvironment(newPg.getEnvironment());
            if (newPg.getCurrency() != null) currentPg.setCurrency(newPg.getCurrency());
            if (newPg.getBusinessProfileId() != null) currentPg.setBusinessProfileId(newPg.getBusinessProfileId());
            if (newPg.getPaymentHandleUrl() != null) currentPg.setPaymentHandleUrl(newPg.getPaymentHandleUrl());
            if (newPg.getPayNowUen() != null) currentPg.setPayNowUen(newPg.getPayNowUen());
            if (newPg.getBankDetails() != null) currentPg.setBankDetails(newPg.getBankDetails());

            // If a new API Token is submitted (and not the masked string), encrypt it!
            String submittedToken = newPg.getEncryptedApiToken();
            if (submittedToken != null && !submittedToken.trim().isEmpty() && !submittedToken.equals(MASKED_SECRET)) {
                currentPg.setEncryptedApiToken(encryptionUtils.encryptStrong(submittedToken.trim()));
                logger.info("Successfully encrypted new Wise API Token for tenant [{}]", normalizedId);
            }

            String submittedWebhook = newPg.getEncryptedWebhookSecret();
            if (submittedWebhook != null && !submittedWebhook.trim().isEmpty() && !submittedWebhook.equals(MASKED_SECRET)) {
                currentPg.setEncryptedWebhookSecret(encryptionUtils.encryptStrong(submittedWebhook.trim()));
                logger.info("Successfully encrypted new Webhook Secret for tenant [{}]", normalizedId);
            }

            existing.setPaymentGateway(currentPg);
        }

        existing.setUpdatedAt(new Date());
        TenantConfig saved = tenantConfigRepository.save(existing);
        logger.info("Saved updated multi-tenant configuration for [{}] in MongoDB Atlas", normalizedId);
        return getMaskedConfig(normalizedId);
    }

    /**
     * Saves or updates tenant config from a flexible JSON Map payload.
     */
    public TenantConfig saveTenantConfigFromMap(String tenantId, Map<String, Object> payload) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
        TenantConfig existing = ensureDefaultTenantInitialized(normalizedId);

        if (payload.containsKey("tenantName") && payload.get("tenantName") != null) {
            existing.setTenantName(payload.get("tenantName").toString());
        }
        if (payload.containsKey("status") && payload.get("status") != null) {
            existing.setStatus(payload.get("status").toString());
        }

        if (payload.containsKey("branding") && payload.get("branding") instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> b = (Map<String, Object>) payload.get("branding");
            TenantConfig.BrandingConfig branding = existing.getBranding() != null ? existing.getBranding() : new TenantConfig.BrandingConfig();
            if (b.get("brandName") != null) branding.setBrandName(b.get("brandName").toString());
            if (b.get("portalBaseUrl") != null) branding.setPortalBaseUrl(b.get("portalBaseUrl").toString());
            if (b.get("supportEmail") != null) branding.setSupportEmail(b.get("supportEmail").toString());
            if (b.get("footerText") != null) branding.setFooterText(b.get("footerText").toString());
            if (b.get("logoUrl") != null) branding.setLogoUrl(b.get("logoUrl").toString());
            existing.setBranding(branding);
        }

        if (payload.containsKey("emailConfig") && payload.get("emailConfig") instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> ec = (Map<String, Object>) payload.get("emailConfig");
            TenantConfig.EmailConfig emailConfig = existing.getEmailConfig() != null ? existing.getEmailConfig() : new TenantConfig.EmailConfig();
            if (ec.containsKey("enabled")) emailConfig.setEnabled(Boolean.parseBoolean(ec.get("enabled").toString()));
            if (ec.get("smtpHost") != null) emailConfig.setSmtpHost(ec.get("smtpHost").toString());
            if (ec.get("smtpPort") != null) emailConfig.setSmtpPort(Integer.parseInt(ec.get("smtpPort").toString()));
            if (ec.get("smtpUsername") != null) emailConfig.setSmtpUsername(ec.get("smtpUsername").toString());
            if (ec.get("fromEmail") != null) emailConfig.setFromEmail(ec.get("fromEmail").toString());
            if (ec.get("fromName") != null) emailConfig.setFromName(ec.get("fromName").toString());

            String submittedPass = ec.get("encryptedSmtpPassword") != null ? ec.get("encryptedSmtpPassword").toString() : null;
            if (submittedPass != null && !submittedPass.trim().isEmpty() && !submittedPass.equals(MASKED_SECRET)) {
                emailConfig.setEncryptedSmtpPassword(encryptionUtils.encryptStrong(submittedPass.trim()));
                logger.info("Encrypted new SMTP password for tenant [{}]", normalizedId);
            }
            existing.setEmailConfig(emailConfig);
        }

        if (payload.containsKey("paymentGateway") && payload.get("paymentGateway") instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> pg = (Map<String, Object>) payload.get("paymentGateway");
            TenantConfig.PaymentGatewayConfig paymentGateway = existing.getPaymentGateway() != null ? existing.getPaymentGateway() : new TenantConfig.PaymentGatewayConfig();
            if (pg.containsKey("enabled")) paymentGateway.setEnabled(Boolean.parseBoolean(pg.get("enabled").toString()));
            if (pg.get("provider") != null) paymentGateway.setProvider(pg.get("provider").toString());
            if (pg.get("environment") != null) paymentGateway.setEnvironment(pg.get("environment").toString());
            if (pg.get("currency") != null) paymentGateway.setCurrency(pg.get("currency").toString());
            if (pg.get("businessProfileId") != null) paymentGateway.setBusinessProfileId(pg.get("businessProfileId").toString());
            if (pg.get("paymentHandleUrl") != null) paymentGateway.setPaymentHandleUrl(pg.get("paymentHandleUrl").toString());
            if (pg.get("payNowUen") != null) paymentGateway.setPayNowUen(pg.get("payNowUen").toString());
            if (pg.get("bankDetails") instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> rawBank = (Map<String, Object>) pg.get("bankDetails");
                Map<String, String> bank = new HashMap<>();
                rawBank.forEach((k, v) -> bank.put(k, v != null ? v.toString() : ""));
                paymentGateway.setBankDetails(bank);
            }

            String submittedToken = pg.get("encryptedApiToken") != null ? pg.get("encryptedApiToken").toString() : null;
            if (submittedToken != null && !submittedToken.trim().isEmpty() && !submittedToken.equals(MASKED_SECRET)) {
                paymentGateway.setEncryptedApiToken(encryptionUtils.encryptStrong(submittedToken.trim()));
                logger.info("Encrypted new Wise API Token for tenant [{}]", normalizedId);
            }

            String submittedWebhook = pg.get("encryptedWebhookSecret") != null ? pg.get("encryptedWebhookSecret").toString() : null;
            if (submittedWebhook != null && !submittedWebhook.trim().isEmpty() && !submittedWebhook.equals(MASKED_SECRET)) {
                paymentGateway.setEncryptedWebhookSecret(encryptionUtils.encryptStrong(submittedWebhook.trim()));
                logger.info("Encrypted new Webhook Secret for tenant [{}]", normalizedId);
            }
            existing.setPaymentGateway(paymentGateway);
        }

        existing.setUpdatedAt(new Date());
        tenantConfigRepository.save(existing);
        logger.info("Saved updated multi-tenant configuration for [{}] via Map payload", normalizedId);
        return getMaskedConfig(normalizedId);
    }

    public List<TenantConfig> listAllTenantsMasked() {
        List<TenantConfig> all = tenantConfigRepository.findAll();
        List<TenantConfig> masked = new ArrayList<>();
        for (TenantConfig c : all) {
            masked.add(getMaskedConfig(c.getTenantId()));
        }
        return masked;
    }

    private TenantConfig copyConfig(TenantConfig source) {
        if (source == null) return null;
        TenantConfig copy = new TenantConfig();
        copy.setId(source.getId());
        copy.setTenantId(source.getTenantId());
        copy.setApiKey(source.getApiKey());
        copy.setTenantName(source.getTenantName());
        copy.setStatus(source.getStatus());

        if (source.getBranding() != null) {
            TenantConfig.BrandingConfig b = new TenantConfig.BrandingConfig();
            b.setBrandName(source.getBranding().getBrandName());
            b.setPortalBaseUrl(source.getBranding().getPortalBaseUrl());
            b.setSupportEmail(source.getBranding().getSupportEmail());
            b.setFooterText(source.getBranding().getFooterText());
            b.setLogoUrl(source.getBranding().getLogoUrl());
            copy.setBranding(b);
        }

        if (source.getEmailConfig() != null) {
            TenantConfig.EmailConfig e = new TenantConfig.EmailConfig();
            e.setEnabled(source.getEmailConfig().isEnabled());
            e.setSmtpHost(source.getEmailConfig().getSmtpHost());
            e.setSmtpPort(source.getEmailConfig().getSmtpPort());
            e.setSmtpUsername(source.getEmailConfig().getSmtpUsername());
            e.setEncryptedSmtpPassword(source.getEmailConfig().getEncryptedSmtpPassword());
            e.setFromEmail(source.getEmailConfig().getFromEmail());
            e.setFromName(source.getEmailConfig().getFromName());
            copy.setEmailConfig(e);
        }

        if (source.getPaymentGateway() != null) {
            TenantConfig.PaymentGatewayConfig p = new TenantConfig.PaymentGatewayConfig();
            p.setEnabled(source.getPaymentGateway().isEnabled());
            p.setProvider(source.getPaymentGateway().getProvider());
            p.setEnvironment(source.getPaymentGateway().getEnvironment());
            p.setCurrency(source.getPaymentGateway().getCurrency());
            p.setBusinessProfileId(source.getPaymentGateway().getBusinessProfileId());
            p.setPaymentHandleUrl(source.getPaymentGateway().getPaymentHandleUrl());
            p.setPayNowUen(source.getPaymentGateway().getPayNowUen());
            p.setEncryptedApiToken(source.getPaymentGateway().getEncryptedApiToken());
            p.setEncryptedWebhookSecret(source.getPaymentGateway().getEncryptedWebhookSecret());
            p.setBankDetails(source.getPaymentGateway().getBankDetails() != null ? new HashMap<>(source.getPaymentGateway().getBankDetails()) : new HashMap<>());
            copy.setPaymentGateway(p);
        }

        copy.setCreatedAt(source.getCreatedAt());
        copy.setUpdatedAt(source.getUpdatedAt());
        return copy;
    }

    /**
     * Generates a cryptographically random live API key for a tenant.
     */
    public String generateSecureApiKey(String tenantId) {
        String cleanTenant = (tenantId == null || tenantId.trim().isEmpty()) ? "tenant" : tenantId.trim().toLowerCase().replaceAll("[^a-z0-9]", "");
        byte[] bytes = new byte[12];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder("sc_live_" + cleanTenant + "_");
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * Super Admin: Provision a brand new tenant organization with isolated API keys & branding.
     */
    public TenantConfig createTenant(Map<String, Object> payload) {
        if (payload == null || !payload.containsKey("tenantId") || payload.get("tenantId") == null) {
            throw new IllegalArgumentException("Tenant ID is required.");
        }
        String tenantId = payload.get("tenantId").toString().trim().toLowerCase().replaceAll("[^a-z0-9_-]", "");
        if (tenantId.isEmpty()) {
            throw new IllegalArgumentException("Invalid Tenant ID.");
        }
        if (tenantConfigRepository.findByTenantId(tenantId).isPresent()) {
            throw new IllegalArgumentException("Tenant with ID '" + tenantId + "' already exists.");
        }

        String tenantName = payload.getOrDefault("tenantName", tenantId).toString().trim();
        String status = payload.getOrDefault("status", "ACTIVE").toString().trim().toUpperCase();

        TenantConfig config = new TenantConfig();
        config.setTenantId(tenantId);
        config.setTenantName(tenantName);
        config.setStatus(status.equals("SUSPENDED") ? "SUSPENDED" : "ACTIVE");
        config.setApiKey(generateSecureApiKey(tenantId));
        config.setCreatedAt(new Date());
        config.setUpdatedAt(new Date());

        // Branding
        TenantConfig.BrandingConfig branding = new TenantConfig.BrandingConfig();
        branding.setBrandName(tenantName);
        if (payload.containsKey("portalBaseUrl") && payload.get("portalBaseUrl") != null && !payload.get("portalBaseUrl").toString().trim().isEmpty()) {
            branding.setPortalBaseUrl(payload.get("portalBaseUrl").toString().trim());
        } else {
            branding.setPortalBaseUrl("https://" + tenantId + ".smartcosec.com");
        }
        if (payload.containsKey("supportEmail") && payload.get("supportEmail") != null && !payload.get("supportEmail").toString().trim().isEmpty()) {
            branding.setSupportEmail(payload.get("supportEmail").toString().trim());
        } else {
            branding.setSupportEmail("support@" + tenantId + ".com");
        }
        branding.setFooterText(tenantName + " · Powered by SmartCoSec Enterprise Cloud");
        config.setBranding(branding);

        // Email Config
        TenantConfig.EmailConfig emailConfig = new TenantConfig.EmailConfig();
        emailConfig.setEnabled(true);
        emailConfig.setFromName(tenantName);
        if (payload.containsKey("fromEmail") && payload.get("fromEmail") != null && !payload.get("fromEmail").toString().trim().isEmpty()) {
            emailConfig.setFromEmail(payload.get("fromEmail").toString().trim());
        } else {
            emailConfig.setFromEmail("notifications@" + tenantId + ".com");
        }
        emailConfig.setSmtpHost("smtp.office365.com");
        emailConfig.setSmtpPort(587);
        config.setEmailConfig(emailConfig);

        // Payment Gateway
        TenantConfig.PaymentGatewayConfig paymentGateway = new TenantConfig.PaymentGatewayConfig();
        paymentGateway.setEnabled(false);
        paymentGateway.setProvider("WISE");
        paymentGateway.setEnvironment("SANDBOX");
        paymentGateway.setCurrency("SGD");
        config.setPaymentGateway(paymentGateway);

        TenantConfig saved = tenantConfigRepository.save(config);
        logger.info("Successfully provisioned new tenant [{}] with API Key", tenantId);
        return saved;
    }

    /**
     * Super Admin: Rotate / Regenerate a tenant's API secret key.
     */
    public Map<String, String> regenerateApiKey(String tenantId) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
        TenantConfig config = ensureDefaultTenantInitialized(normalizedId);

        String newKey = generateSecureApiKey(normalizedId);
        config.setApiKey(newKey);
        config.setUpdatedAt(new Date());
        tenantConfigRepository.save(config);

        logger.info("Regenerated API Key for tenant [{}]", normalizedId);
        Map<String, String> res = new HashMap<>();
        res.put("tenantId", normalizedId);
        res.put("apiKey", newKey);
        return res;
    }

    /**
     * Super Admin: Toggle tenant status (ACTIVE vs SUSPENDED).
     */
    public TenantConfig updateTenantStatus(String tenantId, String status) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
        TenantConfig config = ensureDefaultTenantInitialized(normalizedId);

        String normalizedStatus = (status != null && status.equalsIgnoreCase("SUSPENDED")) ? "SUSPENDED" : "ACTIVE";
        if ("globalisor".equalsIgnoreCase(normalizedId) && "SUSPENDED".equalsIgnoreCase(normalizedStatus)) {
            throw new IllegalArgumentException("The primary platform tenant 'globalisor' cannot be suspended.");
        }

        config.setStatus(normalizedStatus);
        config.setUpdatedAt(new Date());
        tenantConfigRepository.save(config);
        logger.info("Updated tenant [{}] status to [{}]", normalizedId, normalizedStatus);
        return getMaskedConfig(normalizedId);
    }

    /**
     * Super Admin: Delete a tenant completely (protects globalisor).
     */
    public void deleteTenant(String tenantId) {
        String normalizedId = (tenantId == null || tenantId.trim().isEmpty()) ? "" : tenantId.trim().toLowerCase();
        if ("globalisor".equalsIgnoreCase(normalizedId)) {
            throw new IllegalArgumentException("Primary root tenant 'globalisor' cannot be deleted.");
        }
        Optional<TenantConfig> opt = tenantConfigRepository.findByTenantId(normalizedId);
        if (opt.isPresent()) {
            tenantConfigRepository.delete(opt.get());
            logger.info("Deleted tenant [{}] from system", normalizedId);
        } else {
            throw new IllegalArgumentException("Tenant '" + normalizedId + "' not found.");
        }
    }

    /**
     * Super Admin: Real-time telemetry, cross-tenant ingestion volumes, and activity stream.
     */
    public Map<String, Object> getSuperAdminAnalytics() {
        List<TenantConfig> allTenants = tenantConfigRepository.findAll();
        long activeCount = allTenants.stream().filter(t -> "ACTIVE".equalsIgnoreCase(t.getStatus())).count();
        long suspendedCount = allTenants.stream().filter(t -> "SUSPENDED".equalsIgnoreCase(t.getStatus())).count();

        List<Requirement> allReqs = requirementRepository.findAll();
        long totalApplications = allReqs.size();

        // Calculate per-tenant counts
        Map<String, Long> appCountByTenant = new HashMap<>();
        for (Requirement r : allReqs) {
            String tId = r.getTenantId();
            if (tId == null && r.getData() != null && r.getData().get("tenantId") != null) {
                tId = r.getData().get("tenantId").toString();
            }
            if (tId == null || tId.trim().isEmpty()) {
                tId = "globalisor";
            }
            tId = tId.trim().toLowerCase();
            appCountByTenant.put(tId, appCountByTenant.getOrDefault(tId, 0L) + 1);
        }

        // Build enriched tenant list with application counts
        List<Map<String, Object>> enrichedTenants = new ArrayList<>();
        for (TenantConfig tc : allTenants) {
            Map<String, Object> item = new HashMap<>();
            item.put("tenantId", tc.getTenantId());
            item.put("tenantName", tc.getTenantName());
            item.put("status", tc.getStatus());
            item.put("apiKey", tc.getApiKey());
            item.put("branding", tc.getBranding());
            item.put("createdAt", tc.getCreatedAt());
            item.put("updatedAt", tc.getUpdatedAt());
            item.put("applicationCount", appCountByTenant.getOrDefault(tc.getTenantId().toLowerCase(), 0L));
            enrichedTenants.add(item);
        }

        // Sort applications by updatedAt or createdAt desc for recent activity feed
        allReqs.sort((a, b) -> {
            Date d1 = a.getUpdatedAt() != null ? a.getUpdatedAt() : (a.getCreatedAt() != null ? a.getCreatedAt() : new Date(0));
            Date d2 = b.getUpdatedAt() != null ? b.getUpdatedAt() : (b.getCreatedAt() != null ? b.getCreatedAt() : new Date(0));
            return d2.compareTo(d1);
        });

        List<Map<String, Object>> recentActivities = new ArrayList<>();
        int limit = Math.min(allReqs.size(), 30);
        for (int i = 0; i < limit; i++) {
            Requirement req = allReqs.get(i);
            Map<String, Object> act = new HashMap<>();
            act.put("id", req.getId());
            act.put("referenceNo", req.getApplicationReferenceNo() != null ? req.getApplicationReferenceNo() : "APP-" + req.getId());
            
            String tId = req.getTenantId();
            if (tId == null && req.getData() != null && req.getData().get("tenantId") != null) {
                tId = req.getData().get("tenantId").toString();
            }
            if (tId == null || tId.trim().isEmpty()) tId = "globalisor";
            act.put("tenantId", tId.toLowerCase());
            act.put("status", req.getStatus());
            act.put("updatedAt", req.getUpdatedAt() != null ? req.getUpdatedAt() : req.getCreatedAt());

            String companyName = "Incorporation Submission";
            String contactEmail = "";
            boolean isApiSubmission = false;

            if (req.getData() != null) {
                if (req.getData().get("companyName") != null) {
                    companyName = req.getData().get("companyName").toString();
                } else if (req.getData().get("names") instanceof List) {
                    List<?> names = (List<?>) req.getData().get("names");
                    if (!names.isEmpty() && names.get(0) != null) companyName = names.get(0).toString();
                }
                if (req.getData().get("email") != null) {
                    contactEmail = req.getData().get("email").toString();
                }
                if (Boolean.TRUE.equals(req.getData().get("authHeaderProvided")) || "api".equalsIgnoreCase(String.valueOf(req.getData().get("source")))) {
                    isApiSubmission = true;
                }
            }
            act.put("companyName", companyName);
            act.put("contactEmail", contactEmail);
            act.put("isApiSubmission", isApiSubmission);
            recentActivities.add(act);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("totalTenants", allTenants.size());
        result.put("activeTenants", activeCount);
        result.put("suspendedTenants", suspendedCount);
        result.put("totalApplications", totalApplications);
        result.put("appCountByTenant", appCountByTenant);
        result.put("tenants", enrichedTenants);
        result.put("recentActivities", recentActivities);
        return result;
    }
}
