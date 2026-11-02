package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class RequestGateTest {
    private long now = 1_000;
    private final RequestGate gate = new RequestGate(() -> now);

    // Every read answers (code health DATA-1): in flight until answered, however long
    @Test
    public void aRequestInFlightIsNotSentAgainHoweverLongItTakes() {
        assertNotNull(gate.trySend("a"));
        now += 10 * 60_000;

        assertNull(gate.trySend("a"));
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
        gate.forget("a");
        now += 1;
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
