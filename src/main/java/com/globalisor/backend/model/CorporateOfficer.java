package com.globalisor.backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CorporateOfficer {
    private String name;
    private String role;           // "Director", "Managing Director", "Chief Executive Officer", "Company Secretary", "Appointed Representative"
    private String nationality;    // "Singaporean", "British", "American", "Australian", etc.
    private String idNumber;       // Masked NRIC/Passport, e.g. "S****789A"
    private String appointmentDate;// "2018-05-12"
    private String status;         // "ACTIVE", "RESIGNED"
}
