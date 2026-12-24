package com.globalisor.backend.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@Document(collection = "invoices")
public class Invoice {
    @Id
    private String id;
    @Indexed
    private String invoiceNumber;
    @Indexed
    private String tenantId = "globalisor";
    @Indexed
    private String clientId;
    private String clientName;
    private String clientEmail;
    private String clientPhone;
    private String companyName;
    private String clientType = "EXISTING"; // EXISTING or NEW
    private String onboardingId;
    private String requirementId;
    private String amount;
    private String currency = "SGD";
    private Double totalAmount;
    @Indexed
    private String status;
    private String date;
    private String dueDate;
    private String description;
    private List<InvoiceLineItem> items = new ArrayList<>();
    private String notes;
    private String paymentProvider;
    private String paymentLink;
    private String paymentMethod;
    private String paymentReference;
    private String confirmedBy;
    private Long paidAt;
    private Long emailSentAt;
    private Integer reminderCount = 0;
    private Long lastReminderSentAt;
    private List<ReminderLog> reminderHistory = new ArrayList<>();
    private Long createdAt;
    private String createdBy;

    @Data
    @NoArgsConstructor
    public static class InvoiceLineItem {
        private String serviceName;
        private String description;
        private Double amount = 0.0;
    }

    @Data
    @NoArgsConstructor
    public static class ReminderLog {
        private Integer reminderNumber;
        private Long sentAt;
        private String sentBy;
        private String recipientEmail;
        private String message;
        private boolean overdue;
    }
}
