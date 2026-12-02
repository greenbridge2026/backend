package com.globalisor.backend.repository;

import com.globalisor.backend.model.DraftDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DraftDocumentRepository extends MongoRepository<DraftDocument, String> {
    List<DraftDocument> findByRequirementIdOrderByCreatedAtAsc(String requirementId);
    List<DraftDocument> findByClientIdOrderByCreatedAtDesc(String clientId);
    void deleteByRequirementIdAndStatus(String requirementId, String status);
}
