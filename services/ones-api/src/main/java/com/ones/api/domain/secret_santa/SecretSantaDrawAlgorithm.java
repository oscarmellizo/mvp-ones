package com.ones.api.domain.secret_santa;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class SecretSantaDrawAlgorithm {

    private SecretSantaDrawAlgorithm() {
    }

    public static List<SecretSantaAssignment> draw(
            String eventId,
            String drawId,
            List<String> participantIds,
            byte[] seed
    ) {
        if (participantIds == null || participantIds.size() < 2) {
            throw new IllegalArgumentException("At least two participants are required");
        }
        if (participantIds.stream().anyMatch(id -> id == null || id.isBlank())
                || participantIds.stream().distinct().count() != participantIds.size()) {
            throw new IllegalArgumentException("Participant IDs must be present and unique");
        }
        if (seed == null || seed.length < 32) {
            throw new IllegalArgumentException("A 256-bit draw seed is required");
        }

        List<String> givers = participantIds.stream().sorted().toList();
        CounterRandom random = new CounterRandom(seed);
        List<String> recipients;
        do {
            recipients = new ArrayList<>(givers);
            for (int i = recipients.size() - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                Collections.swap(recipients, i, j);
            }
        } while (hasFixedPoint(givers, recipients));

        List<SecretSantaAssignment> assignments = new ArrayList<>(givers.size());
        for (int i = 0; i < givers.size(); i++) {
            assignments.add(new SecretSantaAssignment(eventId, drawId, givers.get(i), recipients.get(i)));
        }
        return List.copyOf(assignments);
    }

    private static boolean hasFixedPoint(List<String> givers, List<String> recipients) {
        for (int i = 0; i < givers.size(); i++) {
            if (givers.get(i).equals(recipients.get(i))) return true;
        }
        return false;
    }

    private static final class CounterRandom {
        private final byte[] key;
        private long counter;
        private byte[] block = new byte[0];
        private int offset;

        private CounterRandom(byte[] seed) {
            key = seed.clone();
        }

        private int nextInt(int bound) {
            long limit = (1L << 32) - ((1L << 32) % bound);
            while (true) {
                long value = Integer.toUnsignedLong(nextInt32());
                if (value < limit) return (int) (value % bound);
            }
        }

        private int nextInt32() {
            if (offset + Integer.BYTES > block.length) refill();
            int value = ByteBuffer.wrap(block, offset, Integer.BYTES).getInt();
            offset += Integer.BYTES;
            return value;
        }

        private void refill() {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(key, "HmacSHA256"));
                block = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(counter++).array());
                offset = 0;
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("Unable to initialize draw randomness", e);
            }
        }
    }
}
