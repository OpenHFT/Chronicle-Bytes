/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.OS;
import org.junit.Test;

import java.nio.BufferUnderflowException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Verifies that {@link HexDumpBytes} positional read and cursor delegates decode packed
 * {@code (binary | text << 32)} positions and preserve the {@link HexDumpBytes} wrapper.
 */
public class HexDumpPositionDelegatesTest extends BytesTestCommon {

    @Test
    public void readPositionUnlimitedDecodesPackedPositionAndReturnsWrapper() {
        HexDumpBytes hdb = new HexDumpBytes(Bytes.allocateDirect(64));
        try {
            hdb.writeHexDumpDescription("prefix").writeInt(0x11223344);
            long saved = hdb.writePosition();
            assertTrue("packed position must carry non-zero text offset", (saved >>> 32) > 0);
            hdb.writeInt(0x55667788);

            Bytes<Void> fluent = hdb.readPositionUnlimited(saved);
            assertSame(hdb, fluent);
            assertEquals(saved, hdb.readPosition());
            assertEquals(0x55667788, hdb.readInt());
        } finally {
            hdb.releaseLast();
        }
    }

    @Test
    public void readPositionRemainingDecodesPackedPositionAndReturnsWrapper() {
        HexDumpBytes hdb = new HexDumpBytes(Bytes.allocateDirect(64));
        try {
            hdb.writeHexDumpDescription("header").writeInt(10);
            long saved = hdb.writePosition();
            assertTrue("packed position must carry non-zero text offset", (saved >>> 32) > 0);
            hdb.writeInt(20);
            hdb.writeInt(30);

            Bytes<Void> fluent = hdb.readPositionRemaining(saved, 4);
            assertSame(hdb, fluent);
            assertEquals(saved, hdb.readPosition());
            assertEquals(4L, hdb.readRemaining());
            assertEquals(20, hdb.readInt());
            assertEquals(0L, hdb.readRemaining());
        } finally {
            hdb.releaseLast();
        }
    }

    @Test
    public void readUtf8DelegatesDecodePackedPosition() {
        HexDumpBytes hdb = new HexDumpBytes(Bytes.allocateDirect(128));
        try {
            hdb.writeHexDumpDescription("lead").writeInt(7);
            long saved = hdb.writePosition();
            assertTrue("packed position must carry non-zero text offset", (saved >>> 32) > 0);
            hdb.writeUtf8("chronicle");
            long expectedNextOffset = hdb.writePosition() & HexDumpBytes.MASK;
            long beforeRead = hdb.readPosition();

            StringBuilder sb = new StringBuilder();
            assertEquals(expectedNextOffset, hdb.readUtf8(saved, sb));
            assertEquals("chronicle", sb.toString());

            sb.setLength(0);
            assertEquals(expectedNextOffset, hdb.readUtf8Limited(saved, sb, 16));
            assertEquals("chronicle", sb.toString());

            assertEquals("chronicle", hdb.readUtf8Limited(saved, 16));
            assertEquals(beforeRead, hdb.readPosition());
        } finally {
            hdb.releaseLast();
        }
    }

    @Test
    public void addressForReadAndNativeReadDecodePackedPosition() {
        HexDumpBytes hdb = new HexDumpBytes(Bytes.allocateDirect(64));
        Bytes<?> dest = Bytes.allocateDirect(16);
        try {
            hdb.writeHexDumpDescription("native").writeInt(0x01020304);
            long saved = hdb.writePosition();
            assertTrue("packed position must carry non-zero text offset", (saved >>> 32) > 0);
            hdb.writeLong(0x1122334455667788L);

            long addr = hdb.addressForRead(saved);
            assertEquals(hdb.addressForRead(saved & HexDumpBytes.MASK), addr);
            assertEquals(0x1122334455667788L, OS.memory().readLong(addr));

            hdb.nativeRead(saved, dest.addressForWrite(0), 8);
            assertEquals(0x1122334455667788L, dest.readLong(0));
        } finally {
            dest.releaseLast();
            hdb.releaseLast();
        }
    }

    @Test
    public void primitiveAndVolatileReadsDecodePackedPositions() {
        HexDumpBytes hdb = new HexDumpBytes(Bytes.allocateDirect(128));
        try {
            hdb.writeHexDumpDescription("primitives").writeByte((byte) 0x55);

            long bytePos = hdb.writePosition();
            assertTrue((bytePos >>> 32) > 0);
            hdb.writeByte((byte) 0xAB);

            long shortPos = hdb.writePosition();
            hdb.writeShort((short) 0x1234);

            long intPos = hdb.writePosition();
            hdb.writeInt(0x76543210);

            long longPos = hdb.writePosition();
            hdb.writeLong(0x0123456789ABCDEFL);

            long floatPos = hdb.writePosition();
            hdb.writeFloat(12.5f);

            long doublePos = hdb.writePosition();
            hdb.writeDouble(34.75d);

            assertEquals((byte) 0xAB, hdb.readByte(bytePos));
            assertEquals(0xAB, hdb.peekUnsignedByte(bytePos));
            assertEquals((byte) 0xAB, hdb.readVolatileByte(bytePos));

            assertEquals((short) 0x1234, hdb.readShort(shortPos));
            assertEquals((short) 0x1234, hdb.readVolatileShort(shortPos));

            assertEquals(0x76543210, hdb.readInt(intPos));
            assertEquals(0x76543210, hdb.readVolatileInt(intPos));

            assertEquals(0x0123456789ABCDEFL, hdb.readLong(longPos));
            assertEquals(0x0123456789ABCDEFL, hdb.readVolatileLong(longPos));

            assertEquals(12.5f, hdb.readFloat(floatPos), 0.0f);
            assertEquals(34.75d, hdb.readDouble(doublePos), 0.0d);
        } finally {
            hdb.releaseLast();
        }
    }

    @Test
    public void negativeOffsetsRemainRejectedWithoutMasking() {
        HexDumpBytes hdb = new HexDumpBytes(Bytes.allocateDirect(64));
        Bytes<?> dest = Bytes.allocateDirect(8);
        try {
            hdb.writeInt(1);
            assertThrows(IllegalArgumentException.class, () -> hdb.addressForRead(-1));
            assertThrows(BufferUnderflowException.class, () -> hdb.readPositionUnlimited(-1));
            assertThrows(BufferUnderflowException.class, () -> hdb.readPositionRemaining(-1, 0));
            assertThrows(IllegalArgumentException.class, () -> hdb.readByte(-1));
            assertThrows(IllegalArgumentException.class, () -> hdb.readInt(-1));
            assertEquals(-1, hdb.peekUnsignedByte(-1));
            assertThrows(IllegalArgumentException.class, () -> hdb.readUtf8(-1, new StringBuilder()));
            assertThrows(IllegalArgumentException.class, () -> hdb.nativeRead(-1, dest.addressForWrite(0), 1));
        } finally {
            dest.releaseLast();
            hdb.releaseLast();
        }
    }
}
