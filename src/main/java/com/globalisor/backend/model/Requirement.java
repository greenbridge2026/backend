package com.globalisor.backend.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Date;
import java.util.HashMap;

@Data
@NoArgsConstructor
@Document(collection = "requirements")
public class Requirement {
    @Id
    private String id;
    @Indexed
    private String userId;
    @Indexed
    private String status = "pending";
    @Indexed
    private String applicationReferenceNo;
    @Indexed
    private String tenantId = "globalisor";
    private String staff = "Unassigned";
    @Indexed
    private String assignedStaffId;
    private String assignedStaffName;
    private String reviewedBy;
    private Date reviewedAt;
    private String rejectionReason;
    private Date createdAt = new Date();
    private Date updatedAt = new Date();
    private Map<String, Map<String, Object>> sectionStatuses = new HashMap<>();
    private Map<String, Object> data;
    
    // ComplianceBox Integration Fields
    @Indexed
    private Boolean complianceBoxSynced = false;
    private String complianceBoxSyncedAt;
    private String complianceBoxClientName;
    private String complianceBoxContactPerson;

    // Pre-ACRA Management Payment Gate (Operations -> Applications)
    private String paymentDecision = "NOT_SET"; // NOT_SET, COLLECT_NOW, COLLECT_LATER
    private String paymentStatus = "NOT_REQUIRED"; // NOT_REQUIRED, PENDING, PAID, DEFERRED
    private String paymentCurrency = "SGD";
    private Double paymentTotalAmount = 0.0;
    private List<Onboarding.PaymentLineItem> paymentItems = new ArrayList<>();
    private String paymentInvoiceId;
    private String paymentNotes;
    private String paymentDecidedBy;
    private Long paymentDecidedAt;
    private Long paymentPaidAt;
    private String paymentMethod;
    private String paymentReference;
    private String acraFilingStatus = "PENDING_REVIEW"; // PENDING_REVIEW, AWAITING_PAYMENT, READY_FOR_ACRA, FILED_WITH_ACRA

    public Requirement(String userId, Map<String, Object> data) {
        this.userId = userId;
        this.data = data;
        this.createdAt = new Date();
        this.updatedAt = new Date();
    }
}
