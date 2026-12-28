/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HexDumpOffsetTest {
    @Test
    void offsetsAtOrPastTheLimitHaveNothingToDisplay() {
        check(Bytes.allocateElasticOnHeap(32));
        check(Bytes.allocateDirect(32));
    }

    private static void check(Bytes<?> bytes) {
        try {
            bytes.append("abc");
            for (long offset : new long[]{3, 4, Long.MAX_VALUE})
                assertEquals("", bytes.toHexString(offset, 8));
            assertTrue(bytes.toHexString(0, 2).endsWith("... truncated"));
            assertThrows(IllegalArgumentException.class, () -> bytes.toHexString(-1, 1));
            assertEquals(0, bytes.readPosition());
            assertEquals(3, bytes.readLimit());
        } finally {
            bytes.releaseLast();
        }
    }
}
