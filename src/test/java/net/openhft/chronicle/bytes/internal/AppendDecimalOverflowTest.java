/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class AppendDecimalOverflowTest extends BytesTestCommon {

    @Test
    public void rejectsNegativeAndOverflowingDecimalPlaces() {
        Bytes<byte[]> bytes = Bytes.allocateElasticOnHeap(32);
        try {
            BytesInternal.appendDecimal(bytes, 1L, 0L, -1, 8);
            fail("Expected IllegalArgumentException for negative decimalPlaces");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            BytesInternal.appendDecimal(bytes, 1L, 0L, Integer.MAX_VALUE - 1, 8);
            fail("Expected IllegalArgumentException for Integer.MAX_VALUE - 1 decimalPlaces");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            BytesInternal.appendDecimal(bytes, -1L, 0L, Integer.MAX_VALUE, 8);
            fail("Expected IllegalArgumentException for Integer.MAX_VALUE decimalPlaces");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void formatsValidSmallDecimal() {
        Bytes<byte[]> bytes = Bytes.allocateElasticOnHeap(32);
        BytesInternal.appendDecimal(bytes, 123L, 0L, 4, 6);
        bytes.readLimit(6);
        assertEquals("0.0123", bytes.toString());
    }
}
