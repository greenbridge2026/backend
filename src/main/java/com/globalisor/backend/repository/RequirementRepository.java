package com.globalisor.backend.repository;

import com.globalisor.backend.model.Requirement;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RequirementRepository extends MongoRepository<Requirement, String> {
    Optional<Requirement> findFirstByUserIdOrderByUpdatedAtDesc(String userId);
    Optional<Requirement> findFirstByUserId(String userId);
    List<Requirement> findAllByUserId(String userId);
    Optional<Requirement> findByUserId(String userId);
    List<Requirement> findByUserIdIn(List<String> userIds);
    List<Requirement> findAllByOrderByUpdatedAtDesc();
    @org.springframework.data.mongodb.repository.Query(value = "{}", fields = "{ 'id': 1, 'userId': 1, 'tenantId': 1, 'status': 1, 'staff': 1, 'assignedStaffId': 1, 'assignedStaffName': 1, 'complianceBoxSynced': 1, 'complianceBoxSyncedAt': 1, 'complianceBoxClientName': 1, 'complianceBoxContactPerson': 1, 'applicationReferenceNo': 1, 'createdAt': 1, 'updatedAt': 1, 'data.applicationReferenceNo': 1, 'data.applicationNumber': 1, 'data.names': 1, 'data.nameChecks': 1, 'data.companySuffix': 1, 'data.companyName': 1, 'data.alternativeCompanyName1': 1, 'data.alternativeCompanyName2': 1, 'data.priority': 1, 'data.deadline': 1, 'data.journeyType': 1, 'data.primaryActivity': 1, 'data.secondaryActivity': 1, 'data.primarySsic': 1, 'data.secondarySsic': 1, 'data.complianceBoxSynced': 1, 'data.complianceBoxSyncedAt': 1, 'data.complianceBoxClientName': 1, 'data.complianceBoxContactPerson': 1 }")
    List<Requirement> findAllLightweight();
    @org.springframework.data.mongodb.repository.Query(value = "{ 'status': { $nin: ['approved', 'Approved', 'APPROVED', 'completed', 'Completed', 'COMPLETED'] } }", fields = "{ 'id': 1, 'userId': 1, 'tenantId': 1, 'status': 1, 'staff': 1, 'assignedStaffId': 1, 'assignedStaffName': 1, 'complianceBoxSynced': 1, 'complianceBoxSyncedAt': 1, 'complianceBoxClientName': 1, 'complianceBoxContactPerson': 1, 'applicationReferenceNo': 1, 'createdAt': 1, 'updatedAt': 1, 'data.applicationReferenceNo': 1, 'data.applicationNumber': 1, 'data.names': 1, 'data.nameChecks': 1, 'data.companySuffix': 1, 'data.companyName': 1, 'data.alternativeCompanyName1': 1, 'data.alternativeCompanyName2': 1, 'data.priority': 1, 'data.deadline': 1, 'data.journeyType': 1, 'data.primaryActivity': 1, 'data.secondaryActivity': 1, 'data.primarySsic': 1, 'data.secondarySsic': 1, 'data.complianceBoxSynced': 1, 'data.complianceBoxSyncedAt': 1, 'data.complianceBoxClientName': 1, 'data.complianceBoxContactPerson': 1 }")
    List<Requirement> findActiveLightweight();
    long countByStatusIgnoreCase(String status);
    long countByStatusIn(List<String> statuses);
    void deleteByUserId(String userId);

    @org.springframework.data.mongodb.repository.Query(value = "{}", fields = "{ 'id': 1, 'userId': 1, 'tenantId': 1, 'status': 1, 'staff': 1, 'applicationReferenceNo': 1, 'createdAt': 1, 'updatedAt': 1, 'data.names': 1, 'data.email': 1, 'data.serviceType': 1, 'data.excelData.directors': 1 }")
    List<Requirement> findAllForDashboard();
}
