package com.ygoleague.duel.engine;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Random;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A duel's randomness from its secret seed under {@link com.ygoleague.duel.api.DuelSpec#SECURE_SHUFFLE} (YGO-291): HMAC-SHA256
 * keyed by the seed, one stream per purpose. Deterministic, so a duel replays from its spec, and one-way: what a player
 * sees (their draws, the core's coin tosses and shuffles) reveals neither the seed nor the other streams. The legacy way,
 * one {@code java.util.Random}, keeps 48 bits a player could work out from a handful of draws, and with them the order of
 * both decks.
 */
final class SeedStream {

    private SeedStream() {}

    /** A Random for shuffling one player's Main Deck: everything it returns comes from HMAC(seed, "deck" + player, n). */
    static Random deck(long seed, int player) {
        return new HmacRandom(seed, "deck" + player);
    }

    /** The core's 256 bits of seed. */
    static long[] core(long seed) {
        HmacRandom r = new HmacRandom(seed, "core");
        long[] out = new long[4];
        for (int i = 0; i < 4; i++) out[i] = r.nextLong();
        return out;
    }

    /** {@link Random} whose every bit comes from the HMAC stream; {@link Random#nextInt(int)} and so shuffles work as ever. */
    private static final class HmacRandom extends Random {
        private final Mac mac;
        private final byte[] label;
        private long block;
        private ByteBuffer bits = ByteBuffer.allocate(0);

        HmacRandom(long seed, String purpose) {
            super(0);
            try {
                mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(ByteBuffer.allocate(Long.BYTES).putLong(seed).array(), "HmacSHA256"));
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("HmacSHA256 is part of every JDK", e);
            }
            label = purpose.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        protected int next(int n) {
            if (mac == null) return 0;   // Random's constructor calls setSeed before the fields are set; nothing is drawn then
            if (bits.remaining() < Integer.BYTES) {
                mac.update(label);
                mac.update(ByteBuffer.allocate(Long.BYTES).putLong(block++).array());
                bits = ByteBuffer.wrap(mac.doFinal());
            }
            return bits.getInt() >>> (32 - n);
        }
    }
}
