package com.globalisor.backend.repository;

import com.globalisor.backend.model.MasInstitution;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MasInstitutionRepository extends MongoRepository<MasInstitution, String> {

    Optional<MasInstitution> findByNormalizedName(String normalizedName);

    Page<MasInstitution> findBySectorIgnoreCase(String sector, Pageable pageable);

    @Query("{ $or: [ " +
           "{ 'institutionName': { $regex: ?0, $options: 'i' } }, " +
           "{ 'normalizedName': { $regex: ?0, $options: 'i' } }, " +
           "{ 'licenceType': { $regex: ?0, $options: 'i' } }, " +
           "{ 'activities': { $regex: ?0, $options: 'i' } }, " +
           "{ 'uen': { $regex: ?0, $options: 'i' } } " +
           "] }")
    Page<MasInstitution> searchInstitutions(String term, Pageable pageable);

    @Query("{ '$and': [ " +
           "{ 'sector': { $regex: ?1, $options: 'i' } }, " +
           "{ $or: [ " +
           "{ 'institutionName': { $regex: ?0, $options: 'i' } }, " +
           "{ 'normalizedName': { $regex: ?0, $options: 'i' } }, " +
           "{ 'licenceType': { $regex: ?0, $options: 'i' } }, " +
           "{ 'activities': { $regex: ?0, $options: 'i' } } " +
           "] } " +
           "] }")
    Page<MasInstitution> searchInstitutionsBySector(String term, String sector, Pageable pageable);

    long countBySectorIgnoreCase(String sector);

    List<MasInstitution> findTop10ByOrderByInstitutionNameAsc();
}
