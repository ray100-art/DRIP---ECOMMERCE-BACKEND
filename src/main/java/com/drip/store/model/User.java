package com.drip.store.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "users")
public class User {

    public static final String ROLE_USER = "ROLE_USER";
    public static final String ROLE_ADMIN = "ROLE_ADMIN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String email;

    /** BCrypt hash. Never sent to clients. */
    @JsonIgnore
    @Column(nullable = false)
    private String password;

    private String firstName;
    private String lastName;
    private String phone;

    @Column(nullable = false)
    private String role = ROLE_USER;

    private LocalDateTime createdAt = LocalDateTime.now();

    /** Sign-in tokens issued before this moment are no longer accepted (set when the password changes). */
    @JsonIgnore
    private LocalDateTime passwordChangedAt;

    /** SHA-256 of the one-time password-reset code; the code itself is only in the email. */
    @JsonIgnore
    private String resetTokenHash;

    @JsonIgnore
    private LocalDateTime resetTokenExpiresAt;

    /** Changes whenever the password is reset; sign-in tokens carry it and stop working when it changes. */
    public long passwordStamp() {
        return passwordChangedAt == null ? 0 : passwordChangedAt.toEpochSecond(java.time.ZoneOffset.UTC);
    }

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }
}
