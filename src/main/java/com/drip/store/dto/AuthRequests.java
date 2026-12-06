package com.drip.store.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthRequests {

    private AuthRequests() {}

    public record Register(
            @NotBlank(message = "Please enter your first name") @Size(max = 60) String firstName,
            @Size(max = 60) String lastName,
            @NotBlank(message = "Please enter your email") @Email(message = "Please enter a valid email address") String email,
            String phone,
            @NotBlank(message = "Please choose a password")
            @Size(min = 8, max = 100, message = "Your password needs at least 8 characters") String password
    ) {}

    public record Forgot(
            @NotBlank(message = "Please enter your email") @Email(message = "Please enter a valid email address") String email
    ) {}

    public record Reset(
            @NotBlank(message = "This reset link is incomplete. Please request a new one.") @Size(max = 100) String token,
            @NotBlank(message = "Please choose a password")
            @Size(min = 8, max = 100, message = "Your password needs at least 8 characters") String password
    ) {}

    public record Login(
            @NotBlank(message = "Please enter your email") String email,
            @NotBlank(message = "Please enter your password") String password
    ) {}
}
