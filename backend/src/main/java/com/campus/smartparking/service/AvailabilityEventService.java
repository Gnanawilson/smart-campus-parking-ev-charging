package com.campus.smartparking.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Real-time availability push (Server-Sent Events).
 *
 * <p>Every logged-in browser window opens {@code GET /api/parking/availability/stream}
 * and keeps it open. When a booking is created, checked in/out or cancelled,
 * the backend pushes one small {@code availability-changed} event to every
 * window, and each window re-reads the slot grid — so a slot booked in one
 * window turns BOOKED in the other window immediately, without a page reload
 * and without waiting for the next poll.
 *
 * <p>Events are published only after the database transaction commits, so a
 * window that reacts instantly never reads the old slot status back.
 */
@Service
public class AvailabilityEventService {

    /** Long-lived stream; the heartbeat below keeps proxies from closing it. */
    private static final long STREAM_TIMEOUT_MS = 30 * 60 * 1000L;

    private final List<SseEmitter> subscribers = new CopyOnWriteArrayList<>();

    /** Register one browser window and confirm the stream is live. */
    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        subscribers.add(emitter);
        emitter.onCompletion(() -> subscribers.remove(emitter));
        emitter.onTimeout(() -> subscribers.remove(emitter));
        emitter.onError(error -> subscribers.remove(emitter));
        try {
            emitter.send(SseEmitter.event().name("connected")
                    .data(Map.of("type", "connected", "at", Instant.now().toString())));
        } catch (IOException | IllegalStateException e) {
            subscribers.remove(emitter);
        }
        return emitter;
    }

    /**
     * Tell every window that availability changed. If a transaction is active
     * the event waits for its commit; otherwise it is sent immediately.
     */
    public void publishAfterCommit(String change) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish(change);
                }
            });
        } else {
            publish(change);
        }
    }

    void publish(String change) {
        Map<String, String> payload = Map.of(
                "type", "availability-changed",
                "change", change,
                "at", Instant.now().toString());
        for (SseEmitter emitter : subscribers) {
            try {
                emitter.send(SseEmitter.event().name("availability-changed").data(payload));
            } catch (IOException | IllegalStateException e) {
                // Window closed or timed out: drop it, keep serving the rest.
                subscribers.remove(emitter);
            }
        }
    }

    /** Keep idle streams alive and prune windows that disappeared silently. */
    @Scheduled(fixedRate = 25_000)
    public void heartbeat() {
        for (SseEmitter emitter : subscribers) {
            try {
                emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                subscribers.remove(emitter);
            }
        }
    }

    /** Open browser windows right now (also used by tests). */
    public int subscriberCount() {
        return subscribers.size();
    }
}
