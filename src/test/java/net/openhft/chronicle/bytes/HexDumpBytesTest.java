/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.OS;
import org.junit.Test;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.BufferUnderflowException;
import java.util.Arrays;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeFalse;

public class HexDumpBytesTest extends BytesTestCommon {

    @Test
    public void negativeRandomWritesDoNotResizeOrMutate() {
        // Fixed capacity makes the negative control safe even before validation is fixed.
        final long sentinel = 0x1122334455667788L;
        for (boolean elastic : new boolean[]{false, true}) {
            HexDumpBytes bytes = elastic ? new HexDumpBytes() : new HexDumpBytes(Bytes.allocateDirect(32));
            try {
                bytes.writeLong(sentinel);
                final long capacity = bytes.capacity();
                // toHexString() finalises the current dump line and advances the upper position bits.
                final String dump = bytes.toHexString();
                final long position = bytes.writePosition();
                long[] offsets = elastic ? new long[]{-1L, -1024L, Long.MIN_VALUE} : new long[]{-1L};
                for (long offset : offsets) {
                    for (Consumer<HexDumpBytes> write : Arrays.<Consumer<HexDumpBytes>>asList(
                            b -> b.writeByte(offset, (byte) 1),
                            b -> b.writeShort(offset, (short) 1),
                            b -> b.writeInt24(offset, 1),
                            b -> b.writeInt(offset, 1),
                            b -> b.writeOrderedInt(offset, 1),
                            b -> b.writeLong(offset, 1),
                            b -> b.writeOrderedLong(offset, 1),
                            b -> b.writeFloat(offset, 1),
                            b -> b.writeDouble(offset, 1))) {
                        assertThrows(IllegalArgumentException.class, () -> write.accept(bytes));
                        if (elastic)
                            assertEquals(capacity, bytes.capacity());
                        assertEquals(position, bytes.writePosition());
                        assertEquals(sentinel, bytes.readLong(0));
                        assertEquals(dump, bytes.toHexString());
                    }
                }
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    public void offsetFormat() {
        doTest(new HexDumpBytes());
    }

    private static void doTest(HexDumpBytes bytes) {
        bytes.numberWrap(8)
        .offsetFormat((o, b) -> b.appendBase16(o, 4));
        bytes.writeHexDumpDescription("hi").write(new byte[18]);
        bytes.adjustHexDumpIndentation(1);
        bytes.writeHexDumpDescription("nest").write(new byte[18]);
        assertEquals("" +
                "0000 00 00 00 00 00 00 00 00 # hi\n" +
                "0008 00 00 00 00 00 00 00 00\n" +
                "0010 00 00\n" +
                "0012    00 00 00 00 00 00 00 00 # nest\n" +
                "001a    00 00 00 00 00 00 00 00\n" +
                "0022    00 00\n", bytes.toHexString());
        bytes.releaseLast();
    }

    @Test
    public void memoryMapped() throws FileNotFoundException {
        assumeFalse(Jvm.maxDirectMemory() == 0);

        File file = new File(OS.getTarget(), "HexDumpBytesTest-" + System.nanoTime() + ".dat");
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (MappedBytes mappedBytes = MappedBytes.mappedBytes(file, 64 * 1024)) {
            doTest(new HexDumpBytes(mappedBytes));
        } finally {
            if (!file.delete()) {
                file.deleteOnExit();
            }
        }
    }

    @Test
    public void negativeCasAndCursorOperationsRejectBeforeMasking() {
        HexDumpBytes hex = new HexDumpBytes();
        try {
            hex.writeInt(0, 0x12345678);
            hex.writeLong(8, 0x1122334455667788L);
            assertThrows(IllegalArgumentException.class, () -> hex.compareAndSwapInt(-1L, 0, 1));
            assertThrows(IllegalArgumentException.class, () -> hex.testAndSetInt(-1L, 0, 1));
            assertThrows(IllegalArgumentException.class, () -> hex.compareAndSwapLong(-1L, 0L, 1L));
            assertThrows(IllegalArgumentException.class, () -> hex.zeroOut(-1L, 4L));
            assertThrows(IllegalArgumentException.class, () -> hex.zeroOut(0L, -1L));
            assertThrows(BufferUnderflowException.class, () -> hex.readPosition(-1L));
            assertThrows(BufferUnderflowException.class, () -> hex.readLimit(-1L));
            assertThrows(IllegalArgumentException.class, () -> hex.lengthWritten(-1L));
        } finally {
            hex.releaseLast();
        }
    }
}
