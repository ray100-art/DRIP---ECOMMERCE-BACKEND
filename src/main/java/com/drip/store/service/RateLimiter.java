package com.drip.store.service;

import com.drip.store.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts attempts per key (for example "login:ip:1.2.3.4") in a sliding time window and refuses
 * more than the allowed number. Kept in memory: enough for a single API instance.
 */
@Component
public class RateLimiter {

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter() {
        this(Clock.systemUTC());
    }

    RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Records an attempt and throws 429 Too Many Requests if the key is over its limit. */
    public void hit(String key, int max, long windowSeconds, String message) {
        if (!tryHit(key, max, windowSeconds)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
        }
    }

    /** Throws 429 if the key is already at its limit, without recording an attempt. */
    public void check(String key, int max, long windowSeconds, String message) {
        if (count(key, windowSeconds) >= max) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
        }
    }

    /** Records an attempt (for example a failed password) without checking the limit. */
    public void record(String key) {
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            q.addLast(clock.millis());
        }
    }

    public void reset(String key) {
        hits.remove(key);
    }

    /** Forgets every attempt. Used by tests. */
    public void clearAll() {
        hits.clear();
    }

    boolean tryHit(String key, int max, long windowSeconds) {
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q, windowSeconds);
            if (q.size() >= max) return false;
            q.addLast(clock.millis());
            return true;
        }
    }

    int count(String key, long windowSeconds) {
        Deque<Long> q = hits.get(key);
        if (q == null) return 0;
        synchronized (q) {
            prune(q, windowSeconds);
            return q.size();
        }
    }

    private void prune(Deque<Long> q, long windowSeconds) {
        long cutoff = clock.millis() - windowSeconds * 1000;
        while (!q.isEmpty() && q.peekFirst() < cutoff) q.pollFirst();
    }

    /** Drops keys with no attempts in the last day so memory stays small. */
    @Scheduled(fixedDelay = 60 * 60 * 1000)
    public void cleanUp() {
        long cutoff = clock.millis() - 24L * 60 * 60 * 1000;
        hits.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                return e.getValue().isEmpty() || e.getValue().peekLast() < cutoff;
            }
        });
    }
}
