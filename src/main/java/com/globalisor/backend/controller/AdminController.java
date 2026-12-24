package com.globalisor.backend.controller;

import com.globalisor.backend.model.Requirement;
import com.globalisor.backend.model.User;
import com.globalisor.backend.model.Notification;
import com.globalisor.backend.repository.RequirementRepository;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.repository.NotificationRepository;
import com.globalisor.backend.websocket.ChatWebSocketHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.globalisor.backend.security.UserDetailsImpl;
import com.globalisor.backend.security.EncryptionUtils;
import com.globalisor.backend.security.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import com.globalisor.backend.model.Onboarding;
import com.globalisor.backend.model.Kyc;
import com.globalisor.backend.model.Compliance;
import com.globalisor.backend.model.ClientDocument;
import com.globalisor.backend.model.Message;
import com.globalisor.backend.model.StarredMessage;
import com.globalisor.backend.model.Invoice;
import com.globalisor.backend.model.CallHistory;
import com.globalisor.backend.repository.OnboardingRepository;
import com.globalisor.backend.repository.KycRepository;
import com.globalisor.backend.repository.ComplianceRepository;
import com.globalisor.backend.repository.ClientDocumentRepository;
import com.globalisor.backend.repository.MessageRepository;
import com.globalisor.backend.repository.StarredMessageRepository;
import com.globalisor.backend.repository.InvoiceRepository;
import com.globalisor.backend.repository.CallHistoryRepository;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class AdminController {

    @Autowired(required = false)
    private HttpServletRequest httpServletRequest;

    @Autowired
    private com.globalisor.backend.service.TaskService taskService;

    @Autowired
    private com.globalisor.backend.service.ComplianceBoxService complianceBoxService;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RequirementRepository requirementRepository;

    @Autowired
    NotificationRepository notificationRepository;

    @Autowired
    ChatWebSocketHandler chatWebSocketHandler;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    EncryptionUtils encryptionUtils;

    @Autowired(required = false)
    org.springframework.data.mongodb.core.MongoTemplate mongoTemplate;

    @Autowired
    OnboardingRepository onboardingRepository;

    @Autowired
    KycRepository kycRepository;

    @Autowired
    ComplianceRepository complianceRepository;

    @Autowired
    ClientDocumentRepository clientDocumentRepository;

    @Autowired
    MessageRepository messageRepository;

    @Autowired
    StarredMessageRepository starredMessageRepository;

    @Autowired
    InvoiceRepository invoiceRepository;

    @Autowired
    CallHistoryRepository callHistoryRepository;

    @Autowired(required = false)
    com.globalisor.backend.repository.EmailLogRepository emailLogRepository;

    @Autowired(required = false)
    private com.globalisor.backend.service.EmailService emailService;

    @Autowired(required = false)
    private com.globalisor.backend.security.JwtUtils jwtUtils;

    @Autowired(required = false)
    private com.globalisor.backend.service.GcpStorageService gcpStorageService;

    @GetMapping("/clients/{id}/services")
    public ResponseEntity<?> getClientServices(@PathVariable String id) {
        User user = userRepository.findAll().stream()
                .filter(u -> u.getId() != null && u.getId().equalsIgnoreCase(id))
                .findFirst()
                .orElse(null);

        if (user == null) {
            user = new User();
            user.setId(id);
            user.setFirstName("Client " + id);
            user.setLastName("");
            user.setEmail(id.toLowerCase() + "@globalisor.com");
        }

        List<Requirement> requirements = requirementRepository.findAll();
        List<Map<String, Object>> userServices = new ArrayList<>();

        for (Requirement r : requirements) {
            if (r.getUserId() != null && r.getUserId().equalsIgnoreCase(id)) {
                Map<String, Object> service = new HashMap<>();
                service.put("serviceId", r.getId());
                service.put("status", r.getStatus());
                service.put("date", r.getUpdatedAt() != null ? r.getUpdatedAt().toString() : new Date().toString());

                Map<String, Object> data = r.getData();
                String compName = (user != null && user.getCompanyName() != null) ? user.getCompanyName() : "New Incorporation";
                if (data != null && data.containsKey("names")) {
                    Object namesObj = data.get("names");
                    if (namesObj instanceof List) {
                        List<String> names = (List<String>) namesObj;
                        if (!names.isEmpty()) compName = names.get(0);
                    }
                }
                if (data != null && data.containsKey("excelData")) {
                    Object excelObj = data.get("excelData");
                    if (excelObj instanceof Map && ((Map<?, ?>) excelObj).containsKey("companyName")) {
                        compName = String.valueOf(((Map<?, ?>) excelObj).get("companyName"));
                    }
                }

                service.put("companyName", compName);
                service.put("serviceType", "Company Incorporation");
                service.put("details", data);
                service.put("sectionStatuses", r.getSectionStatuses());
                service.put("totalPrice", "SGD 1,500");
                service.put("staff", r.getStaff() != null ? r.getStaff() : "Unassigned");
                userServices.add(service);
            }
        }

        Map<String, Object> response = new HashMap<>();
        Map<String, Object> clientMap = new HashMap<>();
        clientMap.put("clientId", user.getId());
        clientMap.put("name", ((user.getFirstName() != null ? user.getFirstName() : "") + " " + (user.getLastName() != null ? user.getLastName() : "")).trim());
        clientMap.put("email", user.getEmail());
        clientMap.put("companyName", user.getCompanyName());
        clientMap.put("createdAt", new Date());

        response.put("client", clientMap);
        response.put("services", userServices);

        return ResponseEntity.ok(response);
    }

    @GetMapping("/clients/{id}/company")
    public ResponseEntity<?> getClientCompanyProfile(@PathVariable String id) {
        User user = userRepository.findAll().stream()
                .filter(u -> u.getId() != null && u.getId().equalsIgnoreCase(id))
                .findFirst()
                .orElse(null);

        Optional<Requirement> reqOpt = requirementRepository.findAll().stream()
                .filter(r -> r.getUserId() != null && r.getUserId().equalsIgnoreCase(id))
                .findFirst();

        Map<String, Object> response = new HashMap<>();
        if (user != null) {
            response.put("id", user.getId());
            response.put("clientId", user.getId());
            response.put("name", ((user.getFirstName() != null ? user.getFirstName() : "") + " " + (user.getLastName() != null ? user.getLastName() : "")).trim());
            response.put("email", user.getEmail());
            response.put("companyName", user.getCompanyName());
            response.put("phone", user.getPhone());
        } else {
            response.put("id", id);
            response.put("clientId", id);
        }

        if (reqOpt.isPresent()) {
            Requirement req = reqOpt.get();
            response.put("serviceId", req.getId());
            response.put("status", req.getStatus());
            response.put("staff", req.getStaff());
            Map<String, Object> data = req.getData();
            if (data != null) {
                response.put("details", data);
                if (data.containsKey("excelData")) {
                    response.put("excelData", data.get("excelData"));
                }
                if (data.containsKey("names")) {
                    response.put("names", data.get("names"));
                }
                if (data.containsKey("uen")) {
                    response.put("uen", data.get("uen"));
                }
            }
        }

        return ResponseEntity.ok(response);
    }

    @PostMapping("/clients/{id}/excel-upload")
    public ResponseEntity<?> uploadClientExcelData(@PathVariable String id, @RequestBody Map<String, Object> excelData) {
        User user;
        Optional<User> userOpt = userRepository.findById(id);
        if (userOpt.isPresent()) {
            user = userOpt.get();
        } else {
            user = userRepository.findAll().stream()
                    .filter(u -> u.getId() != null && u.getId().equalsIgnoreCase(id))
                    .findFirst()
                    .orElseGet(() -> {
                        User newUser = new User();
                        newUser.setId(id);
                        newUser.setFirstName("Client " + id);
                        newUser.setLastName("");
                        newUser.setEmail(id.toLowerCase().replaceAll("[^a-z0-9]", "") + "@example.com");
                        newUser.setPassword(encoder.encode("password123"));
                        newUser.setRole("USER");
                        return newUser;
                    });
        }

        Optional<Requirement> reqOpt = requirementRepository.findFirstByUserIdOrderByUpdatedAtDesc(id);
        if (reqOpt.isEmpty()) {
            reqOpt = requirementRepository.findAll().stream()
                    .filter(r -> r.getUserId() != null && r.getUserId().equalsIgnoreCase(id))
                    .findFirst();
        }

        Requirement requirement;
        if (reqOpt.isPresent()) {
            requirement = reqOpt.get();
        } else {
            requirement = new Requirement();
            requirement.setId("SRV-" + System.currentTimeMillis());
            requirement.setUserId(id);
            requirement.setStatus("approved");
            requirement.setStaff("Unassigned");
        }

        Map<String, Object> data = requirement.getData() != null ? requirement.getData() : new HashMap<>();
        data.put("excelData", excelData);

        if (excelData.containsKey("companyName") && excelData.get("companyName") != null) {
            String companyName = String.valueOf(excelData.get("companyName")).trim();
            boolean isPersonName = companyName.length() < 3 || (!companyName.contains(" ") && !companyName.toUpperCase().endsWith("LTD"));
            boolean isPteLtd = companyName.toUpperCase().contains("PTE") || companyName.toUpperCase().contains("LTD") || companyName.toUpperCase().contains("LIMITED") || companyName.toUpperCase().contains("INC");

            if (!companyName.isEmpty() && !"null".equalsIgnoreCase(companyName) && !"N/A".equalsIgnoreCase(companyName) && (!isPersonName || isPteLtd)) {
                String existingName = user.getFirstName();
                boolean isGeneric = (existingName == null || existingName.isEmpty() || existingName.startsWith("Client ") || "Client".equalsIgnoreCase(existingName) || (!existingName.contains(" ") && existingName.length() < 10));

                if (isGeneric || isPteLtd) {
                    user.setFirstName(companyName);
                    user.setLastName("");
                    data.put("names", Arrays.asList(companyName));
                } else if (!data.containsKey("names") || data.get("names") == null) {
                    data.put("names", Arrays.asList(existingName));
                }
            }
        }
        if (excelData.containsKey("uen") && excelData.get("uen") != null) {
            String uenStr = String.valueOf(excelData.get("uen")).trim();
            if (!uenStr.isEmpty() && !"null".equalsIgnoreCase(uenStr) && !"N/A".equalsIgnoreCase(uenStr)) {
                data.put("uen", uenStr);
            }
        }

        userRepository.save(user);

        requirement.setData(data);
        requirement.setUpdatedAt(new Date());
        requirementRepository.save(requirement);

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("message", "Client Excel register data updated successfully.");
        response.put("details", data);
        return ResponseEntity.ok(response);
    }

    @Autowired
    private com.globalisor.backend.service.NotificationService notificationService;

    @PutMapping("/clients/{id}/company")
    public ResponseEntity<?> updateClientCompanyProfile(@PathVariable String id, @RequestBody Map<String, Object> body) {
        User user = userRepository.findAll().stream()
                .filter(u -> u.getId() != null && u.getId().equalsIgnoreCase(id))
                .findFirst()
                .orElse(null);

        Optional<Requirement> reqOpt = requirementRepository.findFirstByUserIdOrderByUpdatedAtDesc(id);
        if (reqOpt.isEmpty()) {
            reqOpt = requirementRepository.findAll().stream()
                    .filter(r -> r.getUserId() != null && r.getUserId().equalsIgnoreCase(id))
                    .findFirst();
        }

        Requirement requirement;
        if (reqOpt.isPresent()) {
            requirement = reqOpt.get();
        } else {
            requirement = new Requirement();
            requirement.setId("SRV-" + System.currentTimeMillis());
            requirement.setUserId(id);
            requirement.setStatus("approved");
            requirement.setStaff("Unassigned");
        }

        Map<String, Object> data = requirement.getData() != null ? requirement.getData() : new HashMap<>();
        if (body.containsKey("details")) {
            Object detailsObj = body.get("details");
            if (detailsObj instanceof Map) {
                data.putAll((Map<String, Object>) detailsObj);
            }
        }
        if (body.containsKey("excelData")) {
            data.put("excelData", body.get("excelData"));
        }

        if (body.containsKey("companyName") && body.get("companyName") != null) {
            String cName = String.valueOf(body.get("companyName")).trim();
            if (!cName.isEmpty() && !"null".equalsIgnoreCase(cName) && !"N/A".equalsIgnoreCase(cName)) {
                if (user != null) {
                    user.setFirstName(cName);
                    user.setLastName("");
                    user.setCompanyName(cName);
                    userRepository.save(user);
                }
                data.put("names", Arrays.asList(cName));
            }
        }

        if (body.containsKey("uen") && body.get("uen") != null) {
            data.put("uen", String.valueOf(body.get("uen")).trim());
        }

        requirement.setData(data);
        requirement.setUpdatedAt(new Date());
        requirementRepository.save(requirement);

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("message", "Company profile updated successfully.");
        response.put("details", data);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/services/{id}")
    public ResponseEntity<?> updateServiceStatus(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        
        Requirement req = reqOpt.get();
        String oldStaff = req.getStaff();
        boolean statusChanged = false;
        String newStatus = null;
        if (body.containsKey("status")) {
            newStatus = (String) body.get("status");
            if (!Objects.equals(newStatus, req.getStatus())) {
                req.setStatus(newStatus);
                statusChanged = true;
            }
        }
        
        boolean staffChanged = false;
        String newStaff = null;
        if (body.containsKey("staff")) {
            newStaff = (String) body.get("staff");
            if (!Objects.equals(newStaff, req.getStaff())) {
                req.setStaff(newStaff);
                staffChanged = true;
            }
        }
        
        if (body.containsKey("sectionStatuses")) {
            req.setSectionStatuses((Map<String, Map<String, Object>>) body.get("sectionStatuses"));
        }

        if (body.containsKey("details")) {
            Object detailsObj = body.get("details");
            if (detailsObj instanceof Map) {
                Map<String, Object> newDetails = (Map<String, Object>) detailsObj;
                req.setData(newDetails);

                if (newDetails.containsKey("excelData")) {
                    Object exObj = newDetails.get("excelData");
                    if (exObj instanceof Map) {
                        Map<?, ?> ex = (Map<?, ?>) exObj;
                        if (ex.containsKey("companyName") && ex.get("companyName") != null) {
                            String cName = String.valueOf(ex.get("companyName")).trim();
                            if (!cName.isEmpty() && !"null".equalsIgnoreCase(cName) && !"N/A".equalsIgnoreCase(cName)) {
                                userRepository.findAll().stream()
                                        .filter(u -> u.getId() != null && u.getId().equalsIgnoreCase(req.getUserId()))
                                        .findFirst()
                                        .ifPresent(u -> {
                                            u.setFirstName(cName);
                                            u.setLastName("");
                                            u.setCompanyName(cName);
                                            userRepository.save(u);
                                        });
                            }
                        }
                    }
                }
            }
        }

        req.setUpdatedAt(new Date());
        Requirement saved = requirementRepository.save(req);

        String companyName = "Your incorporation application";
        Map<String, Object> data = req.getData();
        if (data != null && data.containsKey("names")) {
            Object namesObj = data.get("names");
            if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                companyName = ((List<?>) namesObj).get(0).toString();
            }
        }

        if (statusChanged) {
            String clientPriority = "Info";
            if ("approved".equalsIgnoreCase(newStatus) || "completed".equalsIgnoreCase(newStatus)) {
                clientPriority = "Critical";
            } else if ("rejected".equalsIgnoreCase(newStatus)) {
                clientPriority = "Warning";
            }
            
            try {
                // Notify Client
                notificationService.sendNotification(
                        req.getUserId(),
                        "Application Status Update",
                        "The status of " + companyName + " has been updated to '" + newStatus + "'.",
                        "status_update",
                        req.getId(),
                        clientPriority
                );
                
                // Notify Admin / Staff
                if ("approved".equalsIgnoreCase(newStatus) || "completed".equalsIgnoreCase(newStatus)) {
                    notificationService.sendNotification(
                            "admin",
                            "Application Approved",
                            companyName + " has been approved/completed.",
                            "application",
                            req.getId(),
                            "Critical"
                    );
                } else if ("rejected".equalsIgnoreCase(newStatus)) {
                    notificationService.sendNotification(
                            "admin",
                            "Application Rejected",
                            companyName + " has been rejected.",
                            "application",
                            req.getId(),
                            "Critical"
                    );
                }
                
                // Staff Assignment Accepted / Rejected
                if ("In Progress".equalsIgnoreCase(newStatus) && req.getStaff() != null && !req.getStaff().equalsIgnoreCase("Unassigned")) {
                    notificationService.sendNotification(
                            "admin",
                            "Staff Assignment Accepted",
                            req.getStaff() + " has accepted the assignment for " + companyName + ".",
                            "assignment",
                            req.getId(),
                            "Info"
                    );
                } else if (("escalated".equalsIgnoreCase(newStatus) || "rejected".equalsIgnoreCase(newStatus)) && req.getStaff() != null) {
                    notificationService.sendNotification(
                            "admin",
                            "Staff Assignment Rejected",
                            req.getStaff() + " has returned/rejected the assignment for " + companyName + ".",
                            "assignment",
                            req.getId(),
                            "Warning"
                    );
                }
            } catch (Exception e) {}
        }

        if (staffChanged && newStaff != null) {
            String staffId = null;
            if (!newStaff.equalsIgnoreCase("Unassigned")) {
                List<User> users = userRepository.findAll();
                for (User u : users) {
                    if ("STAFF".equalsIgnoreCase(u.getRole()) || "ADMIN".equalsIgnoreCase(u.getRole())) {
                        String fullName = (u.getFirstName() + " " + u.getLastName()).trim();
                        if (fullName.equalsIgnoreCase(newStaff.trim())) {
                            staffId = u.getId();
                            break;
                        }
                    }
                }
            }
            
            try {
                // 1. Notify newly assigned staff
                if (staffId != null) {
                    notificationService.sendNotification(
                            staffId,
                            "New Application Assigned",
                            "You have been assigned to " + companyName + ".",
                            "assignment",
                            req.getId(),
                            "Info"
                    );
                }
                
                // 2. Notify old staff if reassigned
                if (oldStaff != null && !oldStaff.equalsIgnoreCase("Unassigned") && !oldStaff.equalsIgnoreCase(newStaff)) {
                    String oldStaffId = null;
                    List<User> users = userRepository.findAll();
                    for (User u : users) {
                        String fullName = (u.getFirstName() + " " + u.getLastName()).trim();
                        if (fullName.equalsIgnoreCase(oldStaff.trim())) {
                            oldStaffId = u.getId();
                            break;
                        }
                    }
                    if (oldStaffId != null) {
                        notificationService.sendNotification(
                                oldStaffId,
                                "Application Reassigned",
                                "Application " + companyName + " has been reassigned to " + newStaff + ".",
                                "assignment",
                                req.getId(),
                                "Warning"
                        );
                    }
                }
                
                // 3. Notify Client
                notificationService.sendNotification(
                        req.getUserId(),
                        "Staff Assigned",
                        newStaff.equalsIgnoreCase("Unassigned") 
                            ? "Specialist has been unassigned from your application."
                            : newStaff + " has been assigned to guide you through your " + companyName + " application.",
                        "assignment",
                        req.getId(),
                        "Info"
                );
            } catch (Exception e) {}
        }
        
        // When process is completed or approved, activate client user so they now appear in Clients directory
        if (newStatus != null && ("completed".equalsIgnoreCase(newStatus.trim()) || "approved".equalsIgnoreCase(newStatus.trim()))) {
            if (req.getUserId() != null) {
                userRepository.findById(req.getUserId()).ifPresent(u -> {
                    u.setStatus("ACTIVE");
                    userRepository.save(u);
                });
            }
            try {
                onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId()).ifPresent(ob -> {
                    ob.setStatus("completed");
                    ob.setProgressPercent(100);
                    ob.setPortalActivated(true);
                    ob.setUpdatedAt(System.currentTimeMillis());
                    onboardingRepository.save(ob);
                });
            } catch (Exception ignored) {}
        }

        return ResponseEntity.ok(saved);
    }

    @GetMapping("/admin/applications/pending")
    public ResponseEntity<?> getPendingApplications() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Requirement> requirements = requirementRepository.findAll();
        List<Requirement> pendingReqs = requirements.stream()
                .filter(r -> TenantContext.matchesTenant(r.getTenantId(), activeTenant))
                .filter(r -> {
                    String s = r.getStatus() != null ? r.getStatus().toLowerCase() : "";
                    return !s.contains("approved") && !s.contains("completed") && !s.contains("rejected");
                })
                .collect(Collectors.toList());

        Set<String> userIds = pendingReqs.stream()
                .map(Requirement::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, User> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        List<Map<String, Object>> result = new ArrayList<>();
        for (Requirement req : pendingReqs) {
            Map<String, Object> item = new HashMap<>();
            User client = userMap.get(req.getUserId());
            String appRef = resolveApplicationDisplayId(req);
            item.put("id", appRef);
            item.put("rawId", req.getId());
            item.put("applicationId", appRef);
            item.put("applicationReferenceNo", appRef);
            item.put("userId", req.getUserId());
            item.put("status", req.getStatus());
            item.put("staff", req.getStaff());
            item.put("assignedStaffId", req.getAssignedStaffId());
            item.put("assignedStaffName", req.getAssignedStaffName());
            item.put("createdAt", req.getCreatedAt());
            item.put("updatedAt", req.getUpdatedAt());
            item.put("data", req.getData());
            item.put("sectionStatuses", req.getSectionStatuses());
            putRequirementPaymentFields(item, req);

            if (client != null) {
                item.put("clientName", ((client.getFirstName() != null ? client.getFirstName() : "") + " " + (client.getLastName() != null ? client.getLastName() : "")).trim());
                item.put("clientEmail", client.getEmail());
                item.put("clientPhone", client.getPhone());
                item.put("accountStatus", client.getStatus());
            } else {
                item.put("clientName", "Applicant");
                item.put("clientEmail", "");
                item.put("clientPhone", "");
            }

            // Extract company name option 1
            String companyName = "Singapore Pte Ltd";
            if (req.getData() != null && req.getData().containsKey("names")) {
                Object namesObj = req.getData().get("names");
                if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                    companyName = String.valueOf(((List<?>) namesObj).get(0));
                }
            }
            item.put("proposedCompanyName", companyName);

            result.add(item);
        }

        return ResponseEntity.ok(result);
    }

    private String resolveApplicationDisplayId(Requirement req) {
        if (req == null) return "APP-0001";

        // 1. Check existing applicationReferenceNo (e.g. APP-0118, APP-0121)
        if (req.getApplicationReferenceNo() != null && !req.getApplicationReferenceNo().trim().isEmpty() 
                && req.getApplicationReferenceNo().trim().startsWith("APP-")) {
            return req.getApplicationReferenceNo().trim();
        }

        // 2. Check within requirement data
        if (req.getData() != null) {
            Object ref = req.getData().get("applicationReferenceNo");
            if (ref != null && !ref.toString().trim().isEmpty() && ref.toString().trim().startsWith("APP-")) {
                return ref.toString().trim();
            }
            Object num = req.getData().get("applicationNumber");
            if (num != null && !num.toString().trim().isEmpty()) {
                String strNum = num.toString().trim();
                return strNum.startsWith("APP-") ? strNum : ("APP-" + strNum);
            }
        }

        String rawId = req.getId() != null ? req.getId().trim() : "";

        // 3. If raw ID already starts with APP-
        if (rawId.startsWith("APP-")) {
            return rawId;
        }

        // 4. If raw ID starts with SRV- (e.g. SRV-1005 -> APP-1005)
        if (rawId.startsWith("SRV-")) {
            return rawId.replace("SRV-", "APP-");
        }

        // 5. If raw ID is 24-character hex MongoDB ObjectId (e.g. 6ac634684c46b09a7e1e1001)
        if (rawId.matches("^[0-9a-fA-F]{24}$")) {
            String last4 = rawId.substring(rawId.length() - 4);
            if (last4.matches("^\\d{4}$")) {
                return "APP-" + last4;
            }
            try {
                long hexVal = Long.parseLong(last4, 16);
                long appNum = (hexVal % 9000) + 1000;
                return String.format("APP-%04d", appNum);
            } catch (Exception e) {
                return "APP-" + last4.toUpperCase();
            }
        }

        if (rawId.startsWith("REQ-")) {
            return rawId.replace("REQ-", "APP-");
        }

        return rawId.isEmpty() ? ("APP-" + (System.currentTimeMillis() % 10000)) : ("APP-" + rawId);
    }

    private Optional<Requirement> findRequirementFlexible(String id) {
        if (id == null || id.trim().isEmpty()) return Optional.empty();
        String targetId = id.trim();

        // 1. Direct MongoDB ID lookup
        Optional<Requirement> req = requirementRepository.findById(targetId);
        if (req.isPresent()) return req;

        String cleanTarget = targetId.replace("APP-", "").replace("SRV-", "").replace("REQ-", "").trim();
        if (!cleanTarget.isEmpty()) {
            req = requirementRepository.findById(cleanTarget);
            if (req.isPresent()) return req;
        }

        // 2. Iterate all requirements with multiple fuzzy matching strategies
        List<Requirement> allReqs = requirementRepository.findAll();
        for (Requirement r : allReqs) {
            if (r == null) continue;
            String rawId = r.getId() != null ? r.getId().trim() : "";

            // Match by raw ID
            if (rawId.equalsIgnoreCase(targetId) || (!cleanTarget.isEmpty() && rawId.equalsIgnoreCase(cleanTarget))) {
                return Optional.of(r);
            }

            // Match by top-level applicationReferenceNo (e.g. APP-0121)
            if (r.getApplicationReferenceNo() != null && !r.getApplicationReferenceNo().trim().isEmpty()) {
                String refNo = r.getApplicationReferenceNo().trim();
                if (refNo.equalsIgnoreCase(targetId) || (!cleanTarget.isEmpty() && refNo.replace("APP-", "").trim().equalsIgnoreCase(cleanTarget))) {
                    return Optional.of(r);
                }
            }

            // Match by dynamic display ID
            String dispId = resolveApplicationDisplayId(r);
            if (dispId != null && (dispId.equalsIgnoreCase(targetId) || (!cleanTarget.isEmpty() && dispId.replace("APP-", "").trim().equalsIgnoreCase(cleanTarget)))) {
                return Optional.of(r);
            }

            // Match by data payload fields
            if (r.getData() != null) {
                Object ref = r.getData().get("applicationReferenceNo");
                if (ref != null) {
                    String strRef = ref.toString().trim();
                    if (strRef.equalsIgnoreCase(targetId) || (!cleanTarget.isEmpty() && strRef.replace("APP-", "").trim().equalsIgnoreCase(cleanTarget))) {
                        return Optional.of(r);
                    }
                }
                Object num = r.getData().get("applicationNumber");
                if (num != null) {
                    String strNum = num.toString().trim();
                    if (strNum.equalsIgnoreCase(targetId) || targetId.equalsIgnoreCase("APP-" + strNum) || (!cleanTarget.isEmpty() && strNum.equalsIgnoreCase(cleanTarget))) {
                        return Optional.of(r);
                    }
                }
            }

            // Match 24-character hex MongoDB ObjectId (e.g. 6b07b25c52b952f367550305 -> APP-0305)
            if (rawId.matches("^[0-9a-fA-F]{24}$")) {
                String last4 = rawId.substring(rawId.length() - 4);
                if (targetId.equalsIgnoreCase("APP-" + last4) || (!cleanTarget.isEmpty() && last4.equalsIgnoreCase(cleanTarget))) {
                    return Optional.of(r);
                }
                try {
                    long hexVal = Long.parseLong(last4, 16);
                    long appNum = (hexVal % 9000) + 1000;
                    if (targetId.equalsIgnoreCase(String.format("APP-%04d", appNum))) {
                        return Optional.of(r);
                    }
                } catch (Exception ignored) {}
            }

            // Suffix match (e.g. rawId ends with "0305")
            if (!cleanTarget.isEmpty() && cleanTarget.length() >= 4 && rawId.toLowerCase().endsWith(cleanTarget.toLowerCase())) {
                return Optional.of(r);
            }
        }

        // 3. Fallback prefix swapping
        if (targetId.startsWith("APP-")) {
            req = requirementRepository.findById(targetId.replace("APP-", "SRV-"));
            if (req.isPresent()) return req;
        }
        if (targetId.startsWith("SRV-")) {
            req = requirementRepository.findById(targetId.replace("SRV-", "APP-"));
            if (req.isPresent()) return req;
        }

        // 4. Lookup by User ID
        req = requirementRepository.findFirstByUserIdOrderByUpdatedAtDesc(targetId);
        if (req.isPresent()) return req;
        if (!cleanTarget.isEmpty()) {
            req = requirementRepository.findFirstByUserIdOrderByUpdatedAtDesc(cleanTarget);
            if (req.isPresent()) return req;
        }

        return Optional.empty();
    }

    private boolean isEmptyCollectionOrValue(Object val) {
        if (val == null) return true;
        if (val instanceof List<?> l) return l.isEmpty();
        if (val instanceof Map<?, ?> m) return m.isEmpty();
        if (val instanceof String s) return s.trim().isEmpty();
        return false;
    }

    private void enrichDataFromOnboarding(Map<String, Object> targetData, Onboarding ob) {
        if (targetData == null || ob == null) return;
        Map<String, Onboarding.OnboardingStep> dyn = ob.getDynamicSteps();
        if (dyn != null && dyn.get("kyc_v2") != null && dyn.get("kyc_v2").getData() != null) {
            Map<String, Object> kycData = dyn.get("kyc_v2").getData();
            String[] keys = {
                    "directorKycRecords", "shareholderKycRecords", "directors", "shareholders",
                    "shareCapital", "fye", "fyeMonth", "fyeDay", "controllers",
                    "additionalControllers", "hasNomineeShareholders", "nomineeShareholderEntries",
                    "kycSubmissionRef", "kycSubmittedAt", "currency", "ordinaryShares",
                    "ordinarySharePrice", "preferenceShares", "preferenceSharePrice", "shareClass"
            };
            for (String k : keys) {
                if (isEmptyCollectionOrValue(targetData.get(k)) && !isEmptyCollectionOrValue(kycData.get(k))) {
                    targetData.put(k, kycData.get(k));
                }
            }
        }
        if (isEmptyCollectionOrValue(targetData.get("directorKycRecords"))
                && ob.getStep2DirectorDetails() != null
                && ob.getStep2DirectorDetails().getData() != null
                && !isEmptyCollectionOrValue(ob.getStep2DirectorDetails().getData().get("list"))) {
            targetData.put("directorKycRecords", ob.getStep2DirectorDetails().getData().get("list"));
        }
        if (isEmptyCollectionOrValue(targetData.get("shareholderKycRecords"))) {
            List<Object> mergedSh = new java.util.ArrayList<>();
            if (ob.getStep3IndividualShareholder() != null && ob.getStep3IndividualShareholder().getData() != null
                    && ob.getStep3IndividualShareholder().getData().get("list") instanceof List<?> indList) {
                mergedSh.addAll(indList);
            }
            if (ob.getStep4CorporateShareholder() != null && ob.getStep4CorporateShareholder().getData() != null
                    && ob.getStep4CorporateShareholder().getData().get("list") instanceof List<?> corpList) {
                mergedSh.addAll(corpList);
            }
            if (!mergedSh.isEmpty()) {
                targetData.put("shareholderKycRecords", mergedSh);
            }
        }
        if (isEmptyCollectionOrValue(targetData.get("shareCapital"))
                && dyn != null && dyn.get("share_capital") != null && dyn.get("share_capital").getData() != null) {
            targetData.put("shareCapital", dyn.get("share_capital").getData());
        }
        if (isEmptyCollectionOrValue(targetData.get("fye"))
                && ob.getStep7FinalDeclaration() != null && ob.getStep7FinalDeclaration().getData() != null
                && !isEmptyCollectionOrValue(ob.getStep7FinalDeclaration().getData().get("fye"))) {
            targetData.put("fye", ob.getStep7FinalDeclaration().getData().get("fye"));
        }
    }

    private void normalizeSsicData(Map<String, Object> data) {
        if (data == null) return;
        if (data.containsKey("activities") && data.get("activities") instanceof Map) {
            Map<?, ?> acts = (Map<?, ?>) data.get("activities");
            Object pri = acts.get("primary");
            if (pri != null) {
                if (!data.containsKey("primarySsic")) {
                    data.put("primarySsic", pri);
                }
                if (!data.containsKey("primaryActivity")) {
                    if (pri instanceof Map) {
                        Map<?, ?> pm = (Map<?, ?>) pri;
                        String code = pm.get("code") != null ? String.valueOf(pm.get("code")) : "";
                        String name = pm.get("name") != null ? String.valueOf(pm.get("name")) : (pm.get("description") != null ? String.valueOf(pm.get("description")) : "");
                        data.put("primaryActivity", (code.isEmpty() ? "" : code + " - ") + name);
                    } else {
                        data.put("primaryActivity", String.valueOf(pri));
                    }
                }
            }
            Object sec = acts.get("secondary");
            if (sec != null) {
                if (!data.containsKey("secondarySsic")) {
                    data.put("secondarySsic", sec);
                }
                if (!data.containsKey("secondaryActivity")) {
                    if (sec instanceof Map) {
                        Map<?, ?> sm = (Map<?, ?>) sec;
                        String code = sm.get("code") != null ? String.valueOf(sm.get("code")) : "";
                        String name = sm.get("name") != null ? String.valueOf(sm.get("name")) : (sm.get("description") != null ? String.valueOf(sm.get("description")) : "");
                        data.put("secondaryActivity", (code.isEmpty() ? "" : code + " - ") + name);
                    } else {
                        data.put("secondaryActivity", String.valueOf(sec));
                    }
                }
            }
        }
    }

    private void normalizeNamesData(Map<String, Object> data) {
        if (data == null) return;
        List<String> names = null;
        if (data.containsKey("names") && data.get("names") instanceof List) {
            names = new ArrayList<>();
            for (Object obj : (List<?>) data.get("names")) {
                if (obj != null && !String.valueOf(obj).trim().isEmpty()) {
                    names.add(String.valueOf(obj).trim());
                }
            }
        }
        if (names == null || names.isEmpty()) {
            names = new ArrayList<>();
            if (data.get("companyName") != null && !String.valueOf(data.get("companyName")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("companyName")).trim());
            } else if (data.get("proposedCompanyName") != null && !String.valueOf(data.get("proposedCompanyName")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("proposedCompanyName")).trim());
            }
            if (data.get("alternativeCompanyName1") != null && !String.valueOf(data.get("alternativeCompanyName1")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("alternativeCompanyName1")).trim());
            }
            if (data.get("alternativeCompanyName2") != null && !String.valueOf(data.get("alternativeCompanyName2")).trim().isEmpty()) {
                names.add(String.valueOf(data.get("alternativeCompanyName2")).trim());
            }
            if (!names.isEmpty()) {
                data.put("names", names);
            }
        }
    }

    @GetMapping({"/admin/applications/{id}", "/applications/{id}"})
    public ResponseEntity<?> getApplicationDetails(@PathVariable String id) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (reqOpt.isPresent()) {
            Requirement req = reqOpt.get();
            Map<String, Object> res = new HashMap<>();
            res.put("id", req.getId());

            String appRef = req.getApplicationReferenceNo();
            if (appRef == null || appRef.trim().isEmpty() || !appRef.startsWith("APP-")) {
                if (req.getData() != null && req.getData().get("applicationReferenceNo") != null) {
                    appRef = req.getData().get("applicationReferenceNo").toString().trim();
                } else if (id.startsWith("APP-")) {
                    appRef = id;
                } else {
                    appRef = resolveApplicationDisplayId(req);
                }
            }
            res.put("applicationId", appRef);
            res.put("applicationReferenceNo", appRef);
            res.put("userId", req.getUserId());
            res.put("status", req.getStatus());
            res.put("staff", req.getStaff());
            res.put("assignedStaffId", req.getAssignedStaffId());
            res.put("assignedStaffName", req.getAssignedStaffName());
            res.put("rejectionReason", req.getRejectionReason());
            res.put("reviewedAt", req.getReviewedAt());
            res.put("createdAt", req.getCreatedAt());
            res.put("updatedAt", req.getUpdatedAt());
            Map<String, Object> reqData = req.getData() != null ? new HashMap<>(req.getData()) : new HashMap<>();
            if (req.getUserId() != null && onboardingRepository != null) {
                onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId())
                        .ifPresent(ob -> enrichDataFromOnboarding(reqData, ob));
            }
            normalizeSsicData(reqData);
            normalizeNamesData(reqData);
            res.put("data", reqData);
            res.put("sectionStatuses", req.getSectionStatuses());
            putRequirementPaymentFields(res, req);
            
            if (req.getUserId() != null) {
                userRepository.findById(req.getUserId()).ifPresent(u -> {
                    res.put("clientFirstName", u.getFirstName());
                    res.put("clientLastName", u.getLastName());
                    res.put("clientEmail", u.getEmail());
                    res.put("clientPhone", u.getPhone());
                    res.put("clientStatus", u.getStatus());
                    res.put("clientCompanyName", u.getCompanyName());
                });
            }
            if (!res.containsKey("clientEmail") || res.get("clientEmail") == null || String.valueOf(res.get("clientEmail")).trim().isEmpty()) {
                if (reqData.containsKey("contact") && reqData.get("contact") instanceof Map) {
                    Map<?, ?> c = (Map<?, ?>) reqData.get("contact");
                    if (c.get("email") != null) res.put("clientEmail", c.get("email"));
                    if (c.get("firstName") != null) res.put("clientFirstName", c.get("firstName"));
                    if (c.get("lastName") != null) res.put("clientLastName", c.get("lastName"));
                    if (c.get("phone") != null) res.put("clientPhone", c.get("phone"));
                }
            }
            return ResponseEntity.ok(res);
        }

        // Fallback to Onboarding if standalone
        Optional<Onboarding> obOpt = onboardingRepository.findById(id);
        if (obOpt.isEmpty()) {
            obOpt = onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(id);
        }
        if (obOpt.isPresent()) {
            Onboarding ob = obOpt.get();
            Map<String, Object> res = new HashMap<>();
            res.put("id", ob.getId());
            res.put("userId", ob.getClientId());
            res.put("status", ob.getStatus());
            res.put("staff", "Unassigned");
            res.put("assignedStaffId", null);
            res.put("assignedStaffName", "Unassigned");
            res.put("createdAt", ob.getCreatedAt());
            res.put("updatedAt", ob.getUpdatedAt());
            putOnboardingPaymentFields(res, ob);
            
            Map<String, Object> synData = new HashMap<>();
            synData.put("journeyType", ob.getJourneyType());
            enrichDataFromOnboarding(synData, ob);
            res.put("data", synData);

            if (ob.getClientId() != null) {
                userRepository.findById(ob.getClientId()).ifPresent(u -> {
                    res.put("clientFirstName", u.getFirstName());
                    res.put("clientLastName", u.getLastName());
                    res.put("clientEmail", u.getEmail());
                    res.put("clientPhone", u.getPhone());
                    res.put("clientStatus", u.getStatus());
                    res.put("clientCompanyName", u.getCompanyName());
                });
            }
            return ResponseEntity.ok(res);
        }

        return ResponseEntity.notFound().build();
    }

    @PostMapping({"/admin/applications/missing-summaries", "/applications/missing-summaries"})
    public ResponseEntity<?> getApplicationsMissingSummaries(@RequestBody(required = false) Map<String, Object> body) {
        List<String> ids = new ArrayList<>();
        if (body != null && body.get("ids") instanceof List<?> rawIds) {
            for (Object o : rawIds) {
                if (o != null && !String.valueOf(o).trim().isEmpty()) {
                    ids.add(String.valueOf(o).trim());
                }
            }
        }
        Map<String, Object> results = new HashMap<>();
        for (String id : ids) {
            try {
                ResponseEntity<?> resp = getApplicationDetails(id);
                if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() instanceof Map<?, ?> bodyMap) {
                    Map<String, Object> lite = new HashMap<>();
                    for (Map.Entry<?, ?> e : bodyMap.entrySet()) {
                        String k = String.valueOf(e.getKey());
                        if ("data".equals(k) && e.getValue() instanceof Map<?, ?> dMap) {
                            lite.put("data", stripLargeDataUrlsFromMap(dMap));
                        } else {
                            lite.put(k, e.getValue());
                        }
                    }
                    results.put(id, lite);
                }
            } catch (Exception ignored) {}
        }
        return ResponseEntity.ok(Map.of("applications", results));
    }

    @RequestMapping(value = {"/admin/applications/{id}/details", "/applications/{id}/details"}, method = {RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.POST})
    public ResponseEntity<?> updateApplicationDetails(@PathVariable String id, @RequestBody Map<String, Object> body) {
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Request body is required"));
        }

        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        final Optional<Onboarding> obOpt;
        if (reqOpt.isPresent() && reqOpt.get().getUserId() != null) {
            obOpt = onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(reqOpt.get().getUserId());
        } else {
            Optional<Onboarding> directOb = onboardingRepository.findById(id);
            obOpt = directOb.isPresent() ? directOb : onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(id);
        }

        if (reqOpt.isEmpty() && obOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        String actorName = extractStaffActorName();
        String clientId = reqOpt.map(Requirement::getUserId).orElseGet(() -> obOpt.map(Onboarding::getClientId).orElse(id));
        String tenantId = reqOpt.map(Requirement::getTenantId).orElseGet(() -> obOpt.map(Onboarding::getTenantId).orElse("globalisor"));
        if (tenantId == null || tenantId.isEmpty()) tenantId = "globalisor";

        Map<String, Object> baseData = reqOpt.isPresent() && reqOpt.get().getData() != null
                ? new HashMap<>(reqOpt.get().getData())
                : new HashMap<>();
        obOpt.ifPresent(ob -> enrichDataFromOnboarding(baseData, ob));

        String[] allowedKeys = {
                "names", "companyName", "alternativeCompanyName1", "alternativeCompanyName2",
                "companySuffix", "entityType", "jurisdiction",
                "activities", "primarySsic", "secondarySsic", "primaryActivity", "secondaryActivity",
                "primaryActivityCode", "secondaryActivityCode", "customPrimaryActivity", "customSecondaryActivity",
                "office", "hasOwnAddress", "registeredAddress",
                "contact", "shareCapital", "capital", "currency", "shareClass",
                "fye", "financialYearEnd", "fyeDate", "fyeMonth", "fyeDay",
                "directorKycRecords", "directors", "shareholderKycRecords", "shareholders",
                "hasNomineeShareholders", "nomineeShareholderEntries",
                "controllers", "additionalControllers", "hasAdditionalControllers",
                "declaration", "declarationConfirmed", "needNomineeDirector", "step2SubStepIndex",
                "kycSubmissionRef", "kycSubmittedAt"
        };
        for (String k : allowedKeys) {
            if (body.containsKey(k) && body.get(k) != null) {
                baseData.put(k, body.get(k));
            }
        }

        if (baseData.get("names") instanceof List<?> namesList && !namesList.isEmpty()) {
            baseData.put("companyName", String.valueOf(namesList.get(0)));
            if (namesList.size() > 1) baseData.put("alternativeCompanyName1", String.valueOf(namesList.get(1)));
            if (namesList.size() > 2) baseData.put("alternativeCompanyName2", String.valueOf(namesList.get(2)));
        }

        String companyName = extractSafeCompanyName(baseData);
        int uploadedCount = 0;
        for (String listKey : new String[]{"directorKycRecords", "shareholderKycRecords"}) {
            Object rawList = baseData.get(listKey);
            if (rawList instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?>) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> rec = (Map<String, Object>) item;
                        uploadedCount += persistStaffKycDocs(rec, clientId, companyName, tenantId, listKey);
                        for (String nestedKey : new String[]{"authorizedReps", "ubos"}) {
                            Object nested = rec.get(nestedKey);
                            if (nested instanceof List<?> nList) {
                                for (Object nItem : nList) {
                                    if (nItem instanceof Map<?, ?>) {
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> nRec = (Map<String, Object>) nItem;
                                        uploadedCount += persistStaffKycDocs(nRec, clientId, companyName, tenantId, nestedKey);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (baseData.get("directorKycRecords") instanceof List<?> dirKycList) {
            List<Map<String, Object>> normalizedDirs = new ArrayList<>();
            for (Object o : dirKycList) {
                if (o instanceof Map<?, ?> m) {
                    Map<String, Object> dMap = new HashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) dMap.put(String.valueOf(e.getKey()), e.getValue());
                    if (dMap.get("name") == null && dMap.get("fullName") != null) dMap.put("name", dMap.get("fullName"));
                    normalizedDirs.add(dMap);
                }
            }
            baseData.put("directors", normalizedDirs);
        }

        if (baseData.get("shareholderKycRecords") instanceof List<?> shKycList) {
            List<Map<String, Object>> normalizedShs = new ArrayList<>();
            for (Object o : shKycList) {
                if (o instanceof Map<?, ?> m) {
                    Map<String, Object> sMap = new HashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) sMap.put(String.valueOf(e.getKey()), e.getValue());
                    if (sMap.get("name") == null && sMap.get("fullName") != null) sMap.put("name", sMap.get("fullName"));
                    if (sMap.get("type") == null && sMap.get("slotType") != null) {
                        sMap.put("type", String.valueOf(sMap.get("slotType")).contains("corporate") ? "corporate" : "individual");
                    }
                    if (sMap.get("sharePercent") == null && sMap.get("sharePercentage") != null) {
                        sMap.put("sharePercent", sMap.get("sharePercentage"));
                    }
                    normalizedShs.add(sMap);
                }
            }
            baseData.put("shareholders", normalizedShs);
        }

        baseData.put("lastEditedByStaffAt", System.currentTimeMillis());
        baseData.put("lastEditedByStaffName", actorName);

        if (reqOpt.isPresent()) {
            Requirement req = reqOpt.get();
            req.setData(baseData);
            req.setUpdatedAt(new Date());
            requirementRepository.save(req);
        }

        if (obOpt.isPresent()) {
            Onboarding ob = obOpt.get();
            syncStaffUpdatesToOnboarding(ob, baseData, actorName);
            onboardingRepository.save(ob);
            if (clientId != null && chatWebSocketHandler != null) {
                Map<String, Object> event = new HashMap<>();
                event.put("type", "onboarding_update");
                event.put("clientId", clientId);
                event.put("stepKey", "kyc_v2");
                chatWebSocketHandler.broadcastEvent(event);
            }
        }

        ResponseEntity<?> refreshedResp = getApplicationDetails(id);
        Object refreshedBody = refreshedResp.getStatusCode().is2xxSuccessful() ? refreshedResp.getBody() : null;
        Map<String, Object> out = new HashMap<>();
        out.put("success", true);
        out.put("uploadedDocumentsCount", uploadedCount);
        out.put("updatedBy", actorName);
        if (refreshedBody != null) {
            out.put("application", refreshedBody);
        }
        return ResponseEntity.ok(out);
    }

    @SuppressWarnings("unchecked")
    private Object stripLargeDataUrlsVal(Object val) {
        if (val instanceof String s && s.startsWith("data:") && s.length() > 512) {
            return "[UPLOADED_FILE]";
        }
        if (val instanceof Map<?, ?> m) {
            return stripLargeDataUrlsFromMap(m);
        }
        if (val instanceof List<?> list) {
            List<Object> out = new ArrayList<>();
            for (Object item : list) {
                out.add(stripLargeDataUrlsVal(item));
            }
            return out;
        }
        return val;
    }

    private Map<String, Object> stripLargeDataUrlsFromMap(Map<?, ?> src) {
        Map<String, Object> out = new HashMap<>();
        for (Map.Entry<?, ?> e : src.entrySet()) {
            out.put(String.valueOf(e.getKey()), stripLargeDataUrlsVal(e.getValue()));
        }
        return out;
    }

    private String extractStaffActorName() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl ud) {
                String n = ((ud.getFirstName() != null ? ud.getFirstName() : "") + " " + (ud.getLastName() != null ? ud.getLastName() : "")).trim();
                return n.isEmpty() ? ud.getUsername() : n;
            }
        } catch (Exception ignored) {}
        return "Staff/Admin";
    }

    private String extractSafeCompanyName(Map<String, Object> data) {
        if (data == null) return "Globalisor Entity";
        if (data.get("names") instanceof List<?> names && !names.isEmpty() && names.get(0) != null) {
            return String.valueOf(names.get(0)).trim();
        }
        if (data.get("companyName") != null && !String.valueOf(data.get("companyName")).trim().isEmpty()) {
            return String.valueOf(data.get("companyName")).trim();
        }
        return "Globalisor Entity";
    }

    private int persistStaffKycDocs(Map<String, Object> rec, String clientId, String companyName, String tenantId, String category) {
        int count = 0;
        String personName = rec.get("fullName") != null ? String.valueOf(rec.get("fullName")).trim() : (rec.get("name") != null ? String.valueOf(rec.get("name")).trim() : "Party");
        String[][] docFields = {
                {"idDocDataUrl", "idDocPreviewUrl", "idDocFileName", "idDocMimeType", "idDocumentUrl", "ID Document"},
                {"addressDocDataUrl", "addressDocPreviewUrl", "addressDocFileName", "addressDocMimeType", "addressProofUrl", "Address Proof"},
                {"coiDataUrl", "coiPreviewUrl", "coiFileName", "coiMimeType", "coiUrl", "COI / BizFile"},
                {"maDataUrl", "maPreviewUrl", "maFileName", "maMimeType", "maUrl", "M&A / Constitution"},
                {"ownershipChartDataUrl", "ownershipChartPreviewUrl", "ownershipChartFileName", "ownershipChartMimeType", "ownershipChartUrl", "Ownership Chart"}
        };

        for (String[] df : docFields) {
            String dataKey = df[0];
            String previewKey = df[1];
            String nameKey = df[2];
            String mimeKey = df[3];
            String urlKey = df[4];
            String label = df[5];

            Object rawDataUrl = rec.get(dataKey) != null ? rec.get(dataKey) : rec.get(previewKey);
            if (rawDataUrl == null) continue;
            String dataUrl = String.valueOf(rawDataUrl);
            if (!dataUrl.startsWith("data:")) continue;

            try {
                int commaIdx = dataUrl.indexOf(',');
                if (commaIdx <= 0) continue;
                String header = dataUrl.substring(5, commaIdx);
                String mimeType = header.split(";")[0];
                if (rec.get(mimeKey) != null) mimeType = String.valueOf(rec.get(mimeKey));
                String base64 = dataUrl.substring(commaIdx + 1);
                byte[] bytes = java.util.Base64.getDecoder().decode(base64);

                String fileName = rec.get(nameKey) != null ? String.valueOf(rec.get(nameKey)).trim() : (personName + "_" + label + ".bin");
                String ext = fileName.contains(".") ? fileName.substring(fileName.lastIndexOf('.') + 1) : "bin";
                String safeFileName = System.currentTimeMillis() + "_" + fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
                String blobName = String.format("tenants/%s/clients/%s/kyc/%s", tenantId, clientId, safeFileName);

                boolean uploadedToGcp = false;
                if (gcpStorageService != null && gcpStorageService.isInitialized()) {
                    gcpStorageService.uploadFile(blobName, bytes, mimeType);
                    uploadedToGcp = true;
                }

                ClientDocument doc = new ClientDocument();
                doc.setTitle(personName + " - " + label + " (" + fileName + ")");
                doc.setClientId(clientId);
                doc.setCompanyName(companyName);
                doc.setCategory("KYC & Identity");
                doc.setSubFolder(category);
                doc.setSuggestedModule("KYC");
                doc.setOriginalPath(fileName);
                doc.setFileExtension(ext);
                doc.setFileSize((long) bytes.length);
                doc.setTenantId(tenantId);
                if (uploadedToGcp) {
                    doc.setGcsBucket(gcpStorageService.getBucketName());
                    doc.setGcsBlobName(blobName);
                }
                doc.setUploadSource("Staff/Admin Application Edit");
                String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
                doc.setUploadDate(now);
                doc.setDate(now.split(" ")[0]);
                doc.setStatus("pending_review");
                ClientDocument saved = clientDocumentRepository.save(doc);

                String resolvedUrl = uploadedToGcp ? ("/api/documents/" + saved.getId() + "/download") : dataUrl;
                saved.setFile(resolvedUrl);
                clientDocumentRepository.save(saved);

                rec.put(urlKey, resolvedUrl);
                rec.remove(dataKey);
                if (previewKey.equals("idDocPreviewUrl") || previewKey.equals("addressDocPreviewUrl")) {
                    rec.put(previewKey, resolvedUrl);
                }
                count++;
            } catch (Exception ex) {
                System.err.println("Failed to persist staff-uploaded KYC doc: " + ex.getMessage());
            }
        }
        return count;
    }

    @SuppressWarnings("unchecked")
    private void syncStaffUpdatesToOnboarding(Onboarding ob, Map<String, Object> baseData, String actorName) {
        if (ob == null || baseData == null) return;
        if (ob.getDynamicSteps() == null) ob.setDynamicSteps(new HashMap<>());

        Onboarding.OnboardingStep kycV2 = ob.getDynamicSteps().get("kyc_v2");
        if (kycV2 == null) {
            kycV2 = new Onboarding.OnboardingStep("kyc_v2", "KYC v2 Complete State");
            kycV2.setStatus("in_progress");
            ob.getDynamicSteps().put("kyc_v2", kycV2);
        }
        if (kycV2.getData() == null) kycV2.setData(new HashMap<>());

        String[] syncKeys = {
                "directorKycRecords", "shareholderKycRecords", "directors", "shareholders",
                "shareCapital", "capital", "fye", "financialYearEnd", "fyeDate", "fyeMonth", "fyeDay",
                "controllers", "additionalControllers", "hasAdditionalControllers",
                "hasNomineeShareholders", "nomineeShareholderEntries",
                "currency", "ordinaryShares", "ordinarySharePrice", "preferenceShares", "preferenceSharePrice", "shareClass",
                "contact", "names", "companyName", "alternativeCompanyName1", "alternativeCompanyName2",
                "activities", "primarySsic", "secondarySsic", "primaryActivity", "secondaryActivity",
                "office", "hasOwnAddress", "registeredAddress", "declaration", "declarationConfirmed"
        };
        for (String k : syncKeys) {
            if (baseData.containsKey(k) && baseData.get(k) != null) {
                kycV2.getData().put(k, baseData.get(k));
            }
        }

        if (baseData.get("directorKycRecords") instanceof List<?> dirs) {
            if (ob.getStep2DirectorDetails().getData() == null) ob.getStep2DirectorDetails().setData(new HashMap<>());
            ob.getStep2DirectorDetails().getData().put("list", new ArrayList<>(dirs));
        }
        if (baseData.get("shareholderKycRecords") instanceof List<?> shs) {
            List<Object> inds = new ArrayList<>();
            List<Object> corps = new ArrayList<>();
            for (Object o : shs) {
                if (o instanceof Map<?, ?> m) {
                    String st = String.valueOf(m.get("slotType") != null ? m.get("slotType") : m.get("type"));
                    if (st.contains("corporate")) corps.add(m);
                    else inds.add(m);
                }
            }
            if (ob.getStep3IndividualShareholder().getData() == null) ob.getStep3IndividualShareholder().setData(new HashMap<>());
            ob.getStep3IndividualShareholder().getData().put("list", inds);
            if (ob.getStep4CorporateShareholder().getData() == null) ob.getStep4CorporateShareholder().setData(new HashMap<>());
            ob.getStep4CorporateShareholder().getData().put("list", corps);
        }
        if (baseData.get("shareCapital") instanceof Map<?, ?> sc) {
            if (ob.getStepShareCapital().getData() == null) ob.getStepShareCapital().setData(new HashMap<>());
            ob.getStepShareCapital().getData().putAll((Map<String, Object>) sc);
        }
        String fye = baseData.get("financialYearEnd") != null ? String.valueOf(baseData.get("financialYearEnd"))
                : (baseData.get("fyeDate") != null ? String.valueOf(baseData.get("fyeDate")) : null);
        if (fye != null && !fye.isEmpty()) {
            if (ob.getStep7FinalDeclaration().getData() == null) ob.getStep7FinalDeclaration().setData(new HashMap<>());
            ob.getStep7FinalDeclaration().getData().put("fye", fye);
            ob.getStep7FinalDeclaration().getData().put("fyeDate", fye);
        }
        ob.setUpdatedAt(System.currentTimeMillis());
        ob.getAuditLogs().add("Application details edited by " + actorName + " on behalf of client at " + new Date());
    }

    private void putRequirementPaymentFields(Map<String, Object> map, Requirement req) {
        map.put("paymentDecision", req.getPaymentDecision() != null ? req.getPaymentDecision() : "NOT_SET");
        map.put("paymentStatus", req.getPaymentStatus() != null ? req.getPaymentStatus() : "NOT_REQUIRED");
        map.put("paymentCurrency", req.getPaymentCurrency() != null ? req.getPaymentCurrency() : "SGD");
        map.put("paymentTotalAmount", req.getPaymentTotalAmount() != null ? req.getPaymentTotalAmount() : 0.0);
        map.put("paymentItems", req.getPaymentItems() != null ? req.getPaymentItems() : Collections.emptyList());
        map.put("paymentInvoiceId", req.getPaymentInvoiceId());
        map.put("paymentNotes", req.getPaymentNotes());
        map.put("paymentDecidedBy", req.getPaymentDecidedBy());
        map.put("paymentDecidedAt", req.getPaymentDecidedAt());
        map.put("paymentPaidAt", req.getPaymentPaidAt());
        map.put("paymentMethod", req.getPaymentMethod());
        map.put("paymentReference", req.getPaymentReference());
        map.put("acraFilingStatus", req.getAcraFilingStatus() != null ? req.getAcraFilingStatus() : "PENDING_REVIEW");
    }

    private void putOnboardingPaymentFields(Map<String, Object> map, Onboarding ob) {
        map.put("paymentDecision", ob.getPaymentDecision() != null ? ob.getPaymentDecision() : "NOT_SET");
        map.put("paymentStatus", ob.getPaymentStatus() != null ? ob.getPaymentStatus() : "NOT_REQUIRED");
        map.put("paymentCurrency", ob.getPaymentCurrency() != null ? ob.getPaymentCurrency() : "SGD");
        map.put("paymentTotalAmount", ob.getPaymentTotalAmount() != null ? ob.getPaymentTotalAmount() : 0.0);
        map.put("paymentItems", ob.getPaymentItems() != null ? ob.getPaymentItems() : Collections.emptyList());
        map.put("paymentInvoiceId", ob.getPaymentInvoiceId());
        map.put("paymentNotes", ob.getPaymentNotes());
        map.put("paymentDecidedBy", ob.getPaymentDecidedBy());
        map.put("paymentDecidedAt", ob.getPaymentDecidedAt());
        map.put("paymentPaidAt", ob.getPaymentPaidAt());
        map.put("paymentMethod", ob.getPaymentMethod());
        map.put("paymentReference", ob.getPaymentReference());
        map.put("acraFilingStatus", ob.getAcraFilingStatus() != null ? ob.getAcraFilingStatus() : "PENDING_REVIEW");
    }

    @PostMapping({"/admin/applications/{id}/payment-decision", "/applications/{id}/payment-decision"})
    public ResponseEntity<?> setApplicationPaymentDecision(@PathVariable String id,
                                                           @RequestBody Map<String, Object> body) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Requirement req = reqOpt.get();

        String decision = String.valueOf(body.getOrDefault("decision", "")).trim().toUpperCase();
        if (!"COLLECT_NOW".equals(decision) && !"COLLECT_LATER".equals(decision)) {
            return ResponseEntity.badRequest().body(Map.of("error", "decision must be COLLECT_NOW or COLLECT_LATER"));
        }

        String decidedBy = String.valueOf(body.getOrDefault("decidedBy", "Management"));
        String notes = body.get("notes") != null ? String.valueOf(body.get("notes")) : "";
        long now = System.currentTimeMillis();

        if ("COLLECT_LATER".equals(decision)) {
            req.setPaymentDecision("COLLECT_LATER");
            req.setPaymentStatus("DEFERRED");
            req.setAcraFilingStatus("READY_FOR_ACRA");
            req.setPaymentNotes(notes);
            req.setPaymentDecidedBy(decidedBy);
            req.setPaymentDecidedAt(now);
            req.setUpdatedAt(new Date());
            Requirement saved = requirementRepository.save(req);

            if (req.getUserId() != null) {
                onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId()).ifPresent(ob -> {
                    ob.setPaymentDecision("COLLECT_LATER");
                    ob.setPaymentStatus("DEFERRED");
                    ob.setAcraFilingStatus("READY_FOR_ACRA");
                    ob.setPaymentNotes(notes);
                    ob.setPaymentDecidedBy(decidedBy);
                    ob.setPaymentDecidedAt(now);
                    ob.setUpdatedAt(now);
                    onboardingRepository.save(ob);
                });
            }

            Map<String, Object> out = new HashMap<>();
            out.put("id", saved.getId());
            putRequirementPaymentFields(out, saved);
            return ResponseEntity.ok(out);
        }

        String currency = body.get("currency") != null ? String.valueOf(body.get("currency")).trim() : "SGD";
        if (currency.isEmpty()) currency = "SGD";

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rawItems = body.get("items") instanceof List ? (List<Map<String, Object>>) body.get("items") : Collections.emptyList();
        List<Onboarding.PaymentLineItem> obItems = new ArrayList<>();
        List<Invoice.InvoiceLineItem> invItems = new ArrayList<>();
        List<String> serviceNames = new ArrayList<>();
        double totalAmount = 0.0;

        for (Map<String, Object> raw : rawItems) {
            String serviceName = raw.get("serviceName") != null ? String.valueOf(raw.get("serviceName")).trim() : "";
            String desc = raw.get("description") != null ? String.valueOf(raw.get("description")).trim() : "";
            double amt = 0.0;
            if (raw.get("amount") != null) {
                try {
                    amt = Double.parseDouble(String.valueOf(raw.get("amount")));
                } catch (NumberFormatException ignored) {}
            }
            if (serviceName.isEmpty() || amt <= 0) continue;

            Onboarding.PaymentLineItem obItem = new Onboarding.PaymentLineItem();
            obItem.setId(UUID.randomUUID().toString());
            obItem.setServiceName(serviceName);
            obItem.setDescription(desc);
            obItem.setAmount(amt);
            obItems.add(obItem);

            Invoice.InvoiceLineItem invItem = new Invoice.InvoiceLineItem();
            invItem.setServiceName(serviceName);
            invItem.setDescription(desc);
            invItem.setAmount(amt);
            invItems.add(invItem);

            serviceNames.add(serviceName);
            totalAmount += amt;
        }

        if (obItems.isEmpty() || totalAmount <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Please configure at least one service with a positive amount."));
        }

        Invoice invoice = null;
        if (req.getPaymentInvoiceId() != null && !req.getPaymentInvoiceId().isEmpty()) {
            invoice = invoiceRepository.findById(req.getPaymentInvoiceId()).orElse(null);
        }
        if (invoice == null || "Paid".equalsIgnoreCase(invoice.getStatus())) {
            invoice = new Invoice();
        }
        invoice.setClientId(req.getUserId());
        invoice.setRequirementId(req.getId());
        invoice.setCurrency(currency);
        invoice.setTotalAmount(totalAmount);
        invoice.setAmount(String.format("%s %.2f", currency, totalAmount));
        invoice.setStatus("Pending");
        invoice.setDate(java.time.LocalDate.now().toString());
        String dueDate = body.get("dueDate") != null ? String.valueOf(body.get("dueDate")).trim() : "";
        invoice.setDueDate(!dueDate.isEmpty() ? dueDate : java.time.LocalDate.now().plusDays(7).toString());
        invoice.setDescription(String.join(", ", serviceNames));
        invoice.setItems(invItems);
        invoice.setNotes(notes);
        invoice.setCreatedBy(decidedBy);
        Invoice savedInvoice = invoiceRepository.save(invoice);

        req.setPaymentDecision("COLLECT_NOW");
        req.setPaymentStatus("PENDING");
        req.setAcraFilingStatus("AWAITING_PAYMENT");
        req.setPaymentCurrency(currency);
        req.setPaymentTotalAmount(totalAmount);
        req.setPaymentItems(obItems);
        req.setPaymentInvoiceId(savedInvoice.getId());
        req.setPaymentNotes(notes);
        req.setPaymentDecidedBy(decidedBy);
        req.setPaymentDecidedAt(now);
        req.setUpdatedAt(new Date());
        Requirement saved = requirementRepository.save(req);

        final String finalCurrency = currency;
        final double finalTotal = totalAmount;
        if (req.getUserId() != null) {
            onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId()).ifPresent(ob -> {
                ob.setPaymentDecision("COLLECT_NOW");
                ob.setPaymentStatus("PENDING");
                ob.setAcraFilingStatus("AWAITING_PAYMENT");
                ob.setPaymentCurrency(finalCurrency);
                ob.setPaymentTotalAmount(finalTotal);
                ob.setPaymentItems(obItems);
                ob.setPaymentInvoiceId(savedInvoice.getId());
                ob.setPaymentNotes(notes);
                ob.setPaymentDecidedBy(decidedBy);
                ob.setPaymentDecidedAt(now);
                ob.setUpdatedAt(now);
                onboardingRepository.save(ob);
            });
            try {
                notificationService.sendNotification(
                        req.getUserId(),
                        "Payment Required Before ACRA Registration",
                        "Your application has been reviewed. Please complete payment of " + String.format("%s %.2f", currency, totalAmount) + " in Billing & Invoices to proceed with ACRA registration.",
                        "billing",
                        savedInvoice.getId(),
                        "Action Required"
                );
            } catch (Exception ignored) {}
        }

        // Dispatch payment request email to client
        try {
            String recipientEmail = null;
            String clientName = "Valued Client";
            if (req.getUserId() != null) {
                Optional<User> uOpt = userRepository.findById(req.getUserId());
                if (uOpt.isPresent()) {
                    User u = uOpt.get();
                    recipientEmail = u.getEmail();
                    String full = ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim();
                    if (!full.isEmpty()) clientName = full;
                }
            }
            if ((recipientEmail == null || recipientEmail.trim().isEmpty()) && req.getData() != null && req.getData().get("contact") instanceof Map) {
                Map<?, ?> c = (Map<?, ?>) req.getData().get("contact");
                if (c.get("email") != null) recipientEmail = String.valueOf(c.get("email"));
                if ("Valued Client".equals(clientName) && c.get("firstName") != null) {
                    clientName = String.valueOf(c.get("firstName")) + (c.get("lastName") != null ? " " + c.get("lastName") : "");
                }
            }
            String companyName = "Singapore Pte Ltd";
            if (req.getData() != null && req.getData().get("names") instanceof List && !((List<?>) req.getData().get("names")).isEmpty()) {
                companyName = String.valueOf(((List<?>) req.getData().get("names")).get(0));
            }
            if (recipientEmail != null && !recipientEmail.trim().isEmpty()) {
                emailService.sendPaymentRequestEmail(
                        recipientEmail,
                        clientName,
                        companyName,
                        resolveApplicationDisplayId(req),
                        currency,
                        totalAmount,
                        obItems,
                        savedInvoice.getDueDate(),
                        notes,
                        savedInvoice.getId(),
                        req.getTenantId()
                );
            }
        } catch (Exception ignored) {}

        Map<String, Object> out = new HashMap<>();
        out.put("id", saved.getId());
        putRequirementPaymentFields(out, saved);
        return ResponseEntity.ok(out);
    }

    @PostMapping({"/admin/applications/{id}/payment-confirm", "/applications/{id}/payment-confirm"})
    public ResponseEntity<?> confirmApplicationPayment(@PathVariable String id,
                                                       @RequestBody Map<String, Object> body) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Requirement req = reqOpt.get();

        String method = String.valueOf(body.getOrDefault("paymentMethod", "Online / Bank Transfer"));
        String reference = String.valueOf(body.getOrDefault("paymentReference", ""));
        long now = System.currentTimeMillis();

        req.setPaymentStatus("PAID");
        req.setPaymentPaidAt(now);
        req.setPaymentMethod(method);
        req.setPaymentReference(reference);
        req.setAcraFilingStatus("READY_FOR_ACRA");
        req.setUpdatedAt(new Date());

        if (req.getPaymentInvoiceId() != null && !req.getPaymentInvoiceId().isEmpty()) {
            invoiceRepository.findById(req.getPaymentInvoiceId()).ifPresent(inv -> {
                inv.setStatus("Paid");
                inv.setPaidAt(now);
                inv.setPaymentMethod(method);
                inv.setPaymentReference(reference);
                invoiceRepository.save(inv);
            });
        }

        Requirement saved = requirementRepository.save(req);

        if (req.getUserId() != null) {
            onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId()).ifPresent(ob -> {
                ob.setPaymentStatus("PAID");
                ob.setPaymentPaidAt(now);
                ob.setPaymentMethod(method);
                ob.setPaymentReference(reference);
                ob.setAcraFilingStatus("READY_FOR_ACRA");
                ob.setUpdatedAt(now);
                onboardingRepository.save(ob);
            });
            try {
                notificationService.sendNotification(
                        req.getUserId(),
                        "Payment Received — Ready for ACRA Filing",
                        "Thank you! Your payment has been confirmed. Our team can now proceed with official ACRA company registration.",
                        "billing",
                        req.getPaymentInvoiceId(),
                        "Info"
                );
            } catch (Exception ignored) {}
        }

        Map<String, Object> out = new HashMap<>();
        out.put("id", saved.getId());
        putRequirementPaymentFields(out, saved);
        return ResponseEntity.ok(out);
    }

    @GetMapping({"/admin/applications/{id}/emails", "/applications/{id}/emails"})
    public ResponseEntity<?> getApplicationEmails(@PathVariable String id) {
        if (emailLogRepository == null) {
            return ResponseEntity.ok(java.util.Collections.emptyList());
        }
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        String ref = id;
        if (reqOpt.isPresent() && reqOpt.get().getApplicationReferenceNo() != null) {
            ref = reqOpt.get().getApplicationReferenceNo();
        }
        List<com.globalisor.backend.model.EmailLog> logs = emailLogRepository.findByApplicationReferenceNoOrderBySentAtDesc(ref);
        return ResponseEntity.ok(logs);
    }

    @PostMapping({"/admin/applications/{id}/approve", "/applications/{id}/approve"})
    public ResponseEntity<?> approveApplication(@PathVariable String id, @RequestBody(required = false) Map<String, Object> body) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (!reqOpt.isPresent()) {
            return ResponseEntity.notFound().build();
        }

        Requirement req = reqOpt.get();
        req.setStatus("approved");
        req.setReviewedAt(new Date());

        String staffId = body != null && body.containsKey("staffId") ? String.valueOf(body.get("staffId")) : null;
        String staffName = body != null && body.containsKey("staffName") ? String.valueOf(body.get("staffName")) : null;
        String priority = body != null && body.containsKey("priority") ? String.valueOf(body.get("priority")) : "HIGH";
        String notes = body != null && body.containsKey("notes") ? String.valueOf(body.get("notes")) : "";

        // Resolve staff details if only id or only name passed
        if (staffId != null && !staffId.isEmpty() && (staffName == null || staffName.isEmpty())) {
            userRepository.findById(staffId).ifPresent(u -> {
                req.setAssignedStaffName(((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim());
            });
        }
        if (staffName != null && !staffName.isEmpty()) {
            req.setStaff(staffName);
            req.setAssignedStaffName(staffName);
        }
        if (staffId != null && !staffId.isEmpty()) {
            req.setAssignedStaffId(staffId);
        }

        requirementRepository.save(req);

        // 1. Activate client user
        Optional<User> clientOpt = userRepository.findById(req.getUserId());
        String companyName = "New Company";
        String clientFullName = "Client";
        String clientEmail = "";
        
        if (req.getData() != null && req.getData().containsKey("names")) {
            Object namesObj = req.getData().get("names");
            if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                companyName = String.valueOf(((List<?>) namesObj).get(0));
            }
        }

        if (clientOpt.isPresent()) {
            User client = clientOpt.get();
            client.setStatus("ACTIVE");
            client.setRole("CLIENT");
            if (companyName != null && !companyName.isEmpty() && !"New Company".equals(companyName)) {
                client.setCompanyName(companyName);
            }
            if (staffId != null && !staffId.isEmpty()) {
                client.setAssignedStaffId(staffId);
                client.setAssignedStaffName(req.getAssignedStaffName());
                client.setAssignedAt(System.currentTimeMillis());
            }
            userRepository.save(client);
            clientFullName = ((client.getFirstName() != null ? client.getFirstName() : "") + " " + (client.getLastName() != null ? client.getLastName() : "")).trim();
            clientEmail = client.getEmail();
        }

        // Activate Onboarding and unlock Client Portal
        try {
            final String fClientFullName = clientFullName;
            final String fClientEmail = clientEmail;
            Optional<Onboarding> obOpt = onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId());
            Onboarding ob = obOpt.orElseGet(() -> {
                Onboarding newOb = new Onboarding();
                newOb.setClientId(req.getUserId());
                newOb.setDisplayClientId("CL-" + (System.currentTimeMillis() % 100000));
                newOb.setClientName(fClientFullName);
                newOb.setClientEmail(fClientEmail);
                newOb.setCreatedAt(System.currentTimeMillis());
                return newOb;
            });
            ob.setStatus("approved");
            ob.setPortalActivated(true);
            ob.setProgressPercent(100);
            ob.setUpdatedAt(System.currentTimeMillis());
            ob.getAuditLogs().add("Application verified and approved by admin. Client portal access activated at " + new Date());
            onboardingRepository.save(ob);
        } catch (Exception obEx) {
            System.err.println("Could not activate onboarding on approval: " + obEx.getMessage());
        }

        // 2. Create Task in Kanban / Task Management
        try {
            com.globalisor.backend.model.Task task = new com.globalisor.backend.model.Task();
            task.setTitle("Incorporate " + companyName + " (ACRA Name Reservation & Filing)");
            task.setDescription("Application approved by Admin. Review shareholder details, draft Constitution, and proceed with ACRA incorporation filing.\n\n" + (notes != null && !notes.isEmpty() ? "Admin Notes: " + notes : ""));
            task.setCategory("Incorporation");
            task.setType("REQUEST");
            task.setTaskScope("CLIENT");
            task.setIsInternal(false);
            task.setStatus("PENDING");
            task.setPriority(priority != null && !priority.isEmpty() ? priority.toUpperCase() : "HIGH");
            task.setClientId(req.getUserId());
            task.setClientName(clientFullName);
            task.setClientEmail(clientEmail);
            task.setCompanyName(companyName);
            
            if (staffId != null && !staffId.isEmpty()) {
                task.setAssignedTo(com.globalisor.backend.model.Task.UserRef.builder()
                        .id(staffId)
                        .name(req.getAssignedStaffName() != null ? req.getAssignedStaffName() : "Staff Member")
                        .role("STAFF")
                        .build());
            }

            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
            task.setDueDate(sdf.format(new Date(System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000))); // 7 days from now
            taskService.createTask(task);
        } catch (Exception e) {
            System.err.println("Could not auto-create Task on approval: " + e.getMessage());
        }

        // 3. Send notifications
        try {
            notificationService.sendNotification(
                    req.getUserId(),
                    "Application Approved!",
                    "Congratulations! Your incorporation application for " + companyName + " has been approved.",
                    "application_approved",
                    req.getId(),
                    "Critical"
            );

            if (staffId != null && !staffId.isEmpty()) {
                notificationService.sendNotification(
                        staffId,
                        "New Incorporation Task Assigned",
                        "You have been assigned to handle the incorporation for " + companyName + " (" + clientFullName + ").",
                        "task_assignment",
                        req.getId(),
                        "Info"
                );
            }
        } catch (Exception e) {}

        // 4. Send formal Step 2 Approval & ACRA Document Request Email with 1-Click Magic Link
        if (emailService != null && clientEmail != null && !clientEmail.isEmpty()) {
            try {
                String magicToken = "";
                if (jwtUtils != null) {
                    magicToken = jwtUtils.generateTokenFromEmail(req.getUserId() != null ? req.getUserId() : clientEmail);
                }
                String plainPassword = clientOpt.isPresent() && clientOpt.get().getPlainPassword() != null 
                        ? clientOpt.get().getPlainPassword() : "Glob-8822";
                String appRef = req.getApplicationReferenceNo() != null ? req.getApplicationReferenceNo() : id;

                emailService.sendApplicationApprovedDocumentRequestEmail(
                        clientEmail,
                        clientFullName,
                        companyName,
                        appRef,
                        plainPassword,
                        magicToken,
                        req.getData()
                );
            } catch (Exception mailEx) {
                System.err.println("Could not dispatch approval document request email: " + mailEx.getMessage());
            }
        }

        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("message", "Application approved successfully, client activated, and staff task created.");
        resp.put("requirement", req);
        return ResponseEntity.ok(resp);
    }

    @PostMapping(value = {"/applications/{id}/resend-approval-email", "/admin/applications/{id}/resend-approval-email"})
    public ResponseEntity<?> resendApprovalEmail(@PathVariable String id) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (reqOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Requirement req = reqOpt.get();

        String clientEmail = "";
        String clientFullName = "";
        String plainPassword = "Glob-8822";

        Optional<User> clientOpt = req.getUserId() != null ? userRepository.findById(req.getUserId()) : Optional.empty();
        if (clientOpt.isPresent()) {
            User client = clientOpt.get();
            clientEmail = client.getEmail() != null ? client.getEmail() : "";
            clientFullName = ((client.getFirstName() != null ? client.getFirstName() : "") + " " + (client.getLastName() != null ? client.getLastName() : "")).trim();
            if (client.getPlainPassword() != null && !client.getPlainPassword().isEmpty()) {
                plainPassword = client.getPlainPassword();
            }
        }

        Map<String, Object> data = req.getData();
        String companyName = "New Company";
        if (data != null) {
            if (data.get("names") instanceof List<?> names && !names.isEmpty() && names.get(0) != null) {
                companyName = String.valueOf(names.get(0));
            } else if (data.get("proposedCompanyNames") instanceof List<?> names && !names.isEmpty() && names.get(0) != null) {
                companyName = String.valueOf(names.get(0));
            } else if (data.get("companyName") != null) {
                companyName = String.valueOf(data.get("companyName"));
            }
            Object contactObj = data.get("contact") instanceof Map ? data.get("contact") : data.get("applicant");
            if (contactObj instanceof Map<?, ?> cm) {
                if (clientEmail.isEmpty() && cm.get("email") != null) clientEmail = String.valueOf(cm.get("email")).trim();
                if (clientFullName.isEmpty()) {
                    String fn = cm.get("firstName") != null ? String.valueOf(cm.get("firstName")) : "";
                    String ln = cm.get("lastName") != null ? String.valueOf(cm.get("lastName")) : "";
                    clientFullName = (fn + " " + ln).trim();
                    if (clientFullName.isEmpty() && cm.get("name") != null) clientFullName = String.valueOf(cm.get("name")).trim();
                }
            }
            if (clientEmail.isEmpty() && data.get("email") != null) {
                clientEmail = String.valueOf(data.get("email")).trim();
            }
        }

        if (clientEmail.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Client email address not found for this application."));
        }

        String magicToken = "";
        if (jwtUtils != null) {
            magicToken = jwtUtils.generateTokenFromEmail(req.getUserId() != null ? req.getUserId() : clientEmail);
        }
        String appRef = req.getApplicationReferenceNo() != null ? req.getApplicationReferenceNo() : id;

        boolean dispatched = emailService != null && emailService.sendApplicationApprovedDocumentRequestEmail(
                clientEmail,
                clientFullName,
                companyName,
                appRef,
                plainPassword,
                magicToken,
                data
        );

        return ResponseEntity.ok(Map.of(
                "success", true,
                "emailDispatched", dispatched,
                "recipientEmail", clientEmail,
                "companyName", companyName
        ));
    }

    @PostMapping(value = {"/applications/{id}/name-check", "/admin/applications/{id}/name-check"})
    public ResponseEntity<?> saveApplicationNameCheck(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (reqOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Requirement req = reqOpt.get();
        Map<String, Object> data = req.getData() != null ? new HashMap<>(req.getData()) : new HashMap<>();

        @SuppressWarnings("unchecked")
        Map<String, Object> nameChecks = data.get("nameChecks") instanceof Map<?, ?>
                ? new HashMap<>((Map<String, Object>) data.get("nameChecks"))
                : new HashMap<>();

        String name = body.get("name") != null ? String.valueOf(body.get("name")).trim() : "";
        String key = body.get("index") != null ? "names[" + body.get("index") + "]" : "";
        Map<String, Object> entry = new HashMap<>(body);
        entry.put("checkedAt", System.currentTimeMillis());

        if (!key.isEmpty()) nameChecks.put(key, entry);
        if (!name.isEmpty()) nameChecks.put(name, entry);

        data.put("nameChecks", nameChecks);
        req.setData(data);
        req.setUpdatedAt(new Date());
        requirementRepository.save(req);

        return ResponseEntity.ok(Map.of("success", true, "nameChecks", nameChecks));
    }

    @PostMapping(value = {"/applications/{id}/pickup", "/admin/applications/{id}/pickup"})
    public ResponseEntity<?> pickupApplication(@PathVariable String id, @RequestBody(required = false) Map<String, Object> body) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (!reqOpt.isPresent()) {
            return ResponseEntity.notFound().build();
        }

        Requirement req = reqOpt.get();
        String staffId = body != null && body.containsKey("staffId") ? String.valueOf(body.get("staffId")) : null;
        String staffName = body != null && body.containsKey("staffName") ? String.valueOf(body.get("staffName")) : null;

        // Try getting logged in user if not provided in body
        if ((staffId == null || staffId.isEmpty()) || (staffName == null || staffName.isEmpty())) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof UserDetailsImpl) {
                UserDetailsImpl userDetails = (UserDetailsImpl) authentication.getPrincipal();
                if (staffId == null || staffId.isEmpty()) staffId = userDetails.getId();
                if (staffName == null || staffName.isEmpty()) {
                    staffName = ((userDetails.getFirstName() != null ? userDetails.getFirstName() : "") + " " + (userDetails.getLastName() != null ? userDetails.getLastName() : "")).trim();
                    if (staffName.isEmpty()) staffName = userDetails.getUsername();
                }
            }
        }

        // If staffId provided but not staffName, resolve from userRepository
        if (staffId != null && !staffId.isEmpty() && (staffName == null || staffName.isEmpty())) {
            userRepository.findById(staffId).ifPresent(u -> {
                req.setAssignedStaffName(((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim());
            });
        }

        if (staffName != null && !staffName.isEmpty()) {
            req.setStaff(staffName);
            req.setAssignedStaffName(staffName);
        }
        if (staffId != null && !staffId.isEmpty()) {
            req.setAssignedStaffId(staffId);
        }

        req.setStatus("In Progress");
        req.setUpdatedAt(new Date());
        Requirement saved = requirementRepository.save(req);

        // Sync to Onboarding if exists
        try {
            onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId()).ifPresent(ob -> {
                ob.setUpdatedAt(System.currentTimeMillis());
                ob.getAuditLogs().add("Application picked up by staff member " + req.getAssignedStaffName() + " at " + new Date());
                onboardingRepository.save(ob);
            });
        } catch (Exception ignored) {}

        // Resolve company name and client name
        String companyName = "Singapore Pte Ltd";
        if (req.getData() != null && req.getData().containsKey("names")) {
            Object namesObj = req.getData().get("names");
            if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                companyName = String.valueOf(((List<?>) namesObj).get(0));
            }
        }
        String clientFullName = "Applicant";
        String clientEmail = "";
        if (req.getUserId() != null) {
            Optional<User> clientOpt = userRepository.findById(req.getUserId());
            if (clientOpt.isPresent()) {
                User client = clientOpt.get();
                clientFullName = ((client.getFirstName() != null ? client.getFirstName() : "") + " " + (client.getLastName() != null ? client.getLastName() : "")).trim();
                clientEmail = client.getEmail();
                if (staffId != null && !staffId.isEmpty()) {
                    client.setAssignedStaffId(staffId);
                    client.setAssignedStaffName(req.getAssignedStaffName());
                    client.setAssignedAt(System.currentTimeMillis());
                    userRepository.save(client);
                }
            }
        }

        // Auto-create Task in Kanban / Task Management for the staff member
        try {
            com.globalisor.backend.model.Task task = new com.globalisor.backend.model.Task();
            task.setTitle("Incorporate " + companyName + " (ACRA Name Reservation & Filing)");
            task.setDescription("Application picked up by staff " + req.getAssignedStaffName() + ". Proceed with constitution drafting, client identity verification, and ACRA filing.");
            task.setCategory("Incorporation");
            task.setType("REQUEST");
            task.setTaskScope("CLIENT");
            task.setIsInternal(false);
            task.setStatus("IN_PROGRESS");
            task.setPriority("HIGH");
            task.setClientId(req.getUserId());
            task.setClientName(clientFullName);
            task.setClientEmail(clientEmail);
            task.setCompanyName(companyName);
            if (staffId != null && !staffId.isEmpty()) {
                task.setAssignedTo(com.globalisor.backend.model.Task.UserRef.builder()
                        .id(staffId)
                        .name(req.getAssignedStaffName() != null ? req.getAssignedStaffName() : "Staff Member")
                        .role("STAFF")
                        .build());
            }
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
            task.setDueDate(sdf.format(new Date(System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)));
            taskService.createTask(task);
        } catch (Exception e) {
            System.err.println("Could not auto-create Task on application pickup: " + e.getMessage());
        }

        // Send notifications
        try {
            // Notify Admin
            notificationService.sendNotification(
                    "admin",
                    "Application Picked Up",
                    req.getAssignedStaffName() + " has picked up the incorporation application for " + companyName + ".",
                    "application_pickup",
                    req.getId(),
                    "Info",
                    "applications.html"
            );
            // Notify Client
            if (req.getUserId() != null) {
                notificationService.sendNotification(
                        req.getUserId(),
                        "Staff Assigned to Your Application",
                        req.getAssignedStaffName() + " has picked up your incorporation application for " + companyName + " and is now processing it.",
                        "staff_assigned",
                        req.getId(),
                        "Info"
                );
            }
        } catch (Exception ignored) {}

        Map<String, Object> pickupResp = new HashMap<>();
        pickupResp.put("success", true);
        pickupResp.put("message", "Application picked up successfully by " + req.getAssignedStaffName());
        pickupResp.put("requirement", saved);
        return ResponseEntity.ok(pickupResp);
    }

    @PostMapping({"/applications/{id}/sync-compliancebox", "/admin/applications/{id}/sync-compliancebox"})
    public ResponseEntity<?> syncApplicationComplianceBox(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> result = complianceBoxService.syncApplication(id, body);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().body(result);
        }
    }

    @GetMapping({"/applications/compliancebox/status", "/admin/applications/compliancebox/status"})
    public ResponseEntity<?> getComplianceBoxStatus() {
        return ResponseEntity.ok(complianceBoxService.refreshBrowserToken());
    }

    @PostMapping({"/applications/compliancebox/token", "/admin/applications/compliancebox/token"})
    public ResponseEntity<?> updateComplianceBoxToken(@RequestBody Map<String, Object> body) {
        String token = body != null && body.containsKey("token") ? String.valueOf(body.get("token")).trim() : "";
        if (token.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Token is required"));
        }
        complianceBoxService.saveToken(token);
        return ResponseEntity.ok(Map.of("success", true, "message", "ComplianceBox token updated successfully in database", "token", token));
    }

    @GetMapping({"/applications/compliancebox/token", "/admin/applications/compliancebox/token"})
    public ResponseEntity<?> getComplianceBoxToken() {
        String token = complianceBoxService.resolveToken();
        return ResponseEntity.ok(Map.of("success", true, "token", token));
    }

    @PostMapping({"/admin/applications/{id}/reject", "/applications/{id}/reject"})
    public ResponseEntity<?> rejectApplication(@PathVariable String id, @RequestBody(required = false) Map<String, Object> body) {
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (!reqOpt.isPresent()) {
            return ResponseEntity.notFound().build();
        }

        Requirement req = reqOpt.get();
        req.setStatus("rejected");
        req.setReviewedAt(new Date());

        String reason = body != null && body.containsKey("reason") ? String.valueOf(body.get("reason")) : "Application returned for revision.";
        req.setRejectionReason(reason);

        requirementRepository.save(req);

        // Update user status
        userRepository.findById(req.getUserId()).ifPresent(u -> {
            u.setStatus("REJECTED");
            userRepository.save(u);
        });

        // Sync Onboarding status
        try {
            Optional<Onboarding> obOpt = onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(req.getUserId());
            if (obOpt.isPresent()) {
                Onboarding ob = obOpt.get();
                ob.setStatus("rejected");
                ob.setPortalActivated(false);
                ob.getAuditLogs().add("Application marked as changes required by admin. Reason: " + reason + " at " + new Date());
                onboardingRepository.save(ob);
            }
        } catch (Exception obEx) {
            System.err.println("Could not update onboarding on rejection: " + obEx.getMessage());
        }

        // Send notification to Client with reason
        try {
            notificationService.sendNotification(
                    req.getUserId(),
                    "Application Needs Revision",
                    "Your application requires attention: " + reason,
                    "application_rejected",
                    req.getId(),
                    "Warning"
            );
        } catch (Exception e) {}

        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("message", "Application marked as rejected / needs revision.");
        resp.put("requirement", req);
        return ResponseEntity.ok(resp);
    }

    @DeleteMapping({"/admin/applications/all", "/applications/all"})
    public ResponseEntity<?> deleteAllApplications() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Requirement> toDeleteReqs = requirementRepository.findAll().stream()
                .filter(r -> TenantContext.matchesTenant(r.getTenantId(), activeTenant))
                .filter(r -> {
                    String st = r.getStatus() != null ? r.getStatus().toLowerCase() : "";
                    return !st.contains("approved") && !st.contains("completed") && !st.contains("verified");
                })
                .collect(Collectors.toList());
        requirementRepository.deleteAll(toDeleteReqs);

        long onbCount = 0;
        if (onboardingRepository != null) {
            List<Onboarding> toDeleteOnb = onboardingRepository.findAll().stream()
                    .filter(o -> TenantContext.matchesTenant(o.getTenantId(), activeTenant))
                    .filter(o -> {
                        String st = o.getStatus() != null ? o.getStatus().toLowerCase() : "";
                        return !st.contains("approved") && !st.contains("completed") && !st.contains("in_progress");
                    })
                    .collect(Collectors.toList());
            onbCount = toDeleteOnb.size();
            onboardingRepository.deleteAll(toDeleteOnb);
        }
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Pending/rejected applications for tenant '" + activeTenant + "' cleared safely (approved companies preserved).",
                "deletedRequirements", toDeleteReqs.size(),
                "deletedOnboardings", onbCount
        ));
    }

    @DeleteMapping({"/admin/applications/{id}", "/applications/{id}"})
    public ResponseEntity<?> deleteApplicationById(@PathVariable String id) {
        boolean deleted = false;
        Optional<Requirement> reqOpt = findRequirementFlexible(id);
        if (reqOpt.isPresent()) {
            String uId = reqOpt.get().getUserId();
            requirementRepository.delete(reqOpt.get());
            deleted = true;
            if (uId != null && onboardingRepository != null) {
                onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(uId).ifPresent(onboardingRepository::delete);
            }
        }

        if (onboardingRepository != null) {
            if (onboardingRepository.existsById(id)) {
                onboardingRepository.deleteById(id);
                deleted = true;
            }
            String cleanId = id.replace("APP-", "").replace("ONB-", "").trim();
            if (!cleanId.isEmpty() && onboardingRepository.existsById(cleanId)) {
                onboardingRepository.deleteById(cleanId);
                deleted = true;
            }
        }

        if (deleted) {
            return ResponseEntity.ok(Map.of("success", true, "message", "Application " + id + " deleted successfully."));
        }
        return ResponseEntity.status(404).body(Map.of("success", false, "message", "Application not found."));
    }

    @PostMapping("/documents/request")
    public ResponseEntity<?> requestDocument(@RequestBody Map<String, String> body) {
        String clientId = body.get("clientId");
        String documentType = body.get("documentType");
        
        if (clientId == null || documentType == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "clientId and documentType are required"));
        }
        
        try {
            // Client Notification
            notificationService.sendNotification(
                    clientId,
                    "Document Upload Request",
                    "Please upload your " + documentType + " as requested.",
                    "document_request",
                    documentType,
                    "Warning"
            );
        } catch (Exception e) {}
        
        return ResponseEntity.ok(Map.of("success", true));
    }



    @GetMapping("/services/debug/{id}")
    public ResponseEntity<?> debugService(@PathVariable String id) {
        Optional<Requirement> reqOpt = requirementRepository.findById(id);
        if (reqOpt.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(reqOpt.get());
    }

    @PostMapping("/admin/staff")
    public ResponseEntity<?> createStaff(@RequestBody Map<String, String> body) {
        String firstName = body.get("firstName") != null ? body.get("firstName").trim() : "";
        String lastName = body.get("lastName") != null ? body.get("lastName").trim() : "";
        String email = body.get("email") != null ? body.get("email").trim() : "";
        String department = body.get("department") != null ? body.get("department").trim() : "Corporate Secretarial & Incorporation";
        String designation = body.get("designation") != null ? body.get("designation").trim() : "Senior Operations Specialist";
        String rawPassword = body.get("password") != null && !body.get("password").trim().isEmpty() ? body.get("password").trim() : null;
        String phone = body.get("phone") != null ? body.get("phone").trim() : "";

        // If email not provided, generate email: firstname.lastname@globalisor.com
        if (email.isEmpty()) {
            String baseEmail = (firstName + "." + lastName).toLowerCase().replaceAll("[^a-z0-9]", "");
            if (baseEmail.isEmpty()) baseEmail = "staff";
            email = baseEmail + "@globalisor.com";
            String encryptedEmail = encryptionUtils.encryptQueryable(email);
            int suffix = 1;
            while (userRepository.existsByEmail(encryptedEmail)) {
                email = baseEmail + suffix + "@globalisor.com";
                encryptedEmail = encryptionUtils.encryptQueryable(email);
                suffix++;
            }
        } else {
            String encryptedEmail = encryptionUtils.encryptQueryable(email);
            if (userRepository.existsByEmail(encryptedEmail)) {
                return ResponseEntity.badRequest().body(Map.of("message", "Error: Email is already registered."));
            }
        }

        // Generate password if none provided: Glob-[4-digit-number]
        if (rawPassword == null || rawPassword.isEmpty()) {
            int randomNum = (int) (Math.random() * 9000) + 1000;
            rawPassword = "Glob-" + randomNum;
        }
        String encodedPassword = encoder.encode(rawPassword);

        User staff = new User(firstName, lastName, email, encodedPassword);
        staff.setRole("STAFF");
        staff.setTenantId(TenantContext.resolveTenantId(httpServletRequest));
        staff.setPlainPassword(rawPassword);
        staff.setDepartment(department);
        staff.setDesignation(designation);
        staff.setPhone(phone);
        staff.setOnlineStatus("ONLINE");
        staff.setCardStatus("ACTIVE");
        userRepository.save(staff);

        try {
            Map<String, Object> event = new HashMap<>();
            event.put("type", "new_user");
            Map<String, Object> uMap = new HashMap<>();
            uMap.put("id", staff.getId());
            uMap.put("name", (staff.getFirstName() + " " + staff.getLastName()).trim());
            uMap.put("role", staff.getRole());
            uMap.put("email", staff.getEmail());
            event.put("user", uMap);
            chatWebSocketHandler.broadcastEvent(event);
        } catch (Exception e) {
            // ignore
        }

        Map<String, Object> response = new HashMap<>();
        response.put("email", email);
        response.put("password", rawPassword);
        response.put("id", staff.getId());
        response.put("firstName", firstName);
        response.put("lastName", lastName);
        response.put("department", department);
        response.put("designation", designation);
        response.put("phone", phone);
        response.put("onlineStatus", staff.getOnlineStatus());

        return ResponseEntity.ok(response);
    }

    @GetMapping("/admin/staff")
    public ResponseEntity<?> getStaff() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<User> users = userRepository.findAll();
        List<Map<String, Object>> staffList = new ArrayList<>();
        for (User u : users) {
            if ("STAFF".equalsIgnoreCase(u.getRole()) && TenantContext.matchesTenant(u.getTenantId(), activeTenant)) {
                Map<String, Object> staff = new HashMap<>();
                staff.put("id", u.getId());
                staff.put("firstName", u.getFirstName());
                staff.put("lastName", u.getLastName());
                staff.put("email", u.getEmail());
                staff.put("password", u.getPlainPassword() != null ? u.getPlainPassword() : "password123");
                staff.put("department", u.getDepartment() != null ? u.getDepartment() : "Corporate Secretarial & Incorporation");
                staff.put("designation", u.getDesignation() != null ? u.getDesignation() : "Senior Operations Specialist");
                staff.put("onlineStatus", u.getOnlineStatus() != null ? u.getOnlineStatus() : "ONLINE");
                staff.put("phone", u.getPhone() != null ? u.getPhone() : "");
                staff.put("lastLoginTime", u.getLastLoginTime() != null ? u.getLastLoginTime() : (u.getLastSeenTime() != null ? u.getLastSeenTime() : null));
                staff.put("lastLoginAt", u.getLastLoginAt());
                staff.put("lastSeenTime", u.getLastSeenTime());
                staffList.add(staff);
            }
        }
        return ResponseEntity.ok(staffList);
    }

    @PutMapping("/admin/staff/update")
    public ResponseEntity<?> updateStaff(@RequestBody Map<String, String> body) {
        String id = body.get("id");
        String origEmail = body.get("origEmail");
        String email = body.get("email");
        String firstName = body.get("firstName");
        String lastName = body.get("lastName");
        String department = body.get("department");
        String designation = body.get("designation");
        String password = body.get("password");
        String onlineStatus = body.get("onlineStatus");
        String phone = body.get("phone");

        User staff = null;
        if (id != null && !id.trim().isEmpty()) {
            staff = userRepository.findById(id).orElse(null);
        }
        if (staff == null && origEmail != null && !origEmail.trim().isEmpty()) {
            String encryptedOrigEmail = encryptionUtils.encryptQueryable(origEmail);
            staff = userRepository.findByEmail(encryptedOrigEmail).orElse(null);
            if (staff == null) {
                staff = userRepository.findAll().stream()
                        .filter(u -> u.getEmail() != null && u.getEmail().equalsIgnoreCase(origEmail))
                        .findFirst().orElse(null);
            }
        }
        if (staff == null && email != null && !email.trim().isEmpty()) {
            String encryptedEmail = encryptionUtils.encryptQueryable(email);
            staff = userRepository.findByEmail(encryptedEmail).orElse(null);
            if (staff == null) {
                staff = userRepository.findAll().stream()
                        .filter(u -> u.getEmail() != null && u.getEmail().equalsIgnoreCase(email))
                        .findFirst().orElse(null);
            }
        }

        if (staff == null) {
            return ResponseEntity.notFound().build();
        }

        if (firstName != null) staff.setFirstName(firstName.trim());
        if (lastName != null) staff.setLastName(lastName.trim());
        if (department != null) staff.setDepartment(department.trim());
        if (designation != null) staff.setDesignation(designation.trim());
        if (onlineStatus != null) staff.setOnlineStatus(onlineStatus.trim());
        if (phone != null) staff.setPhone(phone.trim());

        if (email != null && !email.trim().isEmpty() && !email.equalsIgnoreCase(staff.getEmail())) {
            String checkEmail = email.trim();
            String encryptedCheck = encryptionUtils.encryptQueryable(checkEmail);
            Optional<User> existingOpt = userRepository.findByEmail(encryptedCheck);
            if (existingOpt.isPresent() && !existingOpt.get().getId().equals(staff.getId())) {
                return ResponseEntity.badRequest().body(Map.of("message", "Error: New email is already used by another account."));
            }
            staff.setEmail(checkEmail);
        }

        if (password != null && !password.trim().isEmpty()) {
            staff.setPlainPassword(password.trim());
            staff.setPassword(encoder.encode(password.trim()));
        }

        userRepository.save(staff);

        Map<String, Object> response = new HashMap<>();
        response.put("id", staff.getId());
        response.put("email", staff.getEmail());
        response.put("firstName", staff.getFirstName());
        response.put("lastName", staff.getLastName());
        response.put("department", staff.getDepartment());
        response.put("designation", staff.getDesignation());
        response.put("password", staff.getPlainPassword());
        response.put("onlineStatus", staff.getOnlineStatus());
        response.put("phone", staff.getPhone());

        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/admin/staff/{id}")
    public ResponseEntity<?> deleteStaff(@PathVariable String id) {
        Optional<User> userOpt = userRepository.findById(id);
        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        User staffUser = userOpt.get();
        String staffName = ((staffUser.getFirstName() != null ? staffUser.getFirstName() : "") + " " + (staffUser.getLastName() != null ? staffUser.getLastName() : "")).trim();

        userRepository.deleteById(id);

        // Clean up client assignments referencing deleted staff
        List<User> allClients = userRepository.findAll().stream()
                .filter(u -> !"STAFF".equalsIgnoreCase(u.getRole()) && !"ADMIN".equalsIgnoreCase(u.getRole()))
                .collect(Collectors.toList());

        for (User client : allClients) {
            boolean changed = false;
            if (client.getAssignedStaffId() != null && client.getAssignedStaffId().contains(id)) {
                List<String> ids = Arrays.stream(client.getAssignedStaffId().split(","))
                        .map(String::trim)
                        .filter(s -> !s.equalsIgnoreCase(id) && !s.isEmpty())
                        .collect(Collectors.toList());
                client.setAssignedStaffId(ids.isEmpty() ? null : String.join(", ", ids));
                changed = true;
            }
            if (client.getAssignedStaffName() != null && !staffName.isEmpty() && client.getAssignedStaffName().toLowerCase().contains(staffName.toLowerCase())) {
                List<String> names = Arrays.stream(client.getAssignedStaffName().split(","))
                        .map(String::trim)
                        .filter(s -> !s.equalsIgnoreCase(staffName) && !s.isEmpty() && !s.equalsIgnoreCase("Unassigned"))
                        .collect(Collectors.toList());
                client.setAssignedStaffName(names.isEmpty() ? null : String.join(", ", names));
                changed = true;
            }
            if (changed) {
                userRepository.save(client);
            }
        }

        return ResponseEntity.ok().build();
    }



    @GetMapping("/clients/me")
    public ResponseEntity<?> getMyClientProfile() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserDetailsImpl userDetails)) {
            return ResponseEntity.status(401).body(Map.of("success", false, "error", "Unauthorized"));
        }
        User u = userRepository.findById(userDetails.getId()).orElse(null);
        if (u == null && userDetails.getEmail() != null && encryptionUtils != null) {
            try {
                String encEmail = encryptionUtils.encryptQueryable(userDetails.getEmail());
                if (encEmail != null) {
                    u = userRepository.findByEmail(encEmail).orElse(null);
                }
            } catch (Exception ignored) {}
        }
        if (u == null && userDetails.getEmail() != null) {
            u = userRepository.findByEmailIgnoreCase(userDetails.getEmail())
                    .orElseGet(() -> userRepository.findByEmail(userDetails.getEmail()).orElse(null));
        }
        if (u == null) {
            return ResponseEntity.status(404).body(Map.of("success", false, "error", "User not found"));
        }
        String fn = u.getFirstName() != null ? u.getFirstName() : "";
        String ln = u.getLastName() != null ? u.getLastName() : "";
        String fullName = (fn + " " + ln).trim();
        Map<String, Object> profile = new HashMap<>();
        profile.put("id", u.getId());
        profile.put("firstName", fn);
        profile.put("lastName", ln);
        profile.put("name", fullName);
        profile.put("email", u.getEmail());
        profile.put("companyName", u.getCompanyName() != null ? u.getCompanyName() : "");
        profile.put("status", u.getStatus() != null ? u.getStatus() : "");
        profile.put("phone", u.getPhone() != null ? u.getPhone() : "");
        profile.put("role", u.getRole() != null ? u.getRole() : "CLIENT");
        profile.put("tenantId", TenantContext.normalizeTenantId(u.getTenantId()));
        return ResponseEntity.ok(profile);
    }

    @GetMapping("/admin/clients")
    public ResponseEntity<?> getClientList(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "10") int size,
            @RequestParam(value = "search", required = false) String search) {

        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<User> users = userRepository.findAll();

        List<User> clients = users.stream().filter(u -> {
            if (!TenantContext.matchesTenant(u.getTenantId(), activeTenant)) {
                return false;
            }
            String role = u.getRole();
            if (role != null) {
                String trimmedRole = role.trim();
                if (trimmedRole.equalsIgnoreCase("ADMIN") || trimmedRole.equalsIgnoreCase("STAFF")) {
                    return false;
                }
            }
            if ("PENDING_APPROVAL".equalsIgnoreCase(u.getStatus())) {
                return false;
            }
            return true;
        }).collect(Collectors.toList());

        if (search != null && !search.trim().isEmpty()) {
            String q = search.trim().toLowerCase();
            clients = clients.stream().filter(u -> {
                String name = ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).toLowerCase();
                String email = (u.getEmail() != null ? u.getEmail() : "").toLowerCase();
                String comp = (u.getCompanyName() != null ? u.getCompanyName() : "").toLowerCase();
                String id = (u.getId() != null ? u.getId() : "").toLowerCase();
                return name.contains(q) || email.contains(q) || comp.contains(q) || id.contains(q);
            }).collect(Collectors.toList());
        }

        int totalElements = clients.size();
        int pageSize = size > 0 ? size : 10;
        int totalPages = (int) Math.ceil((double) totalElements / pageSize);
        if (totalPages == 0) totalPages = 1;

        int currentPage = page > 0 ? page : 1;
        if (currentPage > totalPages) currentPage = totalPages;

        int fromIndex = (currentPage - 1) * pageSize;
        int toIndex = Math.min(fromIndex + pageSize, totalElements);

        List<User> pageUsers = (fromIndex >= 0 && fromIndex < totalElements)
                ? clients.subList(fromIndex, toIndex)
                : Collections.emptyList();

        List<Map<String, Object>> clientList = new ArrayList<>();
        for (User u : pageUsers) {
            Map<String, Object> client = new HashMap<>();
            String userId = u.getId();

            client.put("id", userId);
            client.put("firstName", u.getFirstName() != null ? u.getFirstName() : "");
            client.put("lastName", u.getLastName() != null ? u.getLastName() : "");
            client.put("name", ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim());
            client.put("email", u.getEmail() != null ? u.getEmail() : "");
            client.put("password", u.getPlainPassword() != null ? u.getPlainPassword() : "");
            client.put("hasPassword", u.getPlainPassword() != null && !u.getPlainPassword().isEmpty());
            client.put("phone", u.getPhone() != null ? u.getPhone() : "");
            client.put("role", u.getRole() != null ? u.getRole() : "USER");
            client.put("loginUrl", "/login.html");

            String companyName = u.getCompanyName();
            if (companyName == null || companyName.isEmpty() || "null".equalsIgnoreCase(companyName)) {
                companyName = "Globalisor Entity (" + userId + ")";
            }
            client.put("companyName", companyName);
            client.put("status", "Active");
            client.put("docsCount", 8L);
            client.put("portalActivated", true);

            // Assigned Staff
            client.put("assignedStaffId", u.getAssignedStaffId() != null ? u.getAssignedStaffId() : "");
            client.put("assignedStaffName", u.getAssignedStaffName() != null ? u.getAssignedStaffName() : "Unassigned");
            client.put("assignedStaffEmail", u.getAssignedStaffEmail() != null ? u.getAssignedStaffEmail() : "");
            client.put("assignedAt", u.getAssignedAt());
            client.put("assignedBy", u.getAssignedBy());

            clientList.add(client);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("content", clientList);
        response.put("clients", clientList);
        response.put("totalElements", totalElements);
        response.put("totalClients", totalElements);
        response.put("totalPages", totalPages);
        response.put("currentPage", currentPage);
        response.put("page", currentPage);
        response.put("pageSize", pageSize);

        return ResponseEntity.ok(response);
    }

    @PostMapping("/admin/clients/batch-generate")
    public ResponseEntity<?> batchGenerateClientCredentials(@RequestBody(required = false) Map<String, Object> body) {
        boolean forceAll = body != null && Boolean.TRUE.equals(body.get("forceRegenerate"));
        List<User> allUsers = userRepository.findAll();
        List<Requirement> allRequirements = requirementRepository.findAll();

        int generatedCount = 0;
        List<Map<String, Object>> resultList = new ArrayList<>();

        for (User u : allUsers) {
            String role = u.getRole();
            boolean isClient = true;
            if (role != null) {
                String trimmedRole = role.trim();
                if (trimmedRole.equalsIgnoreCase("ADMIN") || trimmedRole.equalsIgnoreCase("STAFF")) {
                    isClient = false;
                }
            }
            if (!isClient) continue;

            boolean needsPassword = forceAll || u.getPlainPassword() == null || u.getPlainPassword().isEmpty() || "password123".equals(u.getPlainPassword());
            String rawPassword = u.getPlainPassword();
            if (needsPassword) {
                int randomNum = (int) (Math.random() * 9000) + 1000;
                rawPassword = "Glob-" + randomNum;
                u.setPlainPassword(rawPassword);
                u.setPassword(encoder.encode(rawPassword));
                generatedCount++;
            }

            // Ensure valid email
            String email = u.getEmail();
            if (email == null || !email.contains("@") || email.endsWith("@example.com") || email.startsWith("client_sync_")) {
                String fName = u.getFirstName() != null ? u.getFirstName() : "client";
                String lName = u.getLastName() != null ? u.getLastName() : "";
                String base = (fName + (lName.isEmpty() ? "" : "." + lName)).toLowerCase().replaceAll("[^a-z0-9]", "");
                if (base.isEmpty()) base = "client." + (u.getId() != null ? u.getId().toLowerCase().replaceAll("[^a-z0-9]", "") : "user");
                email = base + "@client.globalisor.com";
                u.setEmail(email);
            }

            // Company Name
            String companyName = u.getCompanyName();
            if (companyName == null || companyName.isEmpty()) {
                for (Requirement r : allRequirements) {
                    if (r.getUserId() != null && r.getUserId().equalsIgnoreCase(u.getId())) {
                        Map<String, Object> data = r.getData();
                        if (data != null && data.containsKey("names")) {
                            Object namesObj = data.get("names");
                            if (namesObj instanceof List && !((List<?>) namesObj).isEmpty()) {
                                companyName = String.valueOf(((List<?>) namesObj).get(0));
                            }
                        }
                    }
                }
            }
            if (companyName != null && !companyName.isEmpty()) {
                u.setCompanyName(companyName);
            }

            u.setRole("USER");
            userRepository.save(u);

            // Ensure Onboarding Record is activated
            Optional<Onboarding> obOpt = onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(u.getId());
            if (obOpt.isEmpty()) {
                Onboarding ob = new Onboarding();
                ob.setClientId(u.getId());
                ob.setClientName(u.getFirstName() + " " + u.getLastName());
                ob.setClientEmail(u.getEmail());
                ob.setStatus("in_progress");
                ob.setPortalActivated(true);
                ob.setProgressPercent(10);
                ob.setUpdatedAt(System.currentTimeMillis());
                ob.getAuditLogs().add("Migrated client credentials initialized by administrator.");
                onboardingRepository.save(ob);
            } else {
                Onboarding ob = obOpt.get();
                ob.setPortalActivated(true);
                ob.setClientEmail(u.getEmail());
                ob.setClientName(u.getFirstName() + " " + u.getLastName());
                onboardingRepository.save(ob);
            }

            // Ensure KYC profile exists
            if (kycRepository.findFirstByClientIdOrderByLastUpdatedDesc(u.getId()).isEmpty()) {
                Kyc kyc = new Kyc();
                kyc.setId("KYC-" + System.currentTimeMillis() + "-" + u.getId());
                kyc.setClientId(u.getId());
                kyc.setName(u.getFirstName() + " " + u.getLastName());
                kyc.setIdType("Passport / NRIC");
                kyc.setIdNum("Verified on Migration");
                kyc.setNation("Singapore");
                kyc.setStatus("approved");
                kyc.setRisk("Low");
                kyc.setLastUpdated(System.currentTimeMillis());
                kyc.getAuditLogs().add("Migrated KYC record active.");
                kycRepository.save(kyc);
            }

            // Ensure Compliance record exists
            if (complianceRepository.findFirstByClientIdOrderByLastUpdatedDesc(u.getId()).isEmpty()) {
                Compliance comp = new Compliance();
                comp.setId("COMP-" + System.currentTimeMillis() + "-" + u.getId());
                comp.setClientId(u.getId());
                comp.setName(u.getFirstName() + " " + u.getLastName());
                comp.setType("AML Screening & Annual Filing");
                comp.setStatus("approved");
                comp.setRisk("Low");
                comp.setLastUpdated(System.currentTimeMillis());
                comp.getAuditLogs().add("Migrated compliance monitoring active.");
                complianceRepository.save(comp);
            }

            // Ensure Documents Suite exists
            long docsCount = ensureClientDocumentSuite(u.getId(), u.getFirstName() + " " + u.getLastName(), companyName);

            Map<String, Object> cMap = new HashMap<>();
            cMap.put("id", u.getId());
            cMap.put("firstName", u.getFirstName());
            cMap.put("lastName", u.getLastName());
            cMap.put("name", u.getFirstName() + " " + u.getLastName());
            cMap.put("email", u.getEmail());
            cMap.put("password", rawPassword);
            cMap.put("companyName", companyName != null ? companyName : "Globalisor Entity");
            cMap.put("docsCount", docsCount);
            cMap.put("loginUrl", "/login.html");
            cMap.put("status", "Active");
            resultList.add(cMap);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("totalClients", resultList.size());
        response.put("updatedCount", generatedCount);
        response.put("message", "Generated credentials for " + resultList.size() + " migrated clients.");
        response.put("clients", resultList);

        return ResponseEntity.ok(response);
    }

    @PostMapping("/admin/clients")
    public ResponseEntity<?> createClient(@RequestBody Map<String, Object> body) {
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Request body is required."));
        }
        String firstName = body.get("firstName") != null ? String.valueOf(body.get("firstName")).trim() : "";
        String lastName = body.get("lastName") != null ? String.valueOf(body.get("lastName")).trim() : "";
        String email = body.get("email") != null ? String.valueOf(body.get("email")).trim().toLowerCase() : "";
        String companyName = body.get("companyName") != null ? String.valueOf(body.get("companyName")).trim() : "";
        String customPassword = body.get("password") != null ? String.valueOf(body.get("password")).trim() : "";
        String phone = body.get("phone") != null ? String.valueOf(body.get("phone")).trim() : "";
        String entityType = body.get("entityType") != null && !String.valueOf(body.get("entityType")).isBlank()
                ? String.valueOf(body.get("entityType")).trim() : "private_limited";
        String jurisdiction = body.get("jurisdiction") != null && !String.valueOf(body.get("jurisdiction")).isBlank()
                ? String.valueOf(body.get("jurisdiction")).trim() : "Singapore";
        String uen = body.get("uen") != null ? String.valueOf(body.get("uen")).trim() : "";
        String fye = body.get("fye") != null && !String.valueOf(body.get("fye")).isBlank()
                ? String.valueOf(body.get("fye")).trim() : "31 December";
        String serviceType = body.get("serviceType") != null && !String.valueOf(body.get("serviceType")).isBlank()
                ? String.valueOf(body.get("serviceType")).trim() : "Company Incorporation";
        String notes = body.get("notes") != null ? String.valueOf(body.get("notes")).trim() : "";
        String reqStaffId = body.get("assignedStaffId") != null ? String.valueOf(body.get("assignedStaffId")).trim() : "";
        String reqStaffName = body.get("assignedStaffName") != null ? String.valueOf(body.get("assignedStaffName")).trim() : "";
        String reqStaffEmail = strVal(body.get("assignedStaffEmail"));

        // Extended corporate profile fields
        String incorporationDate = strVal(body.get("incorporationDate"));
        String companyStatus = strValOrDefault(body.get("companyStatus"), "Active");
        String primaryActivityCode = strVal(body.get("primaryActivityCode"));
        String primaryActivity = strVal(body.get("primaryActivity"));
        String secondaryActivityCode = strVal(body.get("secondaryActivityCode"));
        String secondaryActivity = strVal(body.get("secondaryActivity"));
        String addressStreet = strVal(body.get("addressStreet"));
        String addressUnit = strVal(body.get("addressUnit"));
        String addressPostalCode = strVal(body.get("addressPostalCode"));
        String addressCountry = strValOrDefault(body.get("addressCountry"), jurisdiction);
        String registeredAddress = strVal(body.get("registeredAddress"));
        if (registeredAddress.isEmpty()) {
            List<String> addrParts = new ArrayList<>();
            if (!addressStreet.isEmpty()) addrParts.add(addressStreet);
            if (!addressUnit.isEmpty()) addrParts.add(addressUnit);
            String tail = (addressPostalCode + " " + addressCountry).trim();
            if (!tail.isEmpty()) addrParts.add(tail);
            registeredAddress = String.join(", ", addrParts);
        }
        String paidUpCapital = strVal(body.get("paidUpCapital"));
        String shareCurrency = strValOrDefault(body.get("shareCurrency"), "SGD");
        String totalShares = strVal(body.get("totalShares"));
        String shareClass = strValOrDefault(body.get("shareClass"), "Ordinary");

        List<Map<String, Object>> directorsInput = extractMapList(body.get("directors"));
        List<Map<String, Object>> shareholdersInput = extractMapList(body.get("shareholders"));
        List<Map<String, Object>> secretariesInput = extractMapList(body.get("secretaries"));
        List<Map<String, Object>> auditorsInput = extractMapList(body.get("auditors"));
        List<Map<String, Object>> controllersInput = extractMapList(body.get("controllers"));
        List<Map<String, Object>> documentsInput = extractMapList(body.get("documents"));

        int localDirectors = parseNonNegativeInt(body.get("localDirectors"), 1);
        int foreignDirectors = parseNonNegativeInt(body.get("foreignDirectors"), 0);
        int individualShareholders = parseNonNegativeInt(body.get("individualShareholders"), 1);
        int corporateShareholders = parseNonNegativeInt(body.get("corporateShareholders"), 0);
        if (!directorsInput.isEmpty()) {
            int ld = 0, fd = 0;
            for (Map<String, Object> d : directorsInput) {
                String dt = strVal(d.get("directorType")).toLowerCase();
                String slot = strVal(d.get("slotType")).toLowerCase();
                if (dt.contains("foreign") || slot.contains("foreign")) fd++;
                else ld++;
            }
            localDirectors = ld;
            foreignDirectors = fd;
        }
        if (!shareholdersInput.isEmpty()) {
            int ish = 0, csh = 0;
            for (Map<String, Object> s : shareholdersInput) {
                String st = strVal(s.get("type")).toLowerCase();
                if (st.contains("corp")) csh++;
                else ish++;
            }
            individualShareholders = ish;
            corporateShareholders = csh;
        }
        boolean sendInviteEmail = body.get("sendInviteEmail") == null
                || Boolean.parseBoolean(String.valueOf(body.get("sendInviteEmail")));

        if (firstName.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "First name is required."));
        }
        if (companyName.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Company name is required."));
        }
        if (email.isEmpty() || !email.contains("@") || !email.contains(".")) {
            return ResponseEntity.badRequest().body(Map.of("error", "A valid client email address is required."));
        }

        String encryptedEmail = encryptionUtils.encryptQueryable(email);
        boolean duplicate = userRepository.existsByEmail(encryptedEmail)
                || userRepository.findByEmailIgnoreCase(email).isPresent();
        if (duplicate) {
            return ResponseEntity.status(409).body(Map.of("error", "A client account with this email already exists."));
        }

        String rawPassword = !customPassword.isEmpty()
                ? customPassword
                : ("Glob-" + ((int) (Math.random() * 9000) + 1000));

        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);

        // Resolve assigned staff specialist (or auto-assign calling STAFF user)
        String resolvedStaffId = "";
        String resolvedStaffName = reqStaffName;
        String resolvedStaffEmail = reqStaffEmail;
        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
        UserDetailsImpl callerDetails = (callerAuth != null && callerAuth.getPrincipal() instanceof UserDetailsImpl ud) ? ud : null;
        boolean callerIsStaff = callerDetails != null && callerDetails.getAuthorities().stream()
                .anyMatch(a -> "ROLE_STAFF".equalsIgnoreCase(a.getAuthority()));

        if (!reqStaffId.isEmpty()) {
            Optional<User> sOpt = userRepository.findById(reqStaffId);
            if (sOpt.isPresent() && TenantContext.matchesTenant(sOpt.get().getTenantId(), activeTenant)) {
                User s = sOpt.get();
                resolvedStaffId = s.getId();
                resolvedStaffName = ((s.getFirstName() != null ? s.getFirstName() : "") + " " + (s.getLastName() != null ? s.getLastName() : "")).trim();
                if (resolvedStaffName.isEmpty()) resolvedStaffName = reqStaffName.isEmpty() ? s.getEmail() : reqStaffName;
                resolvedStaffEmail = s.getEmail() != null ? s.getEmail() : "";
            }
        }
        if (resolvedStaffId.isEmpty() && !reqStaffEmail.isEmpty()) {
            String encStaffEmail = encryptionUtils.encryptQueryable(reqStaffEmail.toLowerCase());
            Optional<User> sByEmail = userRepository.findByEmail(encStaffEmail);
            if (sByEmail.isEmpty()) {
                sByEmail = userRepository.findByEmailIgnoreCase(reqStaffEmail);
            }
            if (sByEmail.isPresent() && TenantContext.matchesTenant(sByEmail.get().getTenantId(), activeTenant)) {
                User s = sByEmail.get();
                resolvedStaffId = s.getId();
                resolvedStaffName = ((s.getFirstName() != null ? s.getFirstName() : "") + " " + (s.getLastName() != null ? s.getLastName() : "")).trim();
                if (resolvedStaffName.isEmpty()) resolvedStaffName = reqStaffName.isEmpty() ? s.getEmail() : reqStaffName;
                resolvedStaffEmail = s.getEmail() != null ? s.getEmail() : "";
            }
        }
        if (resolvedStaffId.isEmpty() && callerIsStaff && callerDetails != null) {
            resolvedStaffId = callerDetails.getId();
            resolvedStaffName = ((callerDetails.getFirstName() != null ? callerDetails.getFirstName() : "") + " " + (callerDetails.getLastName() != null ? callerDetails.getLastName() : "")).trim();
            if (resolvedStaffName.isEmpty()) resolvedStaffName = callerDetails.getEmail();
            resolvedStaffEmail = callerDetails.getEmail() != null ? callerDetails.getEmail() : "";
        }

        String fullName = (firstName + " " + lastName).trim();
        String encodedPassword = encoder.encode(rawPassword);
        User client = new User(firstName, lastName, email, encodedPassword);
        client.setId("C-" + System.currentTimeMillis());
        client.setRole("CLIENT");
        client.setStatus("ACTIVE");
        client.setTenantId(activeTenant);
        client.setPlainPassword(rawPassword);
        client.setCompanyName(companyName);
        client.setPhone(phone);
        if (!resolvedStaffId.isEmpty()) {
            client.setAssignedStaffId(resolvedStaffId);
            client.setAssignedAt(System.currentTimeMillis());
        }
        if (!resolvedStaffName.isEmpty()) client.setAssignedStaffName(resolvedStaffName);
        if (!resolvedStaffEmail.isEmpty()) client.setAssignedStaffEmail(resolvedStaffEmail);
        userRepository.save(client);

        // Auto-initialize Requirement (Company entity + onboarding KYC slot counts)
        String appRef = "APP-" + (1000 + requirementRepository.count());
        Requirement req = new Requirement();
        req.setId("SRV-" + System.currentTimeMillis());
        req.setApplicationReferenceNo(appRef);
        req.setUserId(client.getId());
        req.setTenantId(activeTenant);
        req.setStatus("approved");
        req.setStaff(!resolvedStaffName.isEmpty() ? resolvedStaffName : "Unassigned");
        if (!resolvedStaffId.isEmpty()) req.setAssignedStaffId(resolvedStaffId);
        if (!resolvedStaffName.isEmpty()) req.setAssignedStaffName(resolvedStaffName);

        Map<String, Object> contactMap = new HashMap<>();
        contactMap.put("firstName", firstName);
        contactMap.put("lastName", lastName);
        contactMap.put("email", email);
        contactMap.put("phone", phone);

        Map<String, Object> data = new HashMap<>();
        // Persist uploaded documents and inline director/shareholder KYC files
        String clientId = client.getId();
        String reqId = req.getId();
        int documentsSaved = 0;
        List<Map<String, Object>> cleanedDirectors = new ArrayList<>();
        for (int i = 0; i < directorsInput.size(); i++) {
            Map<String, Object> dCopy = new HashMap<>(directorsInput.get(i));
            String dName = strValOrDefault(dCopy.get("fullName"), strVal(dCopy.get("name")));
            String dIdNum = strVal(dCopy.get("idNumber"));
            String dEmail = strVal(dCopy.get("email"));
            boolean hasFiles = dCopy.get("idDocDataUrl") != null || dCopy.get("addressDocDataUrl") != null;
            if (dName.isEmpty() && dIdNum.isEmpty() && dEmail.isEmpty() && !hasFiles) {
                continue;
            }
            String personName = !dName.isEmpty() ? dName : ("Director " + (cleanedDirectors.size() + 1));
            String idDocUrl = persistInlineClientDoc(dCopy.remove("idDocDataUrl"), dCopy.get("idDocFileName"), dCopy.get("idDocMimeType"),
                    "ID / Passport - " + personName, "Passport / NRIC", "Passport / NRIC", clientId, fullName, companyName, reqId, activeTenant);
            if (idDocUrl != null) {
                dCopy.put("idDocumentUrl", idDocUrl);
                dCopy.put("idDocPreviewUrl", idDocUrl);
                documentsSaved++;
            }
            String addrDocUrl = persistInlineClientDoc(dCopy.remove("addressDocDataUrl"), dCopy.get("addressDocFileName"), dCopy.get("addressDocMimeType"),
                    "Proof of Address - " + personName, "Proof of Address", "Proof of Address", clientId, fullName, companyName, reqId, activeTenant);
            if (addrDocUrl != null) {
                dCopy.put("addressProofUrl", addrDocUrl);
                dCopy.put("addressDocPreviewUrl", addrDocUrl);
                documentsSaved++;
            }
            dCopy.remove("fileData");
            // Normalize dual keys so both onboarding views and company-detail excelData views hydrate properly
            String dirType = strValOrDefault(dCopy.get("directorType"), strValOrDefault(dCopy.get("type"), "Local Resident Director"));
            boolean isNominee = dirType.toLowerCase().contains("nominee") || Boolean.TRUE.equals(dCopy.get("isNominee"));
            String dDob = strValOrDefault(dCopy.get("dateOfBirth"), strVal(dCopy.get("dob")));
            String dExp = strValOrDefault(dCopy.get("expiryDate"), strVal(dCopy.get("passportExpiry")));
            String dAddr = strValOrDefault(dCopy.get("addr"), strVal(dCopy.get("address")));
            String dPhone = strValOrDefault(dCopy.get("phone"), strVal(dCopy.get("mobile")));
            dCopy.put("fullName", personName);
            dCopy.put("name", personName);
            dCopy.put("directorType", dirType);
            dCopy.put("type", dirType);
            dCopy.put("isNominee", isNominee);
            dCopy.put("dateOfBirth", dDob);
            dCopy.put("dob", dDob);
            dCopy.put("expiryDate", dExp);
            dCopy.put("passportExpiry", dExp);
            dCopy.put("addr", dAddr);
            dCopy.put("address", dAddr);
            dCopy.put("phone", dPhone);
            dCopy.put("mobile", dPhone);
            cleanedDirectors.add(dCopy);
        }

        List<Map<String, Object>> cleanedShareholders = new ArrayList<>();
        for (int i = 0; i < shareholdersInput.size(); i++) {
            Map<String, Object> sCopy = new HashMap<>(shareholdersInput.get(i));
            String sName = strValOrDefault(sCopy.get("fullName"), strVal(sCopy.get("name")));
            String sIdNum = strVal(sCopy.get("idNumber"));
            String sEmail = strVal(sCopy.get("email"));
            boolean hasFiles = sCopy.get("idDocDataUrl") != null || sCopy.get("addressDocDataUrl") != null;
            if (sName.isEmpty() && sIdNum.isEmpty() && sEmail.isEmpty() && !hasFiles) {
                continue;
            }
            String shName = !sName.isEmpty() ? sName : ("Shareholder " + (cleanedShareholders.size() + 1));
            String idDocUrl = persistInlineClientDoc(sCopy.remove("idDocDataUrl"), sCopy.get("idDocFileName"), sCopy.get("idDocMimeType"),
                    "ID / BizFile - " + shName, "Passport / NRIC", "Passport / NRIC", clientId, fullName, companyName, reqId, activeTenant);
            if (idDocUrl != null) {
                sCopy.put("idDocumentUrl", idDocUrl);
                sCopy.put("idDocPreviewUrl", idDocUrl);
                documentsSaved++;
            }
            String addrDocUrl = persistInlineClientDoc(sCopy.remove("addressDocDataUrl"), sCopy.get("addressDocFileName"), sCopy.get("addressDocMimeType"),
                    "Proof of Address - " + shName, "Proof of Address", "Proof of Address", clientId, fullName, companyName, reqId, activeTenant);
            if (addrDocUrl != null) {
                sCopy.put("addressProofUrl", addrDocUrl);
                sCopy.put("addressDocPreviewUrl", addrDocUrl);
                documentsSaved++;
            }
            sCopy.remove("fileData");
            String rawShType = strValOrDefault(sCopy.get("type"), "individual").toLowerCase();
            String normShType = rawShType.contains("corp") ? "Corporate" : "Individual";
            String sAddr = strValOrDefault(sCopy.get("addr"), strVal(sCopy.get("address")));
            String sPhone = strValOrDefault(sCopy.get("phone"), strVal(sCopy.get("mobile")));
            String sShares = strValOrDefault(sCopy.get("shares"), strVal(sCopy.get("numberOfShares")));
            String sPct = strValOrDefault(sCopy.get("sharePercentage"), strVal(sCopy.get("percentage")));
            String sClass = strValOrDefault(sCopy.get("shareClass"), shareClass);
            double sharesNum = parseDoubleSafe(sShares);
            boolean isPref = sClass.toLowerCase().contains("pref") && !sClass.toLowerCase().contains("ord");
            sCopy.put("fullName", shName);
            sCopy.put("name", shName);
            sCopy.put("type", normShType);
            sCopy.put("addr", sAddr);
            sCopy.put("address", sAddr);
            sCopy.put("phone", sPhone);
            sCopy.put("mobile", sPhone);
            sCopy.put("shares", sShares);
            sCopy.put("numberOfShares", sShares);
            sCopy.put("ordinaryShares", isPref ? 0 : sharesNum);
            sCopy.put("preferenceShares", isPref ? sharesNum : 0);
            sCopy.put("shareClass", sClass);
            sCopy.put("sharePercentage", sPct);
            sCopy.put("percentage", sPct);
            sCopy.put("currency", strValOrDefault(sCopy.get("currency"), shareCurrency));
            if (sCopy.get("consideration") == null && sharesNum > 0) {
                sCopy.put("consideration", sharesNum);
            }
            if (!incorporationDate.isEmpty() && strVal(sCopy.get("dateEntered")).isEmpty()) {
                sCopy.put("dateEntered", incorporationDate);
            }
            sCopy.put("status", "Active");
            cleanedShareholders.add(sCopy);
        }

        List<Map<String, Object>> excelSecretaries = new ArrayList<>();
        for (Map<String, Object> sec : secretariesInput) {
            String secName = strValOrDefault(sec.get("name"), strVal(sec.get("fullName")));
            if (secName.isEmpty()) continue;
            Map<String, Object> sCopy = new HashMap<>(sec);
            String sPhone = strValOrDefault(sec.get("phone"), strVal(sec.get("mobile")));
            String sQual = strValOrDefault(sec.get("qualification"), strVal(sec.get("acraNo")));
            String sAddr = strValOrDefault(sec.get("address"), strVal(sec.get("addr")));
            sCopy.put("name", secName);
            sCopy.put("mobile", sPhone);
            sCopy.put("phone", sPhone);
            sCopy.put("qualification", sQual);
            sCopy.put("acraNo", sQual);
            sCopy.put("address", sAddr);
            sCopy.put("status", "Active");
            excelSecretaries.add(sCopy);
        }

        boolean auditExempt = false;
        List<Map<String, Object>> excelAuditors = new ArrayList<>();
        for (Map<String, Object> aud : auditorsInput) {
            boolean isEx = Boolean.TRUE.equals(aud.get("exempt")) || "true".equalsIgnoreCase(strVal(aud.get("exempt")));
            String firmName = strVal(aud.get("firmName"));
            if (isEx && firmName.isEmpty()) {
                auditExempt = true;
                continue;
            }
            if (firmName.isEmpty()) continue;
            Map<String, Object> aCopy = new HashMap<>(aud);
            aCopy.put("firmName", firmName);
            aCopy.put("uen", strValOrDefault(aud.get("regNo"), strVal(aud.get("uen"))));
            aCopy.put("appointmentDate", strVal(aud.get("appointmentDate")));
            aCopy.put("notes", strVal(aud.get("notes")));
            excelAuditors.add(aCopy);
        }

        // Build shareholding percentage lookup by lowercase name
        Map<String, String> shPctByName = new HashMap<>();
        for (Map<String, Object> s : cleanedShareholders) {
            String key = strVal(s.get("name")).toLowerCase();
            String pct = strVal(s.get("percentage"));
            if (!key.isEmpty() && !pct.isEmpty()) shPctByName.put(key, pct);
        }

        List<Map<String, Object>> excelControllers = new ArrayList<>();
        Set<String> seenControllers = new LinkedHashSet<>();
        for (Map<String, Object> c : controllersInput) {
            String cName = strValOrDefault(c.get("fullName"), strVal(c.get("name")));
            if (cName.isEmpty()) continue;
            String key = cName.toLowerCase();
            seenControllers.add(key);
            Map<String, Object> cCopy = new HashMap<>(c);
            String cAddr = strValOrDefault(c.get("addr"), strVal(c.get("address")));
            String cBasis = strValOrDefault(c.get("controlBasis"), strValOrDefault(c.get("remarks"), ">25% Shareholding"));
            String cPhone = strValOrDefault(c.get("mobile"), strVal(c.get("phone")));
            cCopy.put("name", cName);
            cCopy.put("fullName", cName);
            cCopy.put("address", cAddr);
            cCopy.put("addr", cAddr);
            cCopy.put("mobile", cPhone);
            cCopy.put("controlBasis", cBasis);
            cCopy.put("remarks", cBasis);
            if (!incorporationDate.isEmpty() && strVal(cCopy.get("dateOfEntry")).isEmpty()) {
                cCopy.put("dateOfEntry", incorporationDate);
            }
            if (strVal(cCopy.get("ownershipPercentage")).isEmpty() && shPctByName.containsKey(key)) {
                cCopy.put("ownershipPercentage", shPctByName.get(key));
            }
            excelControllers.add(cCopy);
        }
        for (Map<String, Object> d : cleanedDirectors) {
            boolean isCtrl = Boolean.TRUE.equals(d.get("isController")) || "true".equalsIgnoreCase(strVal(d.get("isController")));
            if (!isCtrl) continue;
            String dName = strVal(d.get("name"));
            String key = dName.toLowerCase();
            if (dName.isEmpty() || seenControllers.contains(key)) continue;
            seenControllers.add(key);
            Map<String, Object> cCopy = new HashMap<>();
            cCopy.put("name", dName);
            cCopy.put("fullName", dName);
            cCopy.put("idNumber", strVal(d.get("idNumber")));
            cCopy.put("nationality", strVal(d.get("nationality")));
            cCopy.put("dob", strVal(d.get("dob")));
            cCopy.put("email", strVal(d.get("email")));
            cCopy.put("mobile", strVal(d.get("mobile")));
            cCopy.put("address", strVal(d.get("address")));
            cCopy.put("addr", strVal(d.get("address")));
            cCopy.put("controlBasis", "Significant Influence / Control");
            cCopy.put("remarks", "Director marked as Registrable Controller");
            cCopy.put("dateOfEntry", strValOrDefault(d.get("appointmentDate"), incorporationDate));
            if (shPctByName.containsKey(key)) {
                cCopy.put("ownershipPercentage", shPctByName.get(key));
            }
            excelControllers.add(cCopy);
        }

        List<Map<String, Object>> excelAllotments = new ArrayList<>();
        for (int i = 0; i < cleanedShareholders.size(); i++) {
            Map<String, Object> s = cleanedShareholders.get(i);
            double sharesNum = parseDoubleSafe(s.get("shares"));
            if (sharesNum <= 0) continue;
            Map<String, Object> allot = new HashMap<>();
            allot.put("applicationDate", incorporationDate);
            allot.put("allotmentDate", incorporationDate);
            allot.put("applicantName", strVal(s.get("name")));
            allot.put("shareClass", strValOrDefault(s.get("shareClass"), shareClass));
            allot.put("sharesApplied", sharesNum);
            allot.put("currency", strValOrDefault(s.get("currency"), shareCurrency));
            allot.put("depositAmount", sharesNum);
            allot.put("allottedAmount", sharesNum);
            allot.put("certNumber", String.valueOf(i + 1));
            allot.put("status", "Active");
            allot.put("isStrikeout", false);
            excelAllotments.add(allot);
        }

        List<Map<String, Object>> excelAmlData = new ArrayList<>();
        Set<String> seenAmlNames = new LinkedHashSet<>();
        for (Map<String, Object> d : cleanedDirectors) {
            String n = strVal(d.get("name"));
            if (!n.isEmpty() && seenAmlNames.add(n.toLowerCase())) {
                excelAmlData.add(blankAmlRow(n));
            }
        }
        for (Map<String, Object> s : cleanedShareholders) {
            if ("Corporate".equalsIgnoreCase(strVal(s.get("type")))) continue;
            String n = strVal(s.get("name"));
            if (!n.isEmpty() && seenAmlNames.add(n.toLowerCase())) {
                excelAmlData.add(blankAmlRow(n));
            }
        }
        for (Map<String, Object> c : excelControllers) {
            String n = strVal(c.get("name"));
            if (!n.isEmpty() && seenAmlNames.add(n.toLowerCase())) {
                excelAmlData.add(blankAmlRow(n));
            }
        }

        List<Map<String, Object>> savedDocRefs = new ArrayList<>();
        for (int i = 0; i < documentsInput.size(); i++) {
            Map<String, Object> docItem = documentsInput.get(i);
            String docTitle = strValOrDefault(docItem.get("title"), strValOrDefault(docItem.get("fileName"), "Document " + (i + 1)));
            String docCat = strValOrDefault(docItem.get("category"), "Other");
            String docType = strValOrDefault(docItem.get("documentType"), docCat);
            String docUrl = persistInlineClientDoc(docItem.get("fileData"), docItem.get("fileName"), docItem.get("mimeType"),
                    docTitle, docType, docCat, clientId, fullName, companyName, reqId, activeTenant);
            if (docUrl != null) {
                Map<String, Object> ref = new HashMap<>();
                ref.put("title", docTitle);
                ref.put("category", docCat);
                ref.put("fileName", strVal(docItem.get("fileName")));
                ref.put("url", docUrl);
                savedDocRefs.add(ref);
                documentsSaved++;
            }
        }

        String displayCompanyType = formatCompanyType(entityType);
        String combinedPrimary = combineSsic(primaryActivityCode, primaryActivity);
        String combinedSecondary = combineSsic(secondaryActivityCode, secondaryActivity);

        Map<String, Object> excelData = new HashMap<>();
        excelData.put("companyName", companyName);
        excelData.put("uen", uen);
        excelData.put("companyType", displayCompanyType);
        excelData.put("countryOfIncorporation", jurisdiction);
        excelData.put("incorporationDate", incorporationDate);
        excelData.put("dateOfIncorporation", incorporationDate);
        excelData.put("primaryActivity", combinedPrimary);
        excelData.put("secondaryActivity", combinedSecondary);
        excelData.put("registeredOfficeAddress", registeredAddress);
        excelData.put("fye", fye);
        excelData.put("lastAgmDate", "");
        excelData.put("annualReturnDate", "");
        excelData.put("xbrlPrepared", "NA");
        excelData.put("directors", cleanedDirectors);
        excelData.put("secretaries", excelSecretaries);
        excelData.put("auditors", excelAuditors);
        excelData.put("members", cleanedShareholders);
        excelData.put("shareholders", cleanedShareholders);
        excelData.put("controllers", excelControllers);
        excelData.put("allotments", excelAllotments);
        excelData.put("transfers", Collections.emptyList());
        excelData.put("rons", Collections.emptyList());
        excelData.put("amlData", excelAmlData);
        excelData.put("auditExempt", auditExempt);

        Map<String, Object> officeMap = new HashMap<>();
        officeMap.put("fullAddress", registeredAddress);
        officeMap.put("address", registeredAddress);
        officeMap.put("streetName", addressStreet);
        officeMap.put("unitNo", addressUnit);
        officeMap.put("postalCode", addressPostalCode);

        data.put("companyName", companyName);
        data.put("names", Collections.singletonList(companyName));
        data.put("entityType", entityType);
        data.put("jurisdiction", jurisdiction);
        data.put("countryOfIncorporation", jurisdiction);
        data.put("uen", uen);
        data.put("incorporationDate", incorporationDate);
        data.put("dateOfIncorporation", incorporationDate);
        data.put("companyStatus", companyStatus);
        data.put("fye", fye);
        data.put("financialYearEnd", fye);
        data.put("serviceType", serviceType);
        data.put("primaryActivityCode", primaryActivityCode);
        data.put("primaryActivity", primaryActivity);
        data.put("secondaryActivityCode", secondaryActivityCode);
        data.put("secondaryActivity", secondaryActivity);
        data.put("registeredAddress", registeredAddress);
        data.put("office", officeMap);
        data.put("addressStreet", addressStreet);
        data.put("addressUnit", addressUnit);
        data.put("addressPostalCode", addressPostalCode);
        data.put("addressCountry", addressCountry);
        data.put("paidUpCapital", paidUpCapital);
        data.put("shareCurrency", shareCurrency);
        data.put("totalShares", totalShares);
        data.put("shareClass", shareClass);
        data.put("localDirectors", localDirectors);
        data.put("foreignDirectors", foreignDirectors);
        data.put("individualShareholders", individualShareholders);
        data.put("corporateShareholders", corporateShareholders);
        if (!cleanedDirectors.isEmpty()) {
            data.put("directors", cleanedDirectors);
            data.put("directorKycRecords", cleanedDirectors);
        }
        if (!cleanedShareholders.isEmpty()) {
            data.put("shareholders", cleanedShareholders);
            data.put("shareholderKycRecords", cleanedShareholders);
        }
        if (!excelSecretaries.isEmpty()) data.put("secretaries", excelSecretaries);
        if (!auditorsInput.isEmpty()) data.put("auditors", auditorsInput);
        if (!excelControllers.isEmpty()) {
            data.put("controllers", excelControllers);
            data.put("additionalControllers", excelControllers);
        }
        if (!savedDocRefs.isEmpty()) data.put("uploadedDocuments", savedDocRefs);
        data.put("excelData", excelData);
        data.put("notes", notes);
        data.put("contact", contactMap);
        data.put("applicationReferenceNo", appRef);
        req.setData(data);
        req.setUpdatedAt(new Date());
        requirementRepository.save(req);

        // Auto-initialize KYC (populate from uploaded director/shareholder KYC if available)
        Kyc kyc = new Kyc();
        kyc.setId("KYC-" + System.currentTimeMillis());
        kyc.setClientId(client.getId());
        kyc.setTenantId(activeTenant);
        kyc.setName(fullName);
        kyc.setIdType("Passport / NRIC");
        kyc.setIdNum("Pending Submission");
        kyc.setNation(jurisdiction);
        kyc.setStatus(documentsSaved > 0 ? "submitted" : "pending");
        Map<String, Object> primaryKycPerson = null;
        for (Map<String, Object> d : cleanedDirectors) {
            if (!strVal(d.get("idNumber")).isEmpty()) { primaryKycPerson = d; break; }
        }
        if (primaryKycPerson == null) {
            for (Map<String, Object> s : cleanedShareholders) {
                if (!strVal(s.get("idNumber")).isEmpty()) { primaryKycPerson = s; break; }
            }
        }
        if (primaryKycPerson != null) {
            kyc.setName(strValOrDefault(primaryKycPerson.get("name"), fullName));
            kyc.setIdType(strValOrDefault(primaryKycPerson.get("idType"), "Passport / NRIC"));
            kyc.setIdNum(strVal(primaryKycPerson.get("idNumber")));
            kyc.setNation(strValOrDefault(primaryKycPerson.get("nationality"), jurisdiction));
        }
        kyc.setRisk("Low");
        kyc.setLastUpdated(System.currentTimeMillis());
        kyc.getAuditLogs().add(documentsSaved > 0
                ? ("KYC profile initialized with " + documentsSaved + " uploaded document(s).")
                : "KYC profile initialized on client creation.");
        kycRepository.save(kyc);

        // Auto-initialize Compliance
        Compliance comp = new Compliance();
        comp.setId("COMP-" + System.currentTimeMillis());
        comp.setClientId(client.getId());
        comp.setName(fullName);
        comp.setType("AML Screening & Corporate Secretarial");
        comp.setStatus("pending");
        comp.setRisk("Low");
        comp.setLastUpdated(System.currentTimeMillis());
        comp.getAuditLogs().add("Compliance initialized.");
        complianceRepository.save(comp);

        // Auto-initialize Onboarding (activated so client can immediately complete KYC & upload docs)
        Onboarding ob = new Onboarding();
        ob.setClientId(client.getId());
        ob.setTenantId(activeTenant);
        ob.setClientName(fullName);
        ob.setClientEmail(client.getEmail());
        ob.setJourneyType((foreignDirectors > 0 && localDirectors == 0) ? "FOREIGN" : "LOCAL");
        ob.setStatus("in_progress");
        ob.setPortalActivated(true);
        ob.setProgressPercent(10);
        if (ob.getStep7FinalDeclaration() != null) {
            Map<String, Object> declData = ob.getStep7FinalDeclaration().getData() != null
                    ? ob.getStep7FinalDeclaration().getData()
                    : new HashMap<>();
            declData.put("contact", contactMap);
            ob.getStep7FinalDeclaration().setData(declData);
        }
        if (!cleanedDirectors.isEmpty() && ob.getStep2DirectorDetails() != null) {
            Map<String, Object> dData = new HashMap<>();
            dData.put("list", cleanedDirectors);
            ob.getStep2DirectorDetails().setData(dData);
        }
        if (!cleanedShareholders.isEmpty() && ob.getStep3IndividualShareholder() != null) {
            Map<String, Object> sData = new HashMap<>();
            sData.put("list", cleanedShareholders);
            ob.getStep3IndividualShareholder().setData(sData);
        }
        if (!paidUpCapital.isEmpty() || !totalShares.isEmpty()) {
            Onboarding.OnboardingStep capStep = ob.getStepShareCapital();
            if (capStep != null) {
                Map<String, Object> capData = capStep.getData() != null ? capStep.getData() : new HashMap<>();
                capData.put("paidUpCapital", paidUpCapital);
                capData.put("currency", shareCurrency);
                capData.put("totalShares", totalShares);
                capData.put("shareClass", shareClass);
                capStep.setData(capData);
            }
        }
        if (!cleanedDirectors.isEmpty() || !cleanedShareholders.isEmpty()) {
            if (ob.getDynamicSteps() == null) ob.setDynamicSteps(new HashMap<>());
            Onboarding.OnboardingStep kycV2 = ob.getDynamicSteps().getOrDefault("kyc_v2", new Onboarding.OnboardingStep("kyc_v2", "KYC v2"));
            Map<String, Object> kycData = kycV2.getData() != null ? kycV2.getData() : new HashMap<>();
            if (!cleanedDirectors.isEmpty()) kycData.put("directorKycRecords", cleanedDirectors);
            if (!cleanedShareholders.isEmpty()) kycData.put("shareholderKycRecords", cleanedShareholders);
            if (!controllersInput.isEmpty()) kycData.put("additionalControllers", controllersInput);
            kycV2.setData(kycData);
            ob.getDynamicSteps().put("kyc_v2", kycV2);
        }
        ob.setUpdatedAt(System.currentTimeMillis());
        onboardingRepository.save(ob);

        // Generate 7-day magic login link to the onboarding & document upload tab
        String magicToken = "";
        if (jwtUtils != null) {
            try {
                magicToken = jwtUtils.generateTokenFromEmail(client.getId());
            } catch (Exception ignored) {}
        }
        String onboardingUrl = "/client/portal.html?tab=onboarding"
                + (!magicToken.isEmpty() ? ("&token=" + java.net.URLEncoder.encode(magicToken, java.nio.charset.StandardCharsets.UTF_8)) : "");

        boolean emailSent = false;
        if (sendInviteEmail && emailService != null) {
            try {
                emailSent = emailService.sendApplicationApprovedDocumentRequestEmail(
                        client.getEmail(),
                        fullName,
                        client.getCompanyName(),
                        appRef,
                        rawPassword,
                        magicToken,
                        data
                );
            } catch (Exception mailEx) {
                System.err.println("Could not dispatch onboarding invite email: " + mailEx.getMessage());
            }
        }

        try {
            Map<String, Object> event = new HashMap<>();
            event.put("type", "new_user");
            Map<String, Object> uMap = new HashMap<>();
            uMap.put("id", client.getId());
            uMap.put("name", fullName);
            uMap.put("role", client.getRole());
            uMap.put("email", client.getEmail());
            event.put("user", uMap);
            chatWebSocketHandler.broadcastEvent(event);
        } catch (Exception e) {}

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("id", client.getId());
        response.put("firstName", client.getFirstName());
        response.put("lastName", client.getLastName());
        response.put("name", fullName);
        response.put("email", client.getEmail());
        response.put("password", rawPassword);
        response.put("companyName", client.getCompanyName());
        response.put("phone", client.getPhone());
        response.put("applicationReferenceNo", appRef);
        response.put("assignedStaffName", !resolvedStaffName.isEmpty() ? resolvedStaffName : "Unassigned");
        response.put("loginUrl", "/login.html");
        response.put("onboardingUrl", onboardingUrl);
        response.put("companyDetailUrl", "/admin/company-detail.html?clientId=" + client.getId());
        response.put("documentsSaved", documentsSaved);
        response.put("emailSent", emailSent);

        return ResponseEntity.ok(response);
    }

    private String strVal(Object v) {
        return v != null ? String.valueOf(v).trim() : "";
    }

    private String strValOrDefault(Object v, String def) {
        String s = strVal(v);
        return s.isEmpty() ? def : s;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractMapList(Object v) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (v instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    Map<String, Object> copy = new HashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (e.getKey() != null) copy.put(String.valueOf(e.getKey()), e.getValue());
                    }
                    out.add(copy);
                }
            }
        }
        return out;
    }

    private String persistInlineClientDoc(Object fileDataObj, Object fileNameObj, Object mimeTypeObj,
                                          String title, String docType, String category,
                                          String clientId, String clientName, String companyName,
                                          String reqId, String activeTenant) {
        if (clientDocumentRepository == null || fileDataObj == null) return null;
        String raw = String.valueOf(fileDataObj).trim();
        if (raw.isEmpty()) return null;
        try {
            String mimeType = strValOrDefault(mimeTypeObj, "application/pdf");
            String fileName = strValOrDefault(fileNameObj, title.replaceAll("[^a-zA-Z0-9._-]", "_") + ".pdf");
            String b64 = raw;
            if (raw.startsWith("data:") && raw.contains(",")) {
                String header = raw.substring(5, raw.indexOf(','));
                if (header.contains(";")) mimeType = header.substring(0, header.indexOf(';'));
                b64 = raw.substring(raw.indexOf(',') + 1);
            }
            byte[] bytes = java.util.Base64.getDecoder().decode(b64);
            if (bytes.length == 0) return null;

            String docId = "DOC-" + System.currentTimeMillis() + "-" + ((int) (Math.random() * 9000) + 1000);
            ClientDocument doc = new ClientDocument();
            doc.setId(docId);
            doc.setTenantId(activeTenant);
            doc.setClientId(clientId);
            doc.setClientName(clientName);
            doc.setCompanyName(companyName);
            doc.setApplicationId(reqId);
            doc.setTitle(title);
            doc.setOriginalPath(fileName);
            doc.setCategory(category);
            doc.setDocumentType(docType);
            String catLower = category != null ? category.toLowerCase() : "";
            doc.setSuggestedModule((catLower.contains("passport") || catLower.contains("nric") || catLower.contains("address")) ? "KYC" : "Company");
            doc.setStatus("Verified");
            doc.setUploadSource("Admin/Staff Add Client");
            doc.setDate(java.time.LocalDate.now().toString());
            doc.setUploadDate(java.time.LocalDate.now().toString());
            doc.setFileSize((long) bytes.length);
            int dot = fileName.lastIndexOf('.');
            doc.setFileExtension(dot >= 0 ? fileName.substring(dot + 1).toLowerCase() : "pdf");

            if (gcpStorageService != null && gcpStorageService.isInitialized()) {
                String safeName = fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
                String blobName = "clients/" + clientId + "/onboarding/" + docId + "_" + safeName;
                gcpStorageService.uploadFile(blobName, bytes, mimeType);
                doc.setGcsBucket(gcpStorageService.getBucketName());
                doc.setGcsBlobName(blobName);
            }
            clientDocumentRepository.save(doc);
            return "/api/documents/" + docId + "/download";
        } catch (Exception e) {
            System.err.println("Failed to persist uploaded document '" + title + "': " + e.getMessage());
            return null;
        }
    }

    private int parseNonNegativeInt(Object val, int defaultVal) {
        if (val == null) return defaultVal;
        try {
            int parsed = val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val).trim());
            return Math.max(0, parsed);
        } catch (Exception e) {
            return defaultVal;
        }
    }

    private double parseDoubleSafe(Object val) {
        if (val == null) return 0.0;
        if (val instanceof Number n) return n.doubleValue();
        try {
            String cleaned = String.valueOf(val).replaceAll("[^0-9.-]", "").trim();
            return cleaned.isEmpty() ? 0.0 : Double.parseDouble(cleaned);
        } catch (Exception e) {
            return 0.0;
        }
    }

    private String combineSsic(String code, String desc) {
        String c = code != null ? code.trim() : "";
        String d = desc != null ? desc.trim() : "";
        if (!c.isEmpty() && !d.isEmpty()) return c + " - " + d;
        return !c.isEmpty() ? c : d;
    }

    private String formatCompanyType(String entityType) {
        if (entityType == null || entityType.isBlank()) return "Private Company Limited by Shares";
        return switch (entityType.trim().toLowerCase()) {
            case "private_limited" -> "Private Company Limited by Shares";
            case "exempt_private_company" -> "Exempt Private Company";
            case "sole_proprietorship" -> "Sole Proprietorship";
            case "llp" -> "Limited Liability Partnership";
            case "foreign_branch" -> "Foreign Branch";
            case "public_limited" -> "Public Company Limited by Shares";
            case "vcc" -> "Variable Capital Company";
            default -> entityType.trim();
        };
    }

    private Map<String, Object> blankAmlRow(String name) {
        Map<String, Object> row = new HashMap<>();
        row.put("name", name);
        row.put("aml1", "");
        row.put("aml2", "");
        row.put("aml3", "");
        row.put("cdd1", "");
        row.put("cdd2", "");
        row.put("cdd3", "");
        row.put("googleSearch", "");
        row.put("nextAml", "");
        row.put("nextCdd", "");
        row.put("bankStatement", "");
        return row;
    }

    @PostMapping("/admin/clients/bulk-import")
    public ResponseEntity<?> bulkImportClients(@RequestBody Map<String, Object> payload) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        Object rawClients = payload != null ? payload.get("clients") : null;
        if (!(rawClients instanceof List<?> clientRows) || clientRows.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No client rows provided."));
        }

        int imported = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();

        for (int idx = 0; idx < clientRows.size(); idx++) {
            Object rowObj = clientRows.get(idx);
            if (!(rowObj instanceof Map<?, ?> row)) {
                skipped++;
                continue;
            }
            String email = row.get("email") != null ? row.get("email").toString().trim().toLowerCase() : "";
            String firstName = row.get("firstName") != null ? row.get("firstName").toString().trim() : "";
            String lastName = row.get("lastName") != null ? row.get("lastName").toString().trim() : "";
            String companyName = row.get("companyName") != null ? row.get("companyName").toString().trim() : "";
            String phone = row.get("phone") != null ? row.get("phone").toString().trim() : "";
            String uen = row.get("uen") != null ? row.get("uen").toString().trim() : "";
            String rawPassword = row.get("password") != null ? row.get("password").toString().trim() : "";

            if (email.isEmpty()) {
                skipped++;
                errors.add("Row " + (idx + 1) + ": missing email");
                continue;
            }
            if (firstName.isEmpty()) {
                firstName = !companyName.isEmpty() ? companyName : email.split("@")[0];
            }

            try {
                String encEmail = encryptionUtils != null ? encryptionUtils.encryptQueryable(email) : email;
                if (userRepository.findByEmail(encEmail).isPresent() || userRepository.findByEmailIgnoreCase(email).isPresent()) {
                    skipped++;
                    errors.add("Row " + (idx + 1) + " (" + email + "): already exists");
                    continue;
                }

                if (rawPassword.isEmpty()) {
                    int randomNum = (int) (Math.random() * 9000) + 1000;
                    rawPassword = "Glob-" + randomNum;
                }

                long ts = System.currentTimeMillis() + idx;
                User client = new User(firstName, lastName, email, encoder.encode(rawPassword));
                client.setId("C-" + ts);
                client.setRole("USER");
                client.setStatus("ACTIVE");
                client.setTenantId(activeTenant);
                client.setPlainPassword(rawPassword);
                client.setCompanyName(!companyName.isEmpty() ? companyName : firstName + " Pte. Ltd.");
                client.setPhone(phone);
                userRepository.save(client);

                Requirement req = new Requirement();
                req.setId("SRV-" + ts);
                req.setUserId(client.getId());
                req.setTenantId(activeTenant);
                req.setStatus("approved");
                req.setStaff("Unassigned");
                Map<String, Object> data = new HashMap<>();
                data.put("names", Arrays.asList(client.getCompanyName()));
                data.put("serviceType", "Company Incorporation");
                if (!uen.isEmpty()) data.put("uen", uen);
                req.setData(data);
                req.setUpdatedAt(new Date());
                requirementRepository.save(req);

                Kyc kyc = new Kyc();
                kyc.setId("KYC-" + ts);
                kyc.setClientId(client.getId());
                kyc.setTenantId(activeTenant);
                kyc.setName((firstName + " " + lastName).trim());
                kyc.setIdType("Passport / NRIC");
                kyc.setIdNum("Pending Submission");
                kyc.setNation("Singapore");
                kyc.setStatus("pending");
                kyc.setRisk("Low");
                kyc.setLastUpdated(System.currentTimeMillis());
                kycRepository.save(kyc);

                Onboarding ob = new Onboarding();
                ob.setClientId(client.getId());
                ob.setTenantId(activeTenant);
                ob.setClientName((firstName + " " + lastName).trim());
                ob.setClientEmail(client.getEmail());
                ob.setStatus("in_progress");
                ob.setPortalActivated(true);
                ob.setProgressPercent(10);
                ob.setUpdatedAt(System.currentTimeMillis());
                onboardingRepository.save(ob);

                imported++;
            } catch (Exception e) {
                skipped++;
                errors.add("Row " + (idx + 1) + " (" + email + "): " + e.getMessage());
            }
        }

        Map<String, Object> res = new HashMap<>();
        res.put("imported", imported);
        res.put("skipped", skipped);
        res.put("total", clientRows.size());
        res.put("errors", errors);
        res.put("tenantId", activeTenant);
        return ResponseEntity.ok(res);
    }

    @PostMapping("/admin/clients/{id}/reset-password")
    public ResponseEntity<?> resetClientPassword(@PathVariable String id, @RequestBody(required = false) Map<String, String> body) {
        try {
            Optional<User> userOpt = userRepository.findById(id);
            if (userOpt.isEmpty()) return ResponseEntity.status(404).body(Map.of("error", "Client user not found: " + id));

            User client = userOpt.get();
            String rawPassword;
            if (body != null && body.containsKey("password") && body.get("password") != null && !body.get("password").trim().isEmpty()) {
                rawPassword = body.get("password").trim();
            } else {
                int randomNum = (int) (Math.random() * 9000) + 1000;
                rawPassword = "Glob-" + randomNum;
            }

            String encodedPassword = encoder.encode(rawPassword);
            String encryptedPlain = encryptionUtils != null ? encryptionUtils.encryptStrong(rawPassword) : rawPassword;

            if (mongoTemplate != null) {
                org.springframework.data.mongodb.core.query.Query q = new org.springframework.data.mongodb.core.query.Query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(id)
                );
                org.springframework.data.mongodb.core.query.Update upd = new org.springframework.data.mongodb.core.query.Update()
                        .set("password", encodedPassword)
                        .set("plainPassword", encryptedPlain);
                mongoTemplate.updateFirst(q, upd, User.class);
            } else {
                client.setPlainPassword(rawPassword);
                client.setPassword(encodedPassword);
                userRepository.save(client);
            }

            Map<String, Object> response = new HashMap<>();
            response.put("id", client.getId());
            response.put("name", ((client.getFirstName() != null ? client.getFirstName() : "") + " " + (client.getLastName() != null ? client.getLastName() : "")).trim());
            response.put("email", client.getEmail());
            response.put("password", rawPassword);
            response.put("companyName", client.getCompanyName());
            response.put("loginUrl", "/login.html");

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(500).body(Map.of("error", e.getClass().getSimpleName() + ": " + (e.getMessage() != null ? e.getMessage() : "Unknown error")));
        }
    }

    @PutMapping("/admin/clients/{id}")
    public ResponseEntity<?> updateClient(@PathVariable String id, @RequestBody Map<String, String> body) {
        Optional<User> userOpt = userRepository.findById(id);
        if (userOpt.isEmpty()) return ResponseEntity.notFound().build();

        User client = userOpt.get();
        if (body.containsKey("firstName")) client.setFirstName(body.get("firstName"));
        if (body.containsKey("lastName")) client.setLastName(body.get("lastName"));
        if (body.containsKey("email")) client.setEmail(body.get("email"));
        if (body.containsKey("phone")) client.setPhone(body.get("phone"));
        if (body.containsKey("companyName")) {
            String cName = body.get("companyName");
            client.setCompanyName(cName);
            // Also update requirement company name if present
            List<Requirement> reqs = requirementRepository.findAll();
            for (Requirement r : reqs) {
                if (r.getUserId() != null && r.getUserId().equalsIgnoreCase(id)) {
                    Map<String, Object> data = r.getData() != null ? r.getData() : new HashMap<>();
                    data.put("names", Arrays.asList(cName));
                    r.setData(data);
                    requirementRepository.save(r);
                }
            }
        }
        if (body.containsKey("password") && body.get("password") != null && !body.get("password").trim().isEmpty()) {
            String rawPassword = body.get("password").trim();
            client.setPlainPassword(rawPassword);
            client.setPassword(encoder.encode(rawPassword));
        }

        userRepository.save(client);

        Map<String, Object> response = new HashMap<>();
        response.put("id", client.getId());
        response.put("firstName", client.getFirstName());
        response.put("lastName", client.getLastName());
        response.put("name", client.getFirstName() + " " + client.getLastName());
        response.put("email", client.getEmail());
        response.put("password", client.getPlainPassword() != null ? client.getPlainPassword() : "");
        response.put("companyName", client.getCompanyName());
        response.put("phone", client.getPhone());
        response.put("loginUrl", "/login.html");

        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/admin/clients/{id}")
    public ResponseEntity<?> deleteClient(@PathVariable String id) {
        Optional<User> userOpt = userRepository.findById(id);
        if (userOpt.isEmpty()) {
            userOpt = userRepository.findAll().stream()
                    .filter(u -> u.getId() != null && u.getId().equalsIgnoreCase(id))
                    .findFirst();
        }
        if (userOpt.isEmpty()) return ResponseEntity.notFound().build();

        String actualId = userOpt.get().getId();
        userRepository.deleteById(actualId);

        // Delete associated records
        List<Requirement> reqs = requirementRepository.findAll();
        for (Requirement r : reqs) {
            if (r.getUserId() != null && (r.getUserId().equalsIgnoreCase(actualId) || r.getUserId().equalsIgnoreCase(id))) {
                requirementRepository.deleteById(r.getId());
            }
        }
        onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(actualId).ifPresent(ob -> onboardingRepository.deleteById(ob.getId()));
        onboardingRepository.findFirstByClientIdOrderByCreatedAtDesc(id).ifPresent(ob -> onboardingRepository.deleteById(ob.getId()));
        kycRepository.findFirstByClientIdOrderByLastUpdatedDesc(actualId).ifPresent(k -> kycRepository.deleteById(k.getId()));
        kycRepository.findFirstByClientIdOrderByLastUpdatedDesc(id).ifPresent(k -> kycRepository.deleteById(k.getId()));
        complianceRepository.findFirstByClientIdOrderByLastUpdatedDesc(actualId).ifPresent(c -> complianceRepository.deleteById(c.getId()));
        complianceRepository.findFirstByClientIdOrderByLastUpdatedDesc(id).ifPresent(c -> complianceRepository.deleteById(c.getId()));
        if (clientDocumentRepository != null) {
            clientDocumentRepository.findByClientId(actualId).forEach(d -> clientDocumentRepository.deleteById(d.getId()));
            if (!actualId.equalsIgnoreCase(id)) {
                clientDocumentRepository.findByClientId(id).forEach(d -> clientDocumentRepository.deleteById(d.getId()));
            }
        }
        if (messageRepository != null) {
            messageRepository.findByClientId(actualId).forEach(m -> messageRepository.deleteById(m.getId()));
            if (!actualId.equalsIgnoreCase(id)) {
                messageRepository.findByClientId(id).forEach(m -> messageRepository.deleteById(m.getId()));
            }
        }

        return ResponseEntity.ok(Map.of("success", true, "message", "Client deleted successfully."));
    }

    @GetMapping("/admin/staff-list")
    public ResponseEntity<?> getStaffList() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<User> users = userRepository.findAll();
        List<Map<String, Object>> staffList = users.stream()
                .filter(u -> "STAFF".equalsIgnoreCase(u.getRole()) && TenantContext.matchesTenant(u.getTenantId(), activeTenant))
                .map(u -> {
                    Map<String, Object> map = new HashMap<>();
                    String name = ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim();
                    if (name.isEmpty()) name = u.getEmail() != null ? u.getEmail() : "Staff Specialist";
                    map.put("id", u.getId());
                    map.put("name", name);
                    map.put("email", u.getEmail() != null ? u.getEmail() : "");
                    map.put("department", u.getDepartment() != null ? u.getDepartment() : "Corporate Services");
                    map.put("designation", u.getDesignation() != null ? u.getDesignation() : "Staff Specialist");
                    map.put("onlineStatus", u.getOnlineStatus() != null ? u.getOnlineStatus() : "OFFLINE");
                    return map;
                })
                .collect(Collectors.toList());

        return ResponseEntity.ok(staffList);
    }

    @PutMapping("/admin/clients/{id}/assign-staff")
    public ResponseEntity<?> assignStaffToClient(@PathVariable String id, @RequestBody Map<String, Object> req) {
        Optional<User> uOpt = userRepository.findById(id);
        if (uOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        User u = uOpt.get();

        Object staffIdsObj = req.get("staffIds");
        Object staffNamesObj = req.get("staffNames");
        Object staffEmailsObj = req.get("staffEmails");

        String staffId = null;
        String staffName = null;
        String staffEmail = null;

        if (staffIdsObj instanceof List) {
            List<?> list = (List<?>) staffIdsObj;
            staffId = list.stream().map(Object::toString).map(String::trim).filter(s -> !s.isEmpty() && !"unassign".equalsIgnoreCase(s)).collect(Collectors.joining(", "));
        } else if (req.get("staffId") != null) {
            staffId = (String) req.get("staffId");
        }

        if (staffNamesObj instanceof List) {
            List<?> list = (List<?>) staffNamesObj;
            staffName = list.stream().map(Object::toString).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.joining(", "));
        } else if (req.get("staffName") != null) {
            staffName = (String) req.get("staffName");
        }

        if (staffEmailsObj instanceof List) {
            List<?> list = (List<?>) staffEmailsObj;
            staffEmail = list.stream().map(Object::toString).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.joining(", "));
        } else if (req.get("staffEmail") != null) {
            staffEmail = (String) req.get("staffEmail");
        }

        String assignedBy = (String) req.getOrDefault("assignedBy", "Admin");

        if (staffId == null || staffId.trim().isEmpty() || "unassign".equalsIgnoreCase(staffId)) {
            u.setAssignedStaffId(null);
            u.setAssignedStaffName(null);
            u.setAssignedStaffEmail(null);
            u.setAssignedAt(null);
            u.setAssignedBy(null);
        } else {
            u.setAssignedStaffId(staffId);
            u.setAssignedStaffName(staffName != null && !staffName.trim().isEmpty() ? staffName : "Staff Specialist");
            u.setAssignedStaffEmail(staffEmail != null ? staffEmail : "");
            u.setAssignedAt(System.currentTimeMillis());
            u.setAssignedBy(assignedBy);
        }
        userRepository.save(u);

        // Also update associated requirements
        List<Requirement> reqs = requirementRepository.findAll();
        for (Requirement r : reqs) {
            if (r.getUserId() != null && r.getUserId().equalsIgnoreCase(id)) {
                r.setStaff(u.getAssignedStaffName() != null ? u.getAssignedStaffName() : "Unassigned");
                requirementRepository.save(r);
            }
        }

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", u.getAssignedStaffId() != null ? ("Client assigned to " + u.getAssignedStaffName()) : "Client unassigned successfully.",
                "client", u
        ));
    }

    @PostMapping("/admin/clients/batch-assign-staff")
    public ResponseEntity<?> batchAssignStaff(@RequestBody Map<String, Object> req) {
        Object clientIdsObj = req.get("clientIds");
        String staffId = (String) req.get("staffId");
        String staffName = (String) req.get("staffName");
        String staffEmail = (String) req.get("staffEmail");
        String assignedBy = (String) req.getOrDefault("assignedBy", "Admin");

        if (!(clientIdsObj instanceof List)) {
            return ResponseEntity.badRequest().body(Map.of("error", "clientIds array is required"));
        }
        List<String> clientIds = (List<String>) clientIdsObj;
        if (clientIds.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "clientIds array cannot be empty"));
        }

        int updatedCount = 0;
        for (String cid : clientIds) {
            Optional<User> uOpt = userRepository.findById(cid);
            if (uOpt.isPresent()) {
                User u = uOpt.get();
                if (staffId == null || staffId.trim().isEmpty() || "unassign".equalsIgnoreCase(staffId)) {
                    u.setAssignedStaffId(null);
                    u.setAssignedStaffName(null);
                    u.setAssignedStaffEmail(null);
                    u.setAssignedAt(null);
                    u.setAssignedBy(null);
                } else {
                    u.setAssignedStaffId(staffId);
                    u.setAssignedStaffName(staffName != null ? staffName : "Staff Specialist");
                    u.setAssignedStaffEmail(staffEmail != null ? staffEmail : "");
                    u.setAssignedAt(System.currentTimeMillis());
                    u.setAssignedBy(assignedBy);
                }
                userRepository.save(u);
                updatedCount++;
            }
        }

        return ResponseEntity.ok(Map.of(
                "success", true,
                "updatedCount", updatedCount,
                "message", "Successfully updated " + updatedCount + " clients"
        ));
    }

    @DeleteMapping("/clients")
    public ResponseEntity<?> clearAllClients() {
        List<User> allUsers = userRepository.findAll();
        for (User u : allUsers) {
            String role = u.getRole();
            boolean isClient = true;
            if (role != null) {
                String trimmedRole = role.trim();
                if (trimmedRole.equalsIgnoreCase("ADMIN") || trimmedRole.equalsIgnoreCase("STAFF")) {
                    isClient = false;
                }
            }
            if (isClient) {
                userRepository.deleteById(u.getId());
            }
        }

        requirementRepository.deleteAll();
        onboardingRepository.deleteAll();
        kycRepository.deleteAll();
        complianceRepository.deleteAll();
        clientDocumentRepository.deleteAll();
        messageRepository.deleteAll();
        starredMessageRepository.deleteAll();
        invoiceRepository.deleteAll();
        callHistoryRepository.deleteAll();
        notificationRepository.deleteAll();

        return ResponseEntity.ok(Map.of("success", true, "message", "Cleared all clients and all associated records."));
    }

    private long ensureClientDocumentSuite(String clientId, String clientName, String companyName) {
        List<ClientDocument> existing = clientDocumentRepository.findByClientId(clientId);
        if (existing != null && !existing.isEmpty()) {
            return existing.size();
        }

        String today = new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date());
        String[][] templates = {
            {"ACRA Certificate of Incorporation", "BizFile / Corporate", "Certificate of Incorporation", "ACRA Registry", "Approved"},
            {"ACRA Business Profile (BizFile)", "BizFile / Corporate", "BizFile Extract", "ACRA Registry", "Approved"},
            {"Company Constitution & Memorandum of Association", "Constitution", "Company Constitution", "Legal Admin", "Approved"},
            {"Director Passport & Identity Verification Document", "Passport / Identity", "Passport", "KYC Portal", "Approved"},
            {"Proof of Residential Address (Bank Statement / Utility)", "Proof of Address", "Proof of Address", "KYC Portal", "Approved"},
            {"AML & KYC Compliance Clearance Certificate", "AML/CDD", "Compliance Certificate", "Compliance Engine", "Approved"},
            {"First Board Resolution & Officer Appointment", "Director/Shareholder", "Board Resolution", "Corporate Secretarial", "Approved"},
            {"Corporate Tax & GST Registration Certificate", "Tax", "Tax Certificate", "IRAS Portal", "Approved"}
        };

        String name = (clientName != null && !clientName.isEmpty()) ? clientName : "Valued Client";
        String comp = (companyName != null && !companyName.isEmpty()) ? companyName : "Globalisor Entity (" + clientId + ")";

        for (int i = 0; i < templates.length; i++) {
            String[] t = templates[i];
            ClientDocument doc = new ClientDocument();
            doc.setId("DOC-" + clientId + "-" + (i + 1));
            doc.setTitle(t[0]);
            doc.setCategory(t[1]);
            doc.setDocumentType(t[2]);
            doc.setUploadSource(t[3]);
            doc.setStatus(t[4]);
            doc.setClientId(clientId);
            doc.setClientName(name);
            doc.setCompanyName(comp);
            doc.setApplicationId(clientId.replace("C-", "APP-"));
            doc.setService("Company Incorporation");
            doc.setDate(today);
            doc.setFile("/api/documents/" + doc.getId() + "/download");
            doc.setSuggestedModule(t[1]);
            doc.getActivityLogs().add("Document verified and initialized for " + name + " on " + today);
            clientDocumentRepository.save(doc);
        }
        return templates.length;
    }
}


