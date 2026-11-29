package com.globalisor.backend.controller;

import com.globalisor.backend.model.AmlWatchlistRecord;
import com.globalisor.backend.model.MasInstitution;
import com.globalisor.backend.repository.AmlWatchlistRepository;
import com.globalisor.backend.repository.MasInstitutionRepository;
import com.globalisor.backend.service.MasDataIngestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/mas")
@CrossOrigin(origins = "*")
@RequiredArgsConstructor
public class MasWarehouseController {

    private final MasInstitutionRepository masInstitutionRepository;
    private final AmlWatchlistRepository amlWatchlistRepository;
    private final MasDataIngestionService masDataIngestionService;
    private final com.globalisor.backend.service.CorporateProfileEnrichmentService corporateProfileEnrichmentService;

    /**
     * Search & Filter MAS Regulated Financial Institutions
     */
    @GetMapping("/institutions")
    public ResponseEntity<Page<MasInstitution>> searchInstitutions(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sector,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "institutionName"));

        if (q != null && !q.trim().isEmpty()) {
            String term = q.trim();
            if (sector != null && !sector.trim().isEmpty() && !sector.equalsIgnoreCase("ALL")) {
                return ResponseEntity.ok(masInstitutionRepository.searchInstitutionsBySector(term, sector.trim(), pageable));
            }
            return ResponseEntity.ok(masInstitutionRepository.searchInstitutions(term, pageable));
        }

        if (sector != null && !sector.trim().isEmpty() && !sector.equalsIgnoreCase("ALL")) {
            return ResponseEntity.ok(masInstitutionRepository.findBySectorIgnoreCase(sector.trim(), pageable));
        }

        return ResponseEntity.ok(masInstitutionRepository.findAll(pageable));
    }

    /**
     * Get single institution by ID with enriched Directors, Shareholders & Capital details
     */
    @GetMapping("/institutions/{id}")
    public ResponseEntity<?> getInstitutionById(@PathVariable String id) {
        return masInstitutionRepository.findById(id)
                .map(inst -> ResponseEntity.ok(corporateProfileEnrichmentService.enrichInstitution(inst)))
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Explicitly trigger corporate governance & directorship enrichment
     */
    @PostMapping("/institutions/{id}/enrich")
    public ResponseEntity<?> enrichInstitution(@PathVariable String id) {
        return masInstitutionRepository.findById(id)
                .map(inst -> ResponseEntity.ok(corporateProfileEnrichmentService.enrichInstitution(inst)))
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Parse raw ACRA Bizfile+ Business Profile extract to populate Directors & Cap Table
     */
    @PostMapping("/bizfile/parse")
    public ResponseEntity<?> parseBizfile(@RequestBody Map<String, String> payload) {
        String text = payload.getOrDefault("text", "");
        return ResponseEntity.ok(corporateProfileEnrichmentService.parseBizfileText(text));
    }

    /**
     * Summary statistics for MAS Data Warehouse
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        Map<String, Object> stats = new HashMap<>();
        long totalInstitutions = masInstitutionRepository.count();
        long payments = masInstitutionRepository.countBySectorIgnoreCase("Payments");
        long banking = masInstitutionRepository.countBySectorIgnoreCase("Banking");
        long capitalMarkets = masInstitutionRepository.countBySectorIgnoreCase("Capital Markets");
        long insurance = masInstitutionRepository.countBySectorIgnoreCase("Insurance");
        long advisory = masInstitutionRepository.countBySectorIgnoreCase("Financial Advisory");
        long masWatchlists = amlWatchlistRepository.countBySource("MAS");

        stats.put("totalInstitutions", totalInstitutions);
        stats.put("paymentsCount", payments);
        stats.put("bankingCount", banking);
        stats.put("capitalMarketsCount", capitalMarkets);
        stats.put("insuranceCount", insurance);
        stats.put("financialAdvisoryCount", advisory);
        stats.put("investorAlertCount", masWatchlists);
        stats.put("jurisdiction", "Singapore (MAS)");
        stats.put("authority", "Monetary Authority of Singapore");
        stats.put("status", "ACTIVE");

        return ResponseEntity.ok(stats);
    }

    /**
     * Query MAS Investor Alert List (IAL) records
     */
    @GetMapping("/ial")
    public ResponseEntity<?> getInvestorAlerts(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        if (q != null && !q.trim().isEmpty()) {
            return ResponseEntity.ok(amlWatchlistRepository.findByNameCandidate(q.trim(), pageable));
        }
        return ResponseEntity.ok(amlWatchlistRepository.findAll(pageable));
    }

    /**
     * Trigger live synchronization from MAS website/API
     */
    @PostMapping("/sync")
    public ResponseEntity<Map<String, Object>> triggerSync() {
        log.info("Triggering on-demand MAS Data Warehouse synchronization...");
        Map<String, Object> syncResult = masDataIngestionService.syncAll();
        return ResponseEntity.ok(syncResult);
    }
}
