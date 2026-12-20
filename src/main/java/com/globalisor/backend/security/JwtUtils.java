package com.globalisor.backend.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.security.Key;
import java.util.Date;

@Component
public class JwtUtils {

    private static final Logger log = LoggerFactory.getLogger(JwtUtils.class);
    private static final String DEFAULT_JWT_SECRET = "globalisorSecretKeyThatIsVeryLongAndSecureEnoughForHS256Algorithm1234567890";
    private static final long DOWNLOAD_TOKEN_TTL_MS = 5L * 60L * 1000L;
    private static final String CLAIM_PURPOSE = "purpose";
    private static final String PURPOSE_DOWNLOAD = "DOWNLOAD";
    private static final String CLAIM_RESOURCE = "resource";

    @Value("${globalisor.app.jwtSecret}")
    private String jwtSecret;

    @Value("${globalisor.app.jwtExpirationMs}")
    private int jwtExpirationMs;

    @PostConstruct
    public void warnIfDefaultSecret() {
        if (jwtSecret == null || jwtSecret.isBlank() || DEFAULT_JWT_SECRET.equals(jwtSecret.trim())) {
            log.warn("[SECURITY-WARN] Using default fallback SMARTCOSEC_JWT_SECRET. Set a strong Base64 secret in production environment variables.");
        }
    }

    public String generateJwtToken(Authentication authentication) {
        UserDetailsImpl userPrincipal = (UserDetailsImpl) authentication.getPrincipal();

        return Jwts.builder()
                .setSubject((userPrincipal.getUsername()))
                .setIssuedAt(new Date())
                .setExpiration(new Date((new Date()).getTime() + jwtExpirationMs))
                .signWith(key(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String generateTokenFromEmail(String email) {
        // Extended 7-day expiration for document submission magic links
        long expirationTime = (new Date()).getTime() + ((long) jwtExpirationMs * 7L);
        return Jwts.builder()
                .setSubject(email)
                .setIssuedAt(new Date())
                .setExpiration(new Date(expirationTime))
                .signWith(key(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String generateDownloadToken(String email, String resourcePath) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject(email)
                .claim(CLAIM_PURPOSE, PURPOSE_DOWNLOAD)
                .claim(CLAIM_RESOURCE, resourcePath)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + DOWNLOAD_TOKEN_TTL_MS))
                .signWith(key(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String validateDownloadToken(String token, String expectedResourcePath) {
        if (token == null || token.trim().isEmpty() || expectedResourcePath == null) {
            return null;
        }
        try {
            Claims claims = Jwts.parserBuilder().setSigningKey(key()).build()
                    .parseClaimsJws(token.trim()).getBody();
            String purpose = claims.get(CLAIM_PURPOSE, String.class);
            String resource = claims.get(CLAIM_RESOURCE, String.class);
            if (!PURPOSE_DOWNLOAD.equals(purpose)) {
                return null;
            }
            if (!expectedResourcePath.equals(resource)) {
                return null;
            }
            return claims.getSubject();
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    public boolean isSessionToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            return false;
        }
        try {
            Claims claims = Jwts.parserBuilder().setSigningKey(key()).build()
                    .parseClaimsJws(token.trim()).getBody();
            String purpose = claims.get(CLAIM_PURPOSE, String.class);
            return !PURPOSE_DOWNLOAD.equals(purpose);
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Key key() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret));
    }

    public String getUserNameFromJwtToken(String token) {
        return Jwts.parserBuilder().setSigningKey(key()).build()
                .parseClaimsJws(token).getBody().getSubject();
    }

    public boolean validateJwtToken(String authToken) {
        try {
            Jwts.parserBuilder().setSigningKey(key()).build().parseClaimsJws(authToken);
            return true;
        } catch (JwtException e) {
            // handle exceptions (e.g., log them)
        }
        return false;
    }
}
