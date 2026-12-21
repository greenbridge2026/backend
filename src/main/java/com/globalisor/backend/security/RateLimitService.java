package com.globalisor.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitService {

    public static final long LOGIN_WINDOW_MS = 15L * 60L * 1000L;
    public static final int MAX_LOGIN_FAILURES_PER_ACCOUNT = 5;
    public static final int MAX_LOGIN_FAILURES_PER_IP = 15;
    private static final int MAX_BUCKETS = 20_000;

    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String xForwarded = request.getHeader("X-Forwarded-For");
        if (xForwarded != null && !xForwarded.trim().isEmpty() && !"unknown".equalsIgnoreCase(xForwarded)) {
            return xForwarded.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.trim().isEmpty() && !"unknown".equalsIgnoreCase(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    public boolean isLoginBlocked(String ip, String loginKey) {
        long now = System.currentTimeMillis();
        String acctKey = buildLoginAccountKey(ip, loginKey);
        String ipKey = buildLoginIpKey(ip);
        return countRecent(acctKey, now, LOGIN_WINDOW_MS) >= MAX_LOGIN_FAILURES_PER_ACCOUNT
                || countRecent(ipKey, now, LOGIN_WINDOW_MS) >= MAX_LOGIN_FAILURES_PER_IP;
    }

    public void recordLoginFailure(String ip, String loginKey) {
        long now = System.currentTimeMillis();
        record(buildLoginAccountKey(ip, loginKey), now, LOGIN_WINDOW_MS);
        record(buildLoginIpKey(ip), now, LOGIN_WINDOW_MS);
    }

    public void clearLoginFailures(String ip, String loginKey) {
        buckets.remove(buildLoginAccountKey(ip, loginKey));
    }

    public boolean allowRequest(String bucketKey, int maxRequests, long windowMs) {
        long now = System.currentTimeMillis();
        pruneMapIfNeeded(now, windowMs);
        Deque<Long> deque = buckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (deque) {
            pruneDeque(deque, now, windowMs);
            if (deque.size() >= maxRequests) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }

    private String buildLoginAccountKey(String ip, String loginKey) {
        String normalized = loginKey == null ? "" : loginKey.trim().toLowerCase();
        return "login:acct:" + ip + ":" + normalized;
    }

    private String buildLoginIpKey(String ip) {
        return "login:ip:" + ip;
    }

    private int countRecent(String key, long now, long windowMs) {
        Deque<Long> deque = buckets.get(key);
        if (deque == null) {
            return 0;
        }
        synchronized (deque) {
            pruneDeque(deque, now, windowMs);
            return deque.size();
        }
    }

    private void record(String key, long now, long windowMs) {
        pruneMapIfNeeded(now, windowMs);
        Deque<Long> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            pruneDeque(deque, now, windowMs);
            deque.addLast(now);
        }
    }

    private void pruneDeque(Deque<Long> deque, long now, long windowMs) {
        long cutoff = now - windowMs;
        while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
            deque.pollFirst();
        }
    }

    private void pruneMapIfNeeded(long now, long windowMs) {
        if (buckets.size() <= MAX_BUCKETS) {
            return;
        }
        buckets.entrySet().removeIf(entry -> {
            Deque<Long> d = entry.getValue();
            synchronized (d) {
                pruneDeque(d, now, windowMs);
                return d.isEmpty();
            }
        });
    }
}
