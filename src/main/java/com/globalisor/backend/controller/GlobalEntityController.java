package com.globalisor.backend.controller;

import com.globalisor.backend.model.GlobalEntity;
import com.globalisor.backend.repository.GlobalEntityRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@CrossOrigin(origins = "*", maxAge = 3600)
@RestController
@RequestMapping("/api/admin/global-entities")
public class GlobalEntityController {

    @Autowired
    private GlobalEntityRepository globalEntityRepository;

    /**
     * Global Entity Warehouse status and jurisdiction stats
     */
    @GetMapping("/status")
    public ResponseEntity<?> getStatus() {
        Map<String, Object> stats = new HashMap<>();
        long total = globalEntityRepository.count();
        long active = globalEntityRepository.countByIsLive(true);

        stats.put("totalEntities", total);
        stats.put("activeEntities", active);
        stats.put("source", "GLEIF (Global Legal Entity Identifier Foundation)");
        stats.put("status", total > 0 ? "OPERATIONAL" : "PENDING_INGESTION");
        stats.put("coverage", "200+ Countries & International Jurisdictions");

        return ResponseEntity.ok(stats);
    }

    /**
     * Search Global Entities across 200+ countries by Name, LEI, or Jurisdiction
     */
    @GetMapping("/search")
    public ResponseEntity<?> searchEntities(
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "jurisdiction", required = false) String jurisdiction,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {

        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "entityName"));
        Page<GlobalEntity> results;

        if (jurisdiction != null && !jurisdiction.trim().isEmpty()) {
            results = globalEntityRepository.findByJurisdiction(jurisdiction.trim().toUpperCase(), pageRequest);
        } else if (query != null && !query.trim().isEmpty()) {
            results = globalEntityRepository.searchEntities(query.trim(), pageRequest);
        } else {
            results = globalEntityRepository.findAll(pageRequest);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("records", results.getContent());
        response.put("totalElements", results.getTotalElements());
        response.put("totalPages", results.getTotalPages());
        response.put("currentPage", results.getNumber());

        return ResponseEntity.ok(response);
    }

    /**
     * Lookup a specific global corporate entity by LEI
     */
    @GetMapping("/lei/{lei}")
    public ResponseEntity<?> getByLei(@PathVariable("lei") String lei) {
        Optional<GlobalEntity> entity = globalEntityRepository.findByLei(lei.trim().toUpperCase());
        if (entity.isPresent()) {
            return ResponseEntity.ok(entity.get());
        } else {
            Map<String, String> err = new HashMap<>();
            err.put("error", "No global corporate entity found with LEI: " + lei);
            return ResponseEntity.status(404).body(err);
        }
    }
}
