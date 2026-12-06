package com.drip.store.config;

import com.drip.store.model.User;
import com.drip.store.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Signs the request in when it carries a valid "Authorization: Bearer <token>" header. Tokens carry
 * the account's password stamp; when the password is reset the stamp changes and older tokens are refused, so resetting a password signs out every device.
 */
@Component
public class JwtFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final UserRepository users;

    public JwtFilter(JwtUtil jwtUtil, UserRepository users) {
        this.jwtUtil = jwtUtil;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            JwtUtil.TokenInfo token = jwtUtil.parse(header.substring(7));
            if (token != null && token.email() != null) {
                // An account deleted after the token was issued is treated as signed out.
                users.findByEmail(token.email().trim().toLowerCase())
                        .filter(user -> user.passwordStamp() == token.passwordStamp())
                        .ifPresent(user -> {
                            var auth = new UsernamePasswordAuthenticationToken(
                                    user.getEmail(), null, List.of(new SimpleGrantedAuthority(user.getRole())));
                            auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                            SecurityContextHolder.getContext().setAuthentication(auth);
                        });
            }
        }
        chain.doFilter(request, response);
    }
}
