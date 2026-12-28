package com.smartcourse.backend.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/** Server-side login tickets for this single-node application. A restart ends all sessions. */
@Service
public class SessionTokens {
    private static final Duration LIFETIME = Duration.ofDays(7);
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Ticket> sessions = new ConcurrentHashMap<>();

    private record Ticket(Long userId, Instant expiresAt) {}

    public String issue(Long userId) {
        Instant now = Instant.now();
        sessions.values().removeIf(ticket -> !ticket.expiresAt().isAfter(now));
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token, new Ticket(userId, now.plus(LIFETIME)));
        return token;
    }

    public Long resolve(String token) {
        Ticket ticket = token == null ? null : sessions.get(token);
        if (ticket == null) return null;
        if (ticket.expiresAt().isAfter(Instant.now())) return ticket.userId();
        sessions.remove(token, ticket);
        return null;
    }

    public void revoke(String token) {
        if (token != null) sessions.remove(token);
    }

    public void revokeAll(Long userId) {
        sessions.values().removeIf(ticket -> userId.equals(ticket.userId()));
    }
}
