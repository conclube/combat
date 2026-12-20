package com.example.combat.util;

import org.jetbrains.annotations.NotNull;

/**
 * Textbook implementation of the {@code xoroshiro128++} 1.0 pseudorandom number generator
 * by David Blackman and Sebastiano Vigna (2019).
 *
 * <p>Uses 128 bits of internal state ({@code s0}, {@code s1}) with period 2<sup>128</sup> &minus; 1,
 * transition constants {@code (a = 49, b = 21, c = 28)}, and scrambler
 * {@code rotl(s0 + s1, 17) + s0}. Single 64-bit seeds are expanded into the 128-bit state via
 * SplitMix64 as recommended by the reference specification.</p>
 *
 * <p>All state-mutating operations are synchronized so a single shared instance may be used
 * safely across commands and threads.</p>
 */
public final class Xoroshiro128PlusPlus {

    private static final long[] JUMP = {
        0x2bd7a6a6e99c2ddcL,
        0x0992ccaf6a6fca05L
    };

    private static final long[] LONG_JUMP = {
        0x360fd5f2cf8d5d99L,
        0x9c6e6877736c46e3L
    };

    private long s0;
    private long s1;

    /**
     * Seeds the generator from a 64-bit value using SplitMix64 to populate both 64-bit state words.
     */
    public Xoroshiro128PlusPlus(long seed) {
        long state = seed;
        long init0 = splitMix64(state += 0x9E3779B97F4A7C15L);
        long init1 = splitMix64(state += 0x9E3779B97F4A7C15L);
        // Defensive guard: xoroshiro128++ state must never be all-zero.
        if (init0 == 0L && init1 == 0L) {
            init0 = splitMix64(state + 0x9E3779B97F4A7C15L);
        }
        this.s0 = init0;
        this.s1 = init1;
    }

    /**
     * Initializes the generator directly from a 128-bit state pair.
     *
     * @throws IllegalArgumentException if both {@code s0} and {@code s1} are zero
     */
    public Xoroshiro128PlusPlus(long s0, long s1) {
        if (s0 == 0L && s1 == 0L) {
            throw new IllegalArgumentException("Xoroshiro128++ state cannot be all zero");
        }
        this.s0 = s0;
        this.s1 = s1;
    }

    public static @NotNull Xoroshiro128PlusPlus seededFromNanoTime() {
        return new Xoroshiro128PlusPlus(System.nanoTime());
    }

    /**
     * Generates the next 64-bit pseudorandom value using textbook {@code xoroshiro128++} 1.0.
     */
    public synchronized long nextLong() {
        final long s0 = this.s0;
        long s1 = this.s1;
        final long result = Long.rotateLeft(s0 + s1, 17) + s0;

        s1 ^= s0;
        this.s0 = Long.rotateLeft(s0, 49) ^ s1 ^ (s1 << 21);
        this.s1 = Long.rotateLeft(s1, 28);

        return result;
    }

    /**
     * Returns the upper 32 bits of {@link #nextLong()}.
     */
    public int nextInt() {
        return (int) (nextLong() >>> 32);
    }

    /**
     * Returns an unbiased uniformly distributed integer in {@code [0, bound)}.
     */
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive: " + bound);
        }
        int mask = bound - 1;
        int r = nextInt();
        if ((bound & mask) == 0) {
            return r >>> (32 - Integer.numberOfTrailingZeros(bound));
        }
        for (int u = r >>> 1; u + mask - (r = u % bound) < 0; u = nextInt() >>> 1) {
            // Rejection sampling eliminates modulo bias for non-powers of two (d6, d10, d12, d20)
        }
        return r;
    }

    /**
     * Returns an unbiased uniformly distributed integer in {@code [origin, bound)}.
     */
    public int nextInt(int origin, int bound) {
        if (origin >= bound) {
            throw new IllegalArgumentException("bound must be greater than origin: [" + origin + ", " + bound + ")");
        }
        long range = (long) bound - origin;
        if (range <= Integer.MAX_VALUE) {
            return origin + nextInt((int) range);
        }
        // Fallback for ranges exceeding Integer.MAX_VALUE
        while (true) {
            int value = nextInt();
            if (value >= origin && value < bound) {
                return value;
            }
        }
    }

    /**
     * Advances the state forward by 2<sup>64</sup> calls to {@link #nextLong()}.
     */
    public synchronized void jump() {
        applyJump(JUMP);
    }

    /**
     * Advances the state forward by 2<sup>96</sup> calls to {@link #nextLong()}.
     */
    public synchronized void longJump() {
        applyJump(LONG_JUMP);
    }

    private void applyJump(long[] jumpPoly) {
        long acc0 = 0L;
        long acc1 = 0L;
        for (long word : jumpPoly) {
            for (int b = 0; b < 64; b++) {
                if ((word & (1L << b)) != 0L) {
                    acc0 ^= this.s0;
                    acc1 ^= this.s1;
                }
                nextLong();
            }
        }
        this.s0 = acc0;
        this.s1 = acc1;
    }

    private static long splitMix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
