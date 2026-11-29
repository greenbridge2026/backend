package com.globalisor.backend.repository;

import com.globalisor.backend.model.GlobalEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GlobalEntityRepository extends MongoRepository<GlobalEntity, String> {

    Optional<GlobalEntity> findByLei(String lei);

    List<GlobalEntity> findByNormalizedName(String normalizedName);

    List<GlobalEntity> findByBaseName(String baseName);

    Page<GlobalEntity> findByJurisdiction(String jurisdiction, Pageable pageable);

    long countByJurisdiction(String jurisdiction);

    long countByIsLive(boolean isLive);

    @Query("{ $or: [ { 'normalizedName': { $regex: ?0, $options: 'i' } }, { 'baseName': { $regex: ?0, $options: 'i' } } ] }")
    List<GlobalEntity> findByNameCandidate(String candidate, Pageable pageable);

    @Query("{ $or: [ { 'lei': { $regex: ?0, $options: 'i' } }, { 'entityName': { $regex: ?0, $options: 'i' } }, { 'jurisdiction': { $regex: ?0, $options: 'i' } } ] }")
    Page<GlobalEntity> searchEntities(String query, Pageable pageable);
}
