package com.globalisor.backend.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "global_entities")
@CompoundIndexes({
        @CompoundIndex(name = "global_norm_isLive_idx", def = "{'normalizedName': 1, 'isLive': 1}"),
        @CompoundIndex(name = "global_base_isLive_idx", def = "{'baseName': 1, 'isLive': 1}"),
        @CompoundIndex(name = "global_jur_idx", def = "{'jurisdiction': 1}")
})
public class GlobalEntity {

    @Id
    private String id; // Typically LEI, e.g. "254900EGH2KR5UG66O72"

    @Indexed(unique = true)
    private String lei;

    private String entityName;

    @Indexed
    private String normalizedName;

    @Indexed
    private String baseName;

    @Indexed
    private String jurisdiction; // 2-letter ISO or regional code, e.g. "US", "GB", "DE", "HK", "IN", "AU", "LU"

    private String countryCode;

    private String city;

    private String postalCode;

    private String streetAddress;

    private String entityStatus; // "ACTIVE", "INACTIVE"

    @Indexed
    private boolean isLive; // true if ACTIVE

    private String registrationStatus; // "ISSUED", "LAPSED", etc.

    private String source; // "GLEIF"

    private Date lastUpdated;
}
