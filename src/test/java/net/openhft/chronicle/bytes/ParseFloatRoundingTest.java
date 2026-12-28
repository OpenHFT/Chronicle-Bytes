/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ByteStringParser#parseFloat()} must round the decimal once, straight to a float.
 * Parsing to a double and casting rounds twice: a decimal just above the midpoint between two
 * floats can round to that exact midpoint as a double, and the cast then ties to even.
 */
class ParseFloatRoundingTest extends BytesTestCommon {

    private static float parse(Bytes<?> bytes, String s) {
        bytes.clear();
        bytes.append(s);
        return bytes.parseFloat();
    }

    @Test
    void upperFiniteBoundaryRoundsOnEitherSideOfTheMidpoint() {
        java.math.BigInteger midpoint = java.math.BigInteger.ONE.shiftLeft(128)
                .subtract(java.math.BigInteger.ONE.shiftLeft(103));
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(80);
        try {
            for (int delta : new int[]{-1, 0, 1}) {
                for (int sign : new int[]{-1, 1}) {
                    String s = midpoint.add(java.math.BigInteger.valueOf(delta))
                            .multiply(java.math.BigInteger.valueOf(sign)).toString();
                    assertEquals(Float.floatToRawIntBits(Float.parseFloat(s)),
                            Float.floatToRawIntBits(parse(bytes, s)), s);
                }
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void integerMidpointsAndFractionalNeighboursRemainDistinct() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            for (String input : new String[]{"16777217", "-20000001", "16777217.0000000001",
                    "16777216.9999999999", "-20000001.0000000001", "1.67772170000000001e7"}) {
                bytes.clear().append(input).append(",17");
                assertEquals(Float.floatToRawIntBits(Float.parseFloat(input)),
                        Float.floatToRawIntBits(bytes.parseFloat()), input);
                assertEquals(17, bytes.parseLong());
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void aboveMidpointRoundsUp() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            // 1 + 2^-24 is the midpoint between 1.0f and 1.0000001f
            String[] above = {
                    "1.0000000596046448",
                    "1.00000005960464478",
                    "1.0000000596046447753906250001",
                    "-1.0000000596046448",
                    "1.0000000596046448e0 ",
                    "  10.000000596046448e-1,"
            };
            for (String s : above) {
                float expected = Float.parseFloat(s.trim().replace(",", ""));
                assertEquals(expected, parse(bytes, s), 0.0f, s);
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void exactMidpointAndBelowStillRoundToEven() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            assertEquals(1.0f, parse(bytes, "1.000000059604644775390625"), 0.0f);
            assertEquals(1.0f, parse(bytes, "1.0000000596046446"), 0.0f);
            assertEquals(1.0000001f, parse(bytes, "1.00000006"), 0.0f);
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void parseFloatLeavesPositionAndDecimalPlacesAsParseDouble() {
        Bytes<?> a = Bytes.allocateElasticOnHeap(64);
        Bytes<?> b = Bytes.allocateElasticOnHeap(64);
        try {
            String s = "1.0000000596046448 next";
            a.append(s);
            b.append(s);
            a.parseFloat();
            b.parseDouble();
            assertEquals(b.readPosition(), a.readPosition());
            assertEquals(b.lastDecimalPlaces(), a.lastDecimalPlaces());
            assertEquals(b.lastNumberHadDigits(), a.lastNumberHadDigits());
        } finally {
            a.releaseLast();
            b.releaseLast();
        }
    }

    @Test
    void midpointsAcrossTheFloatRangeMatchFloatParseFloat() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            Random rnd = new Random(286);
            for (int i = 0; i < 20000; i++) {
                float f = Float.intBitsToFloat(rnd.nextInt() & 0x7F7FFFFF);
                if (f == 0 || Float.isNaN(f))
                    continue;
                double mid = ((double) f + (double) Math.nextUp(f)) / 2;
                // just above the midpoint, written with enough digits to round to the midpoint as a double
                String s = new java.math.BigDecimal(mid).add(new java.math.BigDecimal(Math.ulp(mid)).divide(java.math.BigDecimal.valueOf(1000))).toString();
                assertEquals(Float.parseFloat(s), parse(bytes, s), 0.0f, s);
            }
        } finally {
            bytes.releaseLast();
        }
    }
}
