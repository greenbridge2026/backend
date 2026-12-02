package com.globalisor.backend.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@NoArgsConstructor
@Document(collection = "draft_documents")
public class DraftDocument {
    @Id
    private String id;

    @Indexed
    private String requirementId;

    @Indexed
    private String clientId;

    @Indexed
    private String tenantId = "globalisor";

    private String applicationRef;
    private String companyName;
    private String templateKey;
    private String title;
    private String signerName;
    private String signerRole;
    private String fileName;
    private String docxBase64;
    private String htmlContent;

    @Indexed
    private String status = "DRAFT"; // DRAFT, SENT_FOR_SIGNATURE, SIGNED

    private Boolean edited = false;

    private String createdBy;
    private Long createdAt = System.currentTimeMillis();
    private Long updatedAt = System.currentTimeMillis();
    private Long sentAt;
    private Long signedAt;
    private String signedBy;
    private String signatureDataUrl;
    private String typedSignature;
}
