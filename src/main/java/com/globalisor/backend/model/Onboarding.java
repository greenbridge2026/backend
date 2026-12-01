package com.globalisor.backend.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.*;

@Data
@NoArgsConstructor
@Document(collection = "onboarding")
public class Onboarding {
    @Id
    private String id;
    @Indexed
    private String clientId;
    @Indexed
    private String tenantId = "globalisor";
    private String displayClientId;
    private String clientEmail;
    private String clientName;
    private String journeyType = "LOCAL"; // LOCAL or FOREIGNER

    // Portal activation flag
    private boolean portalActivated = false;
    private Long activatedAt;
    private String activatedBy;

    // Overall onboarding status
    @Indexed
    private String status = "pending"; // pending, in_progress, submitted, under_review, approved, rejected

    // Progress percentage (0-100)
    private int progressPercent = 0;

    // Steps
    private OnboardingStep step1IndividualVerification = new OnboardingStep("individual_verification", "Individual Verification");
    private OnboardingStep step2DirectorDetails = new OnboardingStep("director_details", "Director Details");
    private OnboardingStep step3IndividualShareholder = new OnboardingStep("individual_shareholder", "Individual Shareholder Details");
    private OnboardingStep step4CorporateShareholder = new OnboardingStep("corporate_shareholder", "Corporate Shareholder Details");
    private OnboardingStep step5UBO = new OnboardingStep("ubo", "Ultimate Beneficial Owner");
    private OnboardingStep step6CorporateRep = new OnboardingStep("corporate_rep", "Corporate Representative");
    private OnboardingStep step7FinalDeclaration = new OnboardingStep("final_declaration", "Final Declaration & Consent");

    // Audit log
    private List<String> auditLogs = new ArrayList<>();

    // Dynamic steps created from admin
    private Map<String, OnboardingStep> dynamicSteps = new HashMap<>();

    public OnboardingStep getStepShareCapital() {
        if (this.dynamicSteps == null) {
            this.dynamicSteps = new HashMap<>();
        }
        if (!this.dynamicSteps.containsKey("share_capital")) {
            this.dynamicSteps.put("share_capital", new OnboardingStep("share_capital", "Share Capital Details"));
        }
        return this.dynamicSteps.get("share_capital");
    }

    private Long createdAt = System.currentTimeMillis();
    private Long updatedAt = System.currentTimeMillis();

    // Pre-ACRA Management Payment Gate
    private String paymentDecision = "NOT_SET"; // NOT_SET, COLLECT_NOW, COLLECT_LATER
    private String paymentStatus = "NOT_REQUIRED"; // NOT_REQUIRED, PENDING, PAID, DEFERRED
    private String paymentCurrency = "SGD";
    private Double paymentTotalAmount = 0.0;
    private List<PaymentLineItem> paymentItems = new ArrayList<>();
    private String paymentInvoiceId;
    private String paymentNotes;
    private String paymentDecidedBy;
    private Long paymentDecidedAt;
    private Long paymentPaidAt;
    private String paymentMethod;
    private String paymentReference;
    private String acraFilingStatus = "PENDING_REVIEW"; // PENDING_REVIEW, AWAITING_PAYMENT, READY_FOR_ACRA, FILED_WITH_ACRA

    @Data
    @NoArgsConstructor
    public static class PaymentLineItem {
        private String id;
        private String serviceName;
        private String description;
        private Double amount = 0.0;
    }

    @Data
    @NoArgsConstructor
    public static class OnboardingStep {
        private String key;
        private String title;
        private String status = "pending"; // pending, submitted, under_review, approved, rejected, additional_info_required
        private Map<String, Object> data = new HashMap<>();
        private List<DocumentUpload> documents = new ArrayList<>();
        private String reviewedBy;
        private Long reviewedAt;
        private String reviewNotes;
        private List<String> auditLogs = new ArrayList<>();

        public OnboardingStep(String key, String title) {
            this.key = key;
            this.title = title;
        }
    }

    @Data
    @NoArgsConstructor
    public static class DocumentUpload {
        private String id;
        private String type; // nric, address_proof, bizfile, constitution, cert_incorporation, etc.
        private String label;
        private String fileName;
        private String fileData; // base64 or URL
        private String mimeType;
        private String status = "pending"; // pending, approved, rejected
        private Map<String, Object> extractedData = new HashMap<>(); // OCR extracted fields
        private Long uploadedAt = System.currentTimeMillis();
        private String uploadedBy;
    }
}
