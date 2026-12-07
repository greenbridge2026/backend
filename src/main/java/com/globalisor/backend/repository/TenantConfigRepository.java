package com.globalisor.backend.repository;

import com.globalisor.backend.model.TenantConfig;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TenantConfigRepository extends MongoRepository<TenantConfig, String> {

    Optional<TenantConfig> findByTenantId(String tenantId);

    Optional<TenantConfig> findByApiKey(String apiKey);

    boolean existsByTenantId(String tenantId);
}
