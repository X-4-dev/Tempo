package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class RequestGateTest {
    private long now = 1_000;
    private final RequestGate gate = new RequestGate(() -> now);

    @Test
    public void aRequestInFlightIsNotSentAgain() {
        assertNotNull(gate.trySend("a"));
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS - 1;

        assertNull(gate.trySend("a"));
    }

    @Test
    public void anUnansweredRequestIsSentAgainAfterTheTimeout() {
        gate.trySend("a");
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS;

        assertNotNull(gate.trySend("a"));
    }

    @Test
    public void anAnsweredRequestCanBeSentAgainAtOnce() {
        Long sent = gate.trySend("a");
        gate.answered("a", sent);

        assertNotNull(gate.trySend("a"));
    }

    @Test
    public void aLateAnswerDoesNotReleaseTheRequestThatReplacedIt() {
        Long first = gate.trySend("a");
        now += RequestGate.IN_FLIGHT_TIMEOUT_MS;
        gate.trySend("a");

        gate.answered("a", first);

        assertNull(gate.trySend("a"));
    }

    @Test
    public void keysAreIndependentAndCanBeForgotten() {
        gate.trySend("a");

        assertNotNull(gate.trySend("b"));
        gate.forget("a");
        assertNotNull(gate.trySend("a"));
    }
}
