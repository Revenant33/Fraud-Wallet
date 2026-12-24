package com.fraudwallet.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.Pageable;

import com.fraudwallet.transaction.client.EventDeliveryException;
import com.fraudwallet.transaction.client.FraudEventsClient;
import com.fraudwallet.transaction.domain.OutboxEvent;
import com.fraudwallet.transaction.domain.OutboxEventRepository;

/** The poller's rules: deliver in order, stop when fraud-service is down, skip an event it refuses. */
class OutboxPollerTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");

    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final FraudEventsClient events = mock(FraudEventsClient.class);
    private OutboxPoller poller;

    private final OutboxEvent first = OutboxEvent.transferCompleted(UUID.randomUUID(), "{\"n\":1}", NOW);
    private final OutboxEvent second = OutboxEvent.transferCompleted(UUID.randomUUID(), "{\"n\":2}", NOW);
    private final OutboxEvent third = OutboxEvent.transferCompleted(UUID.randomUUID(), "{\"n\":3}", NOW);

    @BeforeEach
    void setUp() {
        poller = new OutboxPoller(outbox, events, Clock.fixed(NOW, ZoneOffset.UTC), 50, true);
        lenient().when(outbox.save(any(OutboxEvent.class))).thenAnswer(call -> call.getArgument(0));
        when(outbox.findByDeliveredAtIsNullOrderByCreatedAtAscIdAsc(any(Pageable.class)))
                .thenReturn(List.of(first, second, third));
    }

    @Test
    void everyPendingEventIsDelivered_inOrder_andMarkedDelivered() {
        int delivered = poller.deliverPending();

        assertThat(delivered).isEqualTo(3);
        InOrder order = inOrder(events);
        order.verify(events).sendTransferCompleted("{\"n\":1}");
        order.verify(events).sendTransferCompleted("{\"n\":2}");
        order.verify(events).sendTransferCompleted("{\"n\":3}");
        assertThat(first.getDeliveredAt()).isEqualTo(NOW);
        assertThat(third.getDeliveredAt()).isEqualTo(NOW);
    }

    @Test
    void whenFraudServiceIsUnreachable_theRoundStops_andTheFailureIsNoted() {
        doNothing().when(events).sendTransferCompleted("{\"n\":1}");
        doThrow(new EventDeliveryException("down", false, null)).when(events).sendTransferCompleted("{\"n\":2}");

        int delivered = poller.deliverPending();

        assertThat(delivered).isEqualTo(1);
        assertThat(first.getDeliveredAt()).isNotNull();
        assertThat(second.getDeliveredAt()).isNull();
        assertThat(second.getAttempts()).isEqualTo(1);
        assertThat(second.getLastError()).isEqualTo("down");
        verify(events, never()).sendTransferCompleted("{\"n\":3}"); // order kept, nothing skipped ahead
    }

    @Test
    void anEventRefusedForGood_isNoted_butDoesNotBlockTheOthers() {
        doThrow(new EventDeliveryException("fraud-service answered 400", true, null))
                .when(events).sendTransferCompleted("{\"n\":1}");

        int delivered = poller.deliverPending();

        assertThat(delivered).isEqualTo(2);
        assertThat(first.getDeliveredAt()).isNull();
        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(second.getDeliveredAt()).isNotNull();
        assertThat(third.getDeliveredAt()).isNotNull();
    }

    @Test
    void whenSwitchedOff_theScheduledRunDoesNothing() {
        OutboxPoller off = new OutboxPoller(outbox, events, Clock.fixed(NOW, ZoneOffset.UTC), 50, false);

        off.run();

        verify(outbox, never()).findByDeliveredAtIsNullOrderByCreatedAtAscIdAsc(any(Pageable.class));
    }
}
