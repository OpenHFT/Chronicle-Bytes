/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.BufferUnderflowException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Characterises the documented end-of-input behaviour of the length-prefixed string readers:
 * with no bytes remaining they clear any reusable destination and read an empty string rather than throwing.
 */
class EndOfInputStringReadTest extends BytesTestCommon {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void stringReadsAtEndOfInputGiveEmptyString(boolean direct) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
        Bytes<?> dst = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeUtf8("x");
            bytes.writeUtf8(null);
            assertEquals("x", bytes.readUtf8());
            assertNull(bytes.readUtf8());
            assertEquals(0, bytes.readRemaining());
            long end = bytes.readPosition();

            // end of input reads as "", not null and not an exception, and does not move the cursor
            assertEquals("", bytes.readUtf8());
            assertEquals("", bytes.readUtf8());
            assertEquals("", bytes.read8bit());

            StringBuilder sb = new StringBuilder("old");
            assertTrue(bytes.readUtf8(sb));
            assertEquals("", sb.toString());
            sb.append("old");
            assertTrue(bytes.read8bit(sb));
            assertEquals("", sb.toString());

            dst.append("old");
            assertTrue(bytes.readUtf8(dst));
            assertEquals(0, dst.readRemaining());
            dst.append("old");
            assertTrue(bytes.read8bit(dst));
            assertEquals(0, dst.readRemaining());

            assertEquals(end, bytes.readPosition());

            // in contrast, a stop-bit read at end of input throws
            assertThrows(BufferUnderflowException.class, bytes::readStopBit);
        } finally {
            dst.releaseLast();
            bytes.releaseLast();
        }
    }
}
