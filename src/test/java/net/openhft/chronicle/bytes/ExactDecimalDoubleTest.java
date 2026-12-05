/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExactDecimalDoubleTest extends BytesTestCommon {

    private static void assertRawBits(String input, double expected) {
        for (boolean direct : new boolean[]{false, true}) {
            Bytes<?> bytes = direct ? Bytes.allocateElasticDirect(128) : Bytes.allocateElasticOnHeap(128);
            try {
                bytes.append(input);
                double actual = bytes.parseDouble();
                assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual),
                        () -> "input=" + input + " direct=" + direct + " expected=" + expected + " actual=" + actual);
                assertTrue(bytes.lastNumberHadDigits(), input);
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void extremeAndRoundingBoundarySpellingsMatchDoubleParseDouble() {
        String[] cases = {
                Double.toString(Double.MAX_VALUE),
                Double.toString(-Double.MAX_VALUE),
                "+" + Double.toString(Double.MAX_VALUE),
                Double.toString(Double.MIN_VALUE),
                Double.toString(-Double.MIN_VALUE),
                "+" + Double.toString(Double.MIN_VALUE),
                "1.7976931348623158e308",
                "-1.7976931348623158e308",
                "2.4703282292062328e-324",
                "-2.4703282292062328e-324",
                "9614441211414.884",
                "-9614441211414.884"
        };

        Bytes<?> bytes = Bytes.allocateElasticOnHeap(128);
        try {
            for (String s : cases) {
                double expected = Double.parseDouble(s);
                assertRawBits(s, expected);

                // Comma delimiter consumed, following integer readable
                bytes.clear().append("  ").append(s).append(",7");
                assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(bytes.parseDouble()), s);
                assertTrue(bytes.lastNumberHadDigits(), s);
                assertEquals(7L, bytes.parseLong(), s);

                // JSON closing brace preserved for exponents (parseLong leaves '}' unread)
                bytes.clear().append(s).append("}");
                assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(bytes.parseDouble()), s);
                if (s.indexOf('e') >= 0 || s.indexOf('E') >= 0) {
                    assertEquals('}', bytes.readUnsignedByte(), s);
                } else {
                    assertEquals(0L, bytes.readRemaining(), s);
                }
            }

            bytes.clear().append("9614441211414.884,7");
            assertEquals(Double.doubleToRawLongBits(Double.parseDouble("9614441211414.884")),
                    Double.doubleToRawLongBits(bytes.parseDouble()));
            assertEquals(3, bytes.lastDecimalPlaces());
            assertEquals(7L, bytes.parseLong());

            bytes.clear().append("1.7976931348623158e308,7");
            assertEquals(Double.doubleToRawLongBits(Double.MAX_VALUE),
                    Double.doubleToRawLongBits(bytes.parseDouble()));
            assertEquals(0, bytes.lastDecimalPlaces());
            assertEquals(7L, bytes.parseLong());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void negativeZeroOverflowUnderflowAndSubnormals() {
        assertRawBits("-0.0", -0.0);
        assertRawBits("-0", -0.0);
        assertRawBits("-0.0000000000000000000000000000", -0.0);
        assertRawBits("-1e-400", -0.0);
        assertRawBits("-2.470328229206232e-324", -0.0);

        assertRawBits("0.0", 0.0);
        assertRawBits("0", 0.0);
        assertRawBits("+0.0", 0.0);
        assertRawBits("0.0000000000000000000000000000", 0.0);
        assertRawBits("1e-400", 0.0);
        assertRawBits("2.470328229206232e-324", 0.0);

        assertRawBits("1e400", Double.POSITIVE_INFINITY);
        assertRawBits("-1e400", Double.NEGATIVE_INFINITY);
        assertRawBits("1.7976931348623159e308", Double.POSITIVE_INFINITY);
        assertRawBits("-1.7976931348623159e308", Double.NEGATIVE_INFINITY);
        assertRawBits("1e4294967296", Double.POSITIVE_INFINITY);
        assertRawBits("1e99999999999999999999", Double.POSITIVE_INFINITY);

        StringBuilder minSubnormal = new StringBuilder("0.");
        for (int i = 0; i < 323; i++)
            minSubnormal.append('0');
        minSubnormal.append("49");

        String[] subnormals = {
                Double.toString(Double.MIN_NORMAL),
                "2.225073858507201E-308",
                "1e-310",
                "-1e-310",
                "5e-324",
                "-5e-324",
                minSubnormal.toString()
        };
        for (String s : subnormals)
            assertRawBits(s, Double.parseDouble(s));
    }

    @Test
    void fastPathBoundaryDotsZeroPaddingUnderscoreExponentsAndSpecials() {
        String[] exactCases = {
                "0.0", "123.45", "-98765.4321", "0.000125", "1000000.5",
                "42.75", "3.14159265", "-0.01", "99999.99", "12345678.9012",
                "9007199254740991", "9007199254740992", "9007199254740993",
                "-9007199254740991", "-9007199254740993",
                ".5", "5.", "-.5", "+.5",
                ".1234567890123456789", "1234567890123456789.",
                ".5e-300", "5.e300",
                "0000000000000000000000000000001.2345678901234567e-25",
                "123.45000000000000000000000000000",
                "1.1090634136472321E-38",
                "9.846819127264117E-32"
        };
        for (String s : exactCases)
            assertRawBits(s, Double.parseDouble(s));

        // Underscores in exponent are skipped by parseLong and preserved in exact fallback
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            bytes.append("1.2345678901234567e1_00,7");
            assertEquals(Double.doubleToRawLongBits(Double.parseDouble("1.2345678901234567e100")),
                    Double.doubleToRawLongBits(bytes.parseDouble()));
            assertEquals(7L, bytes.parseLong());

            bytes.clear().append("1.2345678901234567e-1_00,7");
            assertEquals(Double.doubleToRawLongBits(Double.parseDouble("1.2345678901234567e-100")),
                    Double.doubleToRawLongBits(bytes.parseDouble()));
            assertEquals(7L, bytes.parseLong());

            bytes.clear().append("NaN");
            assertTrue(Double.isNaN(bytes.parseDouble()));
            bytes.clear().append("Infinity");
            assertEquals(Double.POSITIVE_INFINITY, bytes.parseDouble());
            bytes.clear().append("-Infinity");
            assertEquals(Double.NEGATIVE_INFINITY, bytes.parseDouble());
            bytes.clear().append("+Infinity");
            assertEquals(Double.POSITIVE_INFINITY, bytes.parseDouble());

            for (String empty : new String[]{"", " ", "-"}) {
                bytes.clear().append(empty);
                assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(bytes.parseDouble()), empty);
                assertFalse(bytes.lastNumberHadDigits(), empty);
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void seededFiniteDoublesRoundTripBitIdentically() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            Random rng = new Random(42);
            int checked = 0;
            for (int i = 0; i < 20_000; i++) {
                double value = Double.longBitsToDouble(rng.nextLong());
                if (!Double.isFinite(value))
                    continue;
                checked++;
                final int draw = checked;
                String spelling = Double.toString(value);
                bytes.clear().append8bit(spelling);
                if ((draw & 7) == 0)
                    bytes.append8bit(",7");
                double actual = bytes.parseDouble();
                assertEquals(Double.doubleToRawLongBits(value), Double.doubleToRawLongBits(actual),
                        () -> "draw=" + draw + " spelling=" + spelling
                                + " expected=" + Double.toHexString(value)
                                + " actual=" + Double.toHexString(actual));
                if ((draw & 7) == 0)
                    assertEquals(7L, bytes.parseLong(), spelling);
            }
            assertTrue(checked > 19_000);
        } finally {
            bytes.releaseLast();
        }
    }
}
