/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Regression tests for the scale and range limits of {@link StreamingDataOutput#writeBigDecimal(BigDecimal)}
 * and {@link StreamingDataOutput#writeStopBitDecimal(double)} and their readers.
 */
public class DecimalRoundTripLimitsTest {

    private static BigDecimal roundTrip(BigDecimal bd) {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeBigDecimal(bd);
            BigDecimal read = bytes.readBigDecimal();
            assertEquals(0, bytes.readRemaining());
            return read;
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void bigDecimalNegativeScaleRoundTrips() {
        BigDecimal stripped = BigDecimal.valueOf(1000).stripTrailingZeros();
        assertEquals(-3, stripped.scale());
        assertEquals(stripped, roundTrip(stripped));
        assertEquals(new BigDecimal("1E+3"), roundTrip(new BigDecimal("1E+3")));
        assertEquals(new BigDecimal("-12E+7"), roundTrip(new BigDecimal("-12E+7")));
    }

    @Test
    public void bigDecimalExtremeScalesRoundTrip() {
        BigDecimal min = new BigDecimal(BigInteger.valueOf(7), Integer.MIN_VALUE);
        BigDecimal max = new BigDecimal(BigInteger.valueOf(-7), Integer.MAX_VALUE);
        assertEquals(min, roundTrip(min));
        assertEquals(max, roundTrip(max));
    }

    @Test
    public void bigDecimalNonNegativeScalesStillRoundTrip() {
        assertEquals(new BigDecimal("1.5"), roundTrip(new BigDecimal("1.5")));
        assertEquals(new BigDecimal("1000"), roundTrip(new BigDecimal("1000")));
        assertEquals(BigDecimal.ZERO, roundTrip(BigDecimal.ZERO));
    }

    @Test
    public void bigDecimalScaleOutsideIntRangeIsRejected() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeBigInteger(BigInteger.ONE);
            bytes.writeStopBit(1L << 40);
            assertThrows(ArithmeticException.class, bytes::readBigDecimal);
        } finally {
            bytes.releaseLast();
        }
    }

    private static double stopBitDecimalRoundTrip(double d) {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeStopBitDecimal(d);
            return bytes.readStopBitDecimal();
        } finally {
            bytes.releaseLast();
        }
    }

    private static void assertWriteRejected(double d) {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeByte((byte) 42);
            assertThrows(IllegalArgumentException.class, () -> bytes.writeStopBitDecimal(d), String.valueOf(d));
            assertEquals(1L, bytes.writePosition());
            assertEquals(42, bytes.readUnsignedByte());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void stopBitDecimalLargestWholeValuesRoundTrip() {
        double largest = (double) (Long.MAX_VALUE / 10 - 127);
        assertEquals(9.223372036854775E17, largest, 0.0);
        assertEquals(largest, stopBitDecimalRoundTrip(largest), 0.0);
        assertEquals(-largest, stopBitDecimalRoundTrip(-largest), 0.0);
        assertEquals(9.2e17, stopBitDecimalRoundTrip(9.2e17), 0.0);
        assertEquals(123.45, stopBitDecimalRoundTrip(123.45), 0.0);
        assertEquals(0.0, stopBitDecimalRoundTrip(0.0), 0.0);
    }

    @Test
    public void stopBitDecimalRejectsWholeValuesThatOverflow() {
        assertWriteRejected(Math.nextUp((double) (Long.MAX_VALUE / 10 - 127)));
        assertWriteRejected(9.3e17);
        assertWriteRejected(1e18);
        assertWriteRejected(-1e18);
        assertWriteRejected(0x1p62);
        assertWriteRejected(-0x1p62);
        assertWriteRejected(0x1p63);
        assertWriteRejected(1e19);
        assertWriteRejected(-1e19);
        assertWriteRejected(1e300);
        assertWriteRejected(Double.MAX_VALUE);
    }

    @Test
    public void stopBitDecimalRejectsNonFiniteValues() {
        assertWriteRejected(Double.NaN);
        assertWriteRejected(Double.POSITIVE_INFINITY);
        assertWriteRejected(Double.NEGATIVE_INFINITY);
    }

    @Test
    public void readStopBitDecimalOfLongMinValueDoesNotOverflowScale() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeStopBit(Long.MIN_VALUE);
            // Long.MIN_VALUE % 10 == -8, so the scale is 8 and the unscaled value is Long.MIN_VALUE / 10
            assertEquals((Long.MIN_VALUE / 10) / 1e8, bytes.readStopBitDecimal(), 0.0);

            bytes.clear();
            bytes.writeStopBit(Long.MIN_VALUE + 1);
            assertEquals(((Long.MIN_VALUE + 1) / 10) / 1e7, bytes.readStopBitDecimal(), 0.0);
        } finally {
            bytes.releaseLast();
        }
    }
}
