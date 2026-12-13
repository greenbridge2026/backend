package com.globalisor.backend.repository;

import com.globalisor.backend.model.MailBoxItem;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface MailBoxRepository extends MongoRepository<MailBoxItem, String> {
    List<MailBoxItem> findAllByOrderByCreatedAtDesc();
    List<MailBoxItem> findByClientIdOrderByCreatedAtDesc(String clientId);
}
