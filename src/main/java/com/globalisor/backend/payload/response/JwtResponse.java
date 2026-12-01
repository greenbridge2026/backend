package com.globalisor.backend.payload.response;

import lombok.Data;

@Data
public class JwtResponse {
    private String token;
    private String type = "Bearer";
    private String id;
    private String email;
    private String firstName;
    private String lastName;
    private String role;
    private String tenantId = "globalisor";

    public JwtResponse(String accessToken, String id, String email, String firstName, String lastName, String role) {
        this(accessToken, id, email, firstName, lastName, role, "globalisor");
    }

    public JwtResponse(String accessToken, String id, String email, String firstName, String lastName, String role, String tenantId) {
        this.token = accessToken;
        this.id = id;
        this.email = email;
        this.firstName = firstName;
        this.lastName = lastName;
        this.role = role;
        this.tenantId = (tenantId == null || tenantId.trim().isEmpty()) ? "globalisor" : tenantId.trim().toLowerCase();
    }
}
