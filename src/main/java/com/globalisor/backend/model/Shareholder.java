package com.globalisor.backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Shareholder {
    private String name;
    private String type;           // "INDIVIDUAL", "CORPORATE"
    private String shareClass;     // "Ordinary", "Preference"
    private Long numberOfShares;   // e.g. 1000000
    private String currency;       // "SGD", "USD"
    private Double percentage;     // e.g. 100.0, 60.0
    private Double paidUpCapital;  // e.g. 1000000.0
    private boolean isUbo;         // true if >= 25% or controlling controller
}
