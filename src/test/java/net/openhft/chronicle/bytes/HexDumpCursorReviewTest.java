/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.Test;

import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class HexDumpCursorReviewTest extends BytesTestCommon {

    @Test
    public void negativeReadCursorsThrowUnderflowAndPreserveAllState() {
        for (boolean elastic : new boolean[]{false, true}) {
            HexDumpBytes hex = elastic ? new HexDumpBytes() : new HexDumpBytes(Bytes.allocateDirect(64));
            try {
                hex.writeInt(0x11223344);
                hex.writeLong(0x5566778899AABBCCL);
                String dumpBefore = hex.toHexString();
                hex.readPosition(4L);
                long rpBefore = hex.readPosition();
                long rlBefore = hex.readLimit();
                long wpBefore = hex.writePosition();
                long capBefore = hex.capacity();

                for (long bad : new long[]{-1L, -4096L, Long.MIN_VALUE}) {
                    assertThrows(BufferUnderflowException.class, () -> hex.readPosition(bad));
                    assertEquals(rpBefore, hex.readPosition());
                    assertEquals(rlBefore, hex.readLimit());
                    assertEquals(wpBefore, hex.writePosition());
                    assertEquals(capBefore, hex.capacity());

                    assertThrows(BufferUnderflowException.class, () -> hex.readLimit(bad));
                    assertEquals(rpBefore, hex.readPosition());
                    assertEquals(rlBefore, hex.readLimit());
                    assertEquals(wpBefore, hex.writePosition());
                    assertEquals(capBefore, hex.capacity());
                }
                assertEquals(0x5566778899AABBCCL, hex.readLong(4L));
                assertEquals(dumpBefore, hex.toHexString());
            } finally {
                hex.releaseLast();
            }
        }
    }

    @Test
    public void rejectedUpperTextCursorInPackedPositionDoesNotPartiallyMutateBaseCursor() {
        HexDumpBytes hex = new HexDumpBytes();
        try {
            hex.writeLong(0x0102030405060708L);
            hex.writeLong(0x1112131415161718L);
            String dumpBefore = hex.toHexString();
            hex.readPosition(2L);
            long rpBefore = hex.readPosition();
            long rlBefore = hex.readLimit();
            long wpBefore = hex.writePosition();

            long invalidPacked = (1_000_000L << 32) | 8L;

            assertThrows(BufferUnderflowException.class, () -> hex.readPosition(invalidPacked));
            assertEquals("Rejected packed readPosition mutated base readPosition before text failed",
                    rpBefore, hex.readPosition());

            assertThrows(BufferUnderflowException.class, () -> hex.readLimit(invalidPacked));
            assertEquals("Rejected packed readLimit mutated base readLimit before text failed",
                    rlBefore, hex.readLimit());

            assertThrows(BufferOverflowException.class, () -> hex.writePosition(invalidPacked));
            assertEquals("Rejected packed writePosition mutated base writePosition before text failed",
                    wpBefore, hex.writePosition());
            assertEquals(dumpBefore, hex.toHexString());
        } finally {
            hex.releaseLast();
        }
    }
}
