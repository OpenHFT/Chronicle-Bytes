/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * contentEqualsLong must order its operands by readable length, not by realCapacity,
 * as its helpers only read the shorter side up to its own length.
 */
public class BytesInternalContentEqualsLongOrderTest extends BytesTestCommon {

    /**
     * a has the larger realCapacity but only 8 readable bytes; the bytes after its read limit
     * are not part of its content and must not be compared.
     */
    @Test
    public void hiddenBytesOfLargerCapacityStoreAreIgnored() {
        Bytes<?> a = Bytes.allocateDirect(4096);
        Bytes<?> b = Bytes.allocateDirect(64);
        try {
            fill(a, 0, 8, (byte) 0);
            fill(a, 8, 4096, (byte) 0x7F);
            a.readPositionRemaining(0, 8);
            fill(b, 0, 64, (byte) 0);
            b.readPositionRemaining(0, 64);
            assertEquals(8, a.realReadRemaining());
            assertEquals(64, b.realReadRemaining());

            // 8 zeros vs 64 zeros: equal once the shorter side is padded with zeros
            assertTrue(BytesInternal.contentEqualsLong(a, b));
            assertTrue(BytesInternal.contentEqualsLong(b, a));
        } finally {
            a.releaseLast();
            b.releaseLast();
        }
    }

    /**
     * The trailing-zero check must run over the longer store; non-zero bytes in its tail make
     * the contents differ, even when the shorter store's hidden bytes happen to match them.
     */
    @Test
    public void nonZeroTailOfLongerStoreIsDetected() {
        Bytes<?> a = Bytes.allocateDirect(4096);
        Bytes<?> b = Bytes.allocateDirect(64);
        try {
            fill(a, 0, 8, (byte) 0);
            fill(a, 8, 4096, (byte) 1);
            a.readPositionRemaining(0, 8);
            fill(b, 0, 8, (byte) 0);
            fill(b, 8, 64, (byte) 1);
            b.readPositionRemaining(0, 64);

            assertFalse(BytesInternal.contentEqualsLong(a, b));
            assertFalse(BytesInternal.contentEqualsLong(b, a));
        } finally {
            a.releaseLast();
            b.releaseLast();
        }
    }

    /**
     * Same lengths and capacities in the usual order still compare as before.
     */
    @Test
    public void longerStoreWithLargerCapacityStillCompares() {
        Bytes<?> a = Bytes.allocateDirect(4096);
        Bytes<?> b = Bytes.allocateDirect(64);
        try {
            fill(a, 0, 4096, (byte) 0);
            a.readPositionRemaining(0, 100);
            fill(b, 0, 64, (byte) 0);
            b.readPositionRemaining(0, 40);
            assertTrue(BytesInternal.contentEqualsLong(a, b));
            assertTrue(BytesInternal.contentEqualsLong(b, a));
            a.writeByte(99, (byte) 3);
            assertFalse(BytesInternal.contentEqualsLong(a, b));
            assertFalse(BytesInternal.contentEqualsLong(b, a));
        } finally {
            a.releaseLast();
            b.releaseLast();
        }
    }

    private static void fill(Bytes<?> bytes, long from, long to, byte value) {
        for (long i = from; i < to; i++)
            bytes.writeByte(i, value);
    }
}
