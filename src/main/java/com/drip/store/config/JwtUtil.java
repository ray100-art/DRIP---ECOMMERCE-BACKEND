package com.drip.store.config;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;

@Component
public class JwtUtil {

    private final Key key;
    private final long expiryMillis;

    public JwtUtil(@Value("${jwt.secret}") String secret, @Value("${jwt.expiry-hours:168}") long expiryHours) {
        if (secret == null || secret.length() < 32) {
            throw new IllegalStateException("JWT_SECRET must be set to a random string of at least 32 characters");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expiryMillis = expiryHours * 60 * 60 * 1000;
    }

    /** Claim holding the password stamp, so changing the password cancels every older token. */
    static final String PASSWORD_STAMP = "pw";

    public String generateToken(String email) {
        return generateToken(email, 0);
    }

    public String generateToken(String email, long passwordStamp) {
        return Jwts.builder()
                .setSubject(email)
                .claim(PASSWORD_STAMP, passwordStamp)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + expiryMillis))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /** The signed-in email and when the token was issued. */
    public record TokenInfo(String email, java.time.Instant issuedAt, long passwordStamp) {}

    /** Returns the email in a valid token, or null when the token is invalid or expired. */
    public String validEmail(String token) {
        TokenInfo info = parse(token);
        return info == null ? null : info.email();
    }

    /** Reads a valid token, or returns null when it is invalid or expired. */
    public TokenInfo parse(String token) {
        try {
            var claims = Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token).getBody();
            Number stamp = claims.get(PASSWORD_STAMP, Number.class);
            return new TokenInfo(claims.getSubject(), claims.getIssuedAt() == null ? null : claims.getIssuedAt().toInstant(),
                    stamp == null ? 0 : stamp.longValue());
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
