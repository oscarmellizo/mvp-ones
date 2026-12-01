package com.ones.api.domain.secret_santa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

import org.junit.jupiter.api.Test;

class SecretSantaDrawAlgorithmTest {

    @Test
    void producesDeterministicCompleteDerangement() {
        List<String> ids = List.of("owner", "guest-a", "guest-b", "guest-c");
        byte[] seed = new byte[32];
        seed[0] = 42;

        List<SecretSantaAssignment> first =
                SecretSantaDrawAlgorithm.draw("event", "draw", ids, seed);
        List<SecretSantaAssignment> retry =
                SecretSantaDrawAlgorithm.draw("event", "draw", ids, seed);

        assertEquals(first, retry);
        assertEquals(ids.size(), first.size());
        assertEquals(ids.size(), first.stream().map(SecretSantaAssignment::giverUserId).distinct().count());
        assertEquals(ids.size(), first.stream().map(SecretSantaAssignment::recipientUserId).distinct().count());
        assertTrue(first.stream().noneMatch(a -> a.giverUserId().equals(a.recipientUserId())));
    }

    @Test
    void supportsTwoParticipantsWithReciprocalAssignment() {
        byte[] seed = new byte[32];
        List<SecretSantaAssignment> assignments =
                SecretSantaDrawAlgorithm.draw("event", "draw", List.of("a", "b"), seed);

        assertEquals(2, assignments.size());
        assertTrue(assignments.stream().allMatch(a -> !a.giverUserId().equals(a.recipientUserId())));
    }

    @Test
    void threeParticipantDerangementsAreApproximatelyUniform() {
        Map<String, Integer> outcomes = new HashMap<>();
        for (int i = 0; i < 2_000; i++) {
            byte[] seed = new byte[32];
            ByteBuffer.wrap(seed).putInt(i);
            String recipient = SecretSantaDrawAlgorithm
                    .draw("event", "draw", List.of("a", "b", "c"), seed)
                    .stream()
                    .filter(assignment -> assignment.giverUserId().equals("a"))
                    .findFirst()
                    .orElseThrow()
                    .recipientUserId();
            outcomes.merge(recipient, 1, Integer::sum);
        }

        assertEquals(2, outcomes.size());
        assertTrue(outcomes.values().stream().allMatch(count -> count >= 800 && count <= 1_200));
    }

    @Test
    void rejectsInvalidParticipantSets() {
        byte[] seed = new byte[32];
        assertThrows(IllegalArgumentException.class,
                () -> SecretSantaDrawAlgorithm.draw("event", "draw", List.of("a"), seed));
        assertThrows(IllegalArgumentException.class,
                () -> SecretSantaDrawAlgorithm.draw("event", "draw", List.of("a", "a"), seed));
    }
}
