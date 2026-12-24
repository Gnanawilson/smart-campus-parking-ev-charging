package com.campus.smartparking;

import com.campus.smartparking.service.AvailabilityEventService;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Real-time availability stream: windows can subscribe and events fan out safely. */
class AvailabilityEventServiceTests {

    @Test
    void subscribeRegistersWindowAndPublishDoesNotThrow() {
        AvailabilityEventService service = new AvailabilityEventService();

        SseEmitter first = service.subscribe();
        SseEmitter second = service.subscribe();

        assertNotNull(first);
        assertNotNull(second);
        // Publishing with live subscribers (and no transaction) must be safe:
        // a booking in one window pushes the change to every other window.
        service.publishAfterCommit("BOOKING_CREATED");
        service.publishAfterCommit("BOOKING_CANCELLED");
        service.heartbeat();
    }

    @Test
    void publishWithNoWindowsOpenIsHarmless() {
        AvailabilityEventService service = new AvailabilityEventService();
        service.publishAfterCommit("CHECKED_IN");
        service.heartbeat();
        assertEquals(0, service.subscriberCount());
    }
}
