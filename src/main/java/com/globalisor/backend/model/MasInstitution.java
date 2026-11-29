package com.globalisor.backend.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@Document(collection = "mas_institutions")
public class MasInstitution {

    @Id
    private String id; // e.g. "MAS-FID-100X100"

    @Indexed
    private String institutionName;

    @Indexed
    private String normalizedName;

    @Indexed
    private String uen;

    private String address;

    private String postalCode;

    private String phoneNumber;

    private String website;

    @Indexed
    private String sector; // Payments, Banking, Capital Markets, Financial Advisory, Insurance, Trust

    @Indexed
    private String licenceType; // e.g., Major Payment Institution, CMS Licensee, Local Bank

    @Builder.Default
    private List<String> activities = new ArrayList<>();

    @Builder.Default
    private List<String> subActivities = new ArrayList<>();

    @Builder.Default
    private List<CorporateOfficer> officers = new ArrayList<>();

    @Builder.Default
    private List<Shareholder> shareholders = new ArrayList<>();

    private String paidUpCapital;

    private String issuedCapital;

    @Builder.Default
    private List<String> beneficialOwners = new ArrayList<>();

    private String status; // LICENSED, REGISTERED, EXEMPT

    private String source; // MAS-FID

    private String sourceUrl;

    private Date lastUpdated;

    private Date createdAt;
}
