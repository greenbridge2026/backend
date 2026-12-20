package com.globalisor.backend.controller;

import com.globalisor.backend.model.User;
import com.globalisor.backend.payload.request.LoginRequest;
import com.globalisor.backend.payload.request.SignupRequest;
import com.globalisor.backend.payload.response.JwtResponse;
import com.globalisor.backend.payload.response.MessageResponse;
import com.globalisor.backend.repository.UserRepository;
import com.globalisor.backend.security.DocumentAccessGuard;
import com.globalisor.backend.security.EncryptionUtils;
import com.globalisor.backend.security.JwtUtils;
import com.globalisor.backend.security.RateLimitService;
import com.globalisor.backend.security.UserDetailsImpl;
import jakarta.servlet.http.HttpServletRequest;
import com.globalisor.backend.model.Kyc;
import com.globalisor.backend.model.Compliance;
import com.globalisor.backend.repository.KycRepository;
import com.globalisor.backend.repository.ComplianceRepository;
import jakarta.validation.Valid;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @Autowired
    AuthenticationManager authenticationManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    KycRepository kycRepository;

    @Autowired
    ComplianceRepository complianceRepository;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    JwtUtils jwtUtils;

    @Autowired
    EncryptionUtils encryptionUtils;

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private com.globalisor.backend.service.NotificationService notificationService;

    @PostMapping("/signin")
    public ResponseEntity<?> authenticateUser(@Valid @RequestBody LoginRequest loginRequest, HttpServletRequest httpRequest) {
        String inputLogin = loginRequest.getEmail() != null ? loginRequest.getEmail().trim() : "";
        String rawPassword = loginRequest.getPassword() != null ? loginRequest.getPassword().trim() : "";
        String clientIp = rateLimitService.extractClientIp(httpRequest);

        if (rateLimitService.isLoginBlocked(clientIp, inputLogin)) {
            return ResponseEntity.status(429)
                    .header("Retry-After", "900")
                    .body(new MessageResponse("Too many failed login attempts. Please try again in 15 minutes."));
        }

        // Find user by ID, Encrypted Email (queryable), or Plain Email
        User user = null;

        // 1. Try finding by ID directly (e.g. staff-admin, C-1001, etc.)
        Optional<User> byId = userRepository.findById(inputLogin);
        if (byId.isPresent()) {
            user = byId.get();
        }

        // 2. Try finding by encrypted email (queryable AES)
        if (user == null && encryptionUtils != null) {
            try {
                String encEmail = encryptionUtils.encryptQueryable(inputLogin);
                if (encEmail != null) {
                    user = userRepository.findByEmail(encEmail).orElse(null);
                }
                if (user == null) {
                    String encEmailLower = encryptionUtils.encryptQueryable(inputLogin.toLowerCase());
                    if (encEmailLower != null) {
                        user = userRepository.findByEmail(encEmailLower).orElse(null);
                    }
                }
            } catch (Exception ignored) {}
        }

        // 3. Try finding by plain email (case-insensitive or exact)
        if (user == null) {
            user = userRepository.findByEmailIgnoreCase(inputLogin)
                    .orElseGet(() -> userRepository.findByEmail(inputLogin).orElse(null));
        }

        if (user == null) {
            rateLimitService.recordLoginFailure(clientIp, inputLogin);
            return ResponseEntity.status(401).body(new MessageResponse("Error: Invalid email or password."));
        }

        // Validate password (check BCrypt or plainPassword match)
        boolean passwordMatches = false;
        if (user.getPassword() != null && encoder.matches(rawPassword, user.getPassword())) {
            passwordMatches = true;
        } else if (user.getPlainPassword() != null && user.getPlainPassword().equals(rawPassword)) {
            passwordMatches = true;
            user.setPassword(encoder.encode(rawPassword));
            userRepository.save(user);
        } else if (user.getPassword() != null && user.getPassword().equals(rawPassword)) {
            passwordMatches = true;
            user.setPassword(encoder.encode(rawPassword));
            userRepository.save(user);
        }

        if (!passwordMatches) {
            rateLimitService.recordLoginFailure(clientIp, inputLogin);
            return ResponseEntity.status(401).body(new MessageResponse("Error: Invalid email or password."));
        }

        rateLimitService.clearLoginFailures(clientIp, inputLogin);

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(user.getEmail(), rawPassword));
        } catch (Exception e) {
            authentication = new UsernamePasswordAuthenticationToken(
                    UserDetailsImpl.build(user), null, UserDetailsImpl.build(user).getAuthorities());
        }

        SecurityContextHolder.getContext().setAuthentication(authentication);
        String jwt = jwtUtils.generateJwtToken(authentication);

        try {
            user.setLastLoginTime(System.currentTimeMillis());
            user.setLastSeenTime(System.currentTimeMillis());
            user.setOnlineStatus("ONLINE");
            userRepository.save(user);
        } catch (Exception ignored) {}

        String role = user.getRole() != null ? user.getRole().toUpperCase() : "CLIENT";
        if (role.startsWith("ROLE_")) role = role.substring(5);

        String userTenantId = (user.getTenantId() != null && !user.getTenantId().trim().isEmpty())
                ? user.getTenantId().trim().toLowerCase()
                : "globalisor";

        JwtResponse jwtResp = new JwtResponse(jwt,
                user.getId(),
                user.getEmail(),
                user.getFirstName() != null ? user.getFirstName() : "",
                user.getLastName() != null ? user.getLastName() : "",
                role,
                userTenantId);

        return ResponseEntity.ok(jwtResp);
    }

    @PostMapping("/signup")
    public ResponseEntity<?> registerUser(@Valid @RequestBody SignupRequest signUpRequest, HttpServletRequest httpRequest) {
        String clientIp = rateLimitService.extractClientIp(httpRequest);
        if (!rateLimitService.allowRequest("signup:" + clientIp, 5, 15L * 60L * 1000L)) {
            return ResponseEntity.status(429)
                    .header("Retry-After", "900")
                    .body(new MessageResponse("Too many signup attempts. Please try again later."));
        }
        String encryptedEmailForCheck = encryptionUtils.encryptQueryable(signUpRequest.getEmail());
        if (userRepository.existsByEmail(encryptedEmailForCheck)) {
            return ResponseEntity
                    .badRequest()
                    .body(new MessageResponse("Error: Email is already in use!"));
        }

        // Create new user's account
        User user = new User(signUpRequest.getFirstName(),
                signUpRequest.getLastName(),
                signUpRequest.getEmail(),
                encoder.encode(signUpRequest.getPassword()));

        userRepository.save(user);

        // Auto-initialize KYC record for new client
        Kyc kyc = new Kyc();
        kyc.setId("KYC-" + System.currentTimeMillis());
        kyc.setClientId(user.getId());
        kyc.setName(user.getFirstName() + " " + user.getLastName());
        kyc.setIdType("N/A");
        kyc.setIdNum("N/A");
        kyc.setNation("N/A");
        kyc.setStatus("pending");
        kyc.setRisk("Low");
        kyc.setLastUpdated(System.currentTimeMillis());
        kyc.getAuditLogs().add("KYC profile initialized on user registration.");
        kycRepository.save(kyc);

        // Auto-initialize Compliance record for new client
        Compliance compliance = new Compliance();
        compliance.setId("COMP-" + System.currentTimeMillis());
        compliance.setClientId(user.getId());
        compliance.setName(user.getFirstName() + " " + user.getLastName());
        compliance.setType("AML Screening");
        compliance.setStatus("pending");
        compliance.setRisk("Low");
        compliance.setLastUpdated(System.currentTimeMillis());
        compliance.getAuditLogs().add("AML compliance monitoring initialized on registration.");
        complianceRepository.save(compliance);

        try {
            notificationService.sendNotification(
                    "admin",
                    "New Client Registered",
                    user.getFirstName() + " " + user.getLastName() + " (" + signUpRequest.getEmail() + ") registered as a new client.",
                    "registration",
                    user.getId(),
                    "Info"
            );
        } catch (Exception e) {
            // ignore
        }

        return ResponseEntity.ok(new MessageResponse("User registered successfully!"));
    }

    @GetMapping("/magic-login")
    public ResponseEntity<?> magicLogin(@RequestParam("token") String token) {
        if (!jwtUtils.validateJwtToken(token)) {
            return ResponseEntity.status(401).body(new MessageResponse("Error: Invalid or expired magic login link."));
        }
        String subject = jwtUtils.getUserNameFromJwtToken(token);

        User user = userRepository.findById(subject).orElse(null);
        if (user == null && encryptionUtils != null) {
            try {
                String encEmail = encryptionUtils.encryptQueryable(subject);
                if (encEmail != null) user = userRepository.findByEmail(encEmail).orElse(null);
            } catch (Exception ignored) {}
        }
        if (user == null) {
            user = userRepository.findByEmailIgnoreCase(subject).orElseGet(() -> userRepository.findByEmail(subject).orElse(null));
        }
        if (user == null) {
            return ResponseEntity.status(404).body(new MessageResponse("Error: User account not found."));
        }

        try {
            user.setLastLoginTime(System.currentTimeMillis());
            user.setLastSeenTime(System.currentTimeMillis());
            user.setOnlineStatus("ONLINE");
            userRepository.save(user);
        } catch (Exception ignored) {}

        String role = user.getRole() != null ? user.getRole().toUpperCase() : "CLIENT";
        if (role.startsWith("ROLE_")) role = role.substring(5);

        String freshJwt = jwtUtils.generateTokenFromEmail(user.getEmail());

        JwtResponse jwtResp = new JwtResponse(freshJwt,
                user.getId(),
                user.getEmail(),
                user.getFirstName() != null ? user.getFirstName() : "",
                user.getLastName() != null ? user.getLastName() : "",
                role);

        return ResponseEntity.ok(jwtResp);
    }

    @PostMapping("/download-token")
    public ResponseEntity<?> issueDownloadToken(@RequestBody Map<String, Object> body) {
        UserDetailsImpl user = DocumentAccessGuard.getCurrentUser();
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("success", false, "error", "Unauthorized: Authentication required"));
        }
        String rawPath = body != null && body.get("path") != null ? String.valueOf(body.get("path")).trim() : "";
        if (rawPath.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Missing document path"));
        }
        String pathOnly;
        String cleanQuery = "";
        try {
            URI uri = URI.create(rawPath);
            pathOnly = uri.getRawPath();
            String rawQuery = uri.getRawQuery();
            if (rawQuery != null && !rawQuery.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (String pair : rawQuery.split("&")) {
                    if (pair.isEmpty()) continue;
                    String key = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
                    if ("dl_token".equals(key)) continue;
                    if (!sb.isEmpty()) sb.append('&');
                    sb.append(pair);
                }
                cleanQuery = sb.toString();
            }
        } catch (Exception e) {
            int qIdx = rawPath.indexOf('?');
            pathOnly = qIdx >= 0 ? rawPath.substring(0, qIdx) : rawPath;
        }
        if (pathOnly == null || !DocumentAccessGuard.isProtectedDownloadPath(pathOnly)) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Invalid document path"));
        }
        String token = jwtUtils.generateDownloadToken(user.getEmail(), pathOnly);
        String encodedToken = URLEncoder.encode(token, StandardCharsets.UTF_8);
        String signedUrl = pathOnly
                + (cleanQuery.isEmpty() ? "?dl_token=" : "?" + cleanQuery + "&dl_token=")
                + encodedToken;
        return ResponseEntity.ok(Map.of(
                "token", token,
                "url", signedUrl,
                "expiresInSeconds", 300
        ));
    }
}
