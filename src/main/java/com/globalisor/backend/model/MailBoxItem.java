package com.globalisor.backend.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@NoArgsConstructor
@Document(collection = "mailbox_items")
public class MailBoxItem {
    @Id
    private String id;
    @Indexed
    private String mailRef;
    @Indexed
    private String tenantId = "globalisor";
    @Indexed
    private String clientId;
    private String companyName;
    private String clientName;
    private String clientEmail;

    private String senderName;
    private String mailType = "General"; // Government / Statutory, Tax / IRAS, Bank / Financial, Legal / Notice, Courier / Parcel, General
    private String subject;
    private String receivedDate;
    private String notes;

    private String fileName;
    private String contentType;
    private Long fileSize;
    private String gcsBucket;
    private String gcsBlobName;

    @Indexed
    private String status = "UNREAD"; // UNREAD, READ, FORWARDED
    private Long readAt;
    private Long emailSentAt;
    private String uploadedBy;
    private Long createdAt;
}
