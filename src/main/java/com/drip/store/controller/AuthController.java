package com.drip.store.controller;

import com.drip.store.config.JwtUtil;
import com.drip.store.dto.AuthRequests;
import com.drip.store.model.User;
import com.drip.store.repository.UserRepository;
import com.drip.store.service.EmailService;
import com.drip.store.service.Phones;
import com.drip.store.service.RateLimiter;
import com.drip.store.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** Wrong passwords allowed per account, and sign-in attempts per device, every 15 minutes. */
    static final int MAX_FAILED_LOGINS = 5;
    static final int MAX_LOGINS_PER_IP = 20;
    static final long LOGIN_WINDOW_SECONDS = 15 * 60;
    static final int RESET_MINUTES = 30;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final RateLimiter limiter;
    private final EmailService emails;
    /** Compared against when the email is unknown, so a wrong email takes as long as a wrong password. */
    private final String dummyHash;

    public AuthController(UserRepository users, PasswordEncoder passwordEncoder, JwtUtil jwtUtil,
                          RateLimiter limiter, EmailService emails) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.limiter = limiter;
        this.emails = emails;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@Valid @RequestBody AuthRequests.Register body, HttpServletRequest request) {
        limiter.hit("register:ip:" + request.getRemoteAddr(), 5, 3600,
                "Too many new accounts from this device. Please try again in an hour.");
        String email = body.email().trim().toLowerCase();
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("An account with this email already exists. Please sign in.");
        }
        User user = new User();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(body.password()));
        user.setFirstName(body.firstName().trim());
        user.setLastName(body.lastName() == null ? null : body.lastName().trim());
        if (body.phone() != null && !body.phone().isBlank()) user.setPhone(Phones.normalizeKenyan(body.phone()));
        user.setRole(User.ROLE_USER);
        users.save(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(session(user));
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Valid @RequestBody AuthRequests.Login body, HttpServletRequest request) {
        String email = body.email().trim().toLowerCase();
        String failKey = "login:fail:" + email;
        limiter.hit("login:ip:" + request.getRemoteAddr(), MAX_LOGINS_PER_IP, LOGIN_WINDOW_SECONDS,
                "Too many sign-in attempts. Please wait 15 minutes and try again.");
        limiter.check(failKey, MAX_FAILED_LOGINS, LOGIN_WINDOW_SECONDS,
                "Too many wrong passwords. For your security, sign-in to this account is paused for 15 minutes. "
                        + "You can reset your password instead.");

        User user = users.findByEmail(email).orElse(null);
        boolean ok = passwordEncoder.matches(body.password(), user == null ? dummyHash : user.getPassword());
        if (user == null || !ok) {
            limiter.record(failKey);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Wrong email or password");
        }
        limiter.reset(failKey);
        return session(user);
    }

    /**
     * Emails a one-time reset link. The answer is the same whether or not the email has an account,
     * so the form can't be used to find out who shops here.
     */
    @PostMapping("/forgot")
    @Transactional
    public Map<String, Object> forgot(@Valid @RequestBody AuthRequests.Forgot body, HttpServletRequest request) {
        if (!emails.isEnabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Password reset by email isn't available right now. Please contact us and we'll help you sign in.");
        }
        String email = body.email().trim().toLowerCase();
        String wait = "Too many reset requests. Please check your inbox and spam folder, or try again in an hour.";
        limiter.hit("forgot:ip:" + request.getRemoteAddr(), 5, 3600, wait);
        limiter.hit("forgot:email:" + email, 3, 3600, wait);

        users.findByEmail(email).ifPresent(user -> {
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            user.setResetTokenHash(sha256(code));
            user.setResetTokenExpiresAt(LocalDateTime.now().plusMinutes(RESET_MINUTES));
            users.save(user);
            emails.passwordReset(user, code);
        });
        return Map.of("message", "If an account exists for " + email + ", we've sent a link to reset the password. "
                + "It works for " + RESET_MINUTES + " minutes. Check your spam folder if you don't see it.");
    }

    /** Sets a new password from a reset link, signs out other devices, and signs this one in. */
    @PostMapping("/reset")
    @Transactional
    public Map<String, Object> reset(@Valid @RequestBody AuthRequests.Reset body, HttpServletRequest request) {
        limiter.hit("reset:ip:" + request.getRemoteAddr(), 10, LOGIN_WINDOW_SECONDS,
                "Too many attempts. Please wait 15 minutes and try again.");
        User user = users.findByResetTokenHash(sha256(body.token().trim()))
                .filter(u -> u.getResetTokenExpiresAt() != null && u.getResetTokenExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> ApiException.badRequest("This reset link has expired or was already used. Please request a new one."));
        user.setPassword(passwordEncoder.encode(body.password()));
        // Whole seconds, so the stamp survives databases that drop fractions of a second.
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC).withNano(0);
        if (user.getPasswordChangedAt() != null && !now.isAfter(user.getPasswordChangedAt())) {
            now = user.getPasswordChangedAt().plusSeconds(1);
        }
        user.setPasswordChangedAt(now);
        user.setResetTokenHash(null);
        user.setResetTokenExpiresAt(null);
        users.save(user);
        limiter.reset("login:fail:" + user.getEmail());
        return session(user);
    }

    @GetMapping("/me")
    public Map<String, Object> me(Authentication auth) {
        User user = users.findByEmail(auth.getName()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Please sign in again"));
        return profile(user);
    }

    private Map<String, Object> session(User user) {
        return Map.of("token", jwtUtil.generateToken(user.getEmail(), user.passwordStamp()), "user", profile(user));
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, Object> profile(User user) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("id", user.getId());
        p.put("email", user.getEmail());
        p.put("firstName", user.getFirstName());
        p.put("lastName", user.getLastName());
        p.put("phone", user.getPhone());
        p.put("role", user.getRole());
        p.put("admin", user.isAdmin());
        p.put("createdAt", user.getCreatedAt());
        return p;
    }
}
