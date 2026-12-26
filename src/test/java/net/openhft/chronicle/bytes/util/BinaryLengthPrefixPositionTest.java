/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.util;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.HexDumpBytes;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BinaryLengthPrefixPositionTest {
    @Test
    void plainPositionsKeepTheirFullWidthBeforeUpdatingThePrefix() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            long prefix = BinaryLengthLength.LENGTH_32BIT.initialise(bytes);
            BinaryLengthLength.LENGTH_32BIT.writeLength(bytes, prefix, prefix + 4L + Integer.MAX_VALUE);
            assertEquals(Integer.MAX_VALUE, bytes.readInt(prefix));
            assertThrows(IllegalStateException.class,
                    () -> BinaryLengthLength.LENGTH_32BIT.writeLength(bytes, prefix, prefix + 4 + (1L << 32)));
            assertEquals(Integer.MAX_VALUE, bytes.readInt(prefix));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void dumpAndHeapWritersRecordTheSameLengthAndFollowingByte() {
        for (BinaryLengthLength kind : BinaryLengthLength.values()) {
            checkPrefix(kind, Bytes.allocateElasticOnHeap());
            checkPrefix(kind, new HexDumpBytes());
        }
    }

    private static void checkPrefix(BinaryLengthLength kind, Bytes<?> bytes) {
        try {
            long start = kind.initialise(bytes);
            bytes.write(new byte[]{11, 22, 33});
            long end = bytes.writePosition();
            bytes.writeByte((byte) 44);
            kind.writeLength(bytes, start, end);
            assertEquals(kind.code(), bytes.readUnsignedByte());
            switch (kind) {
                case LENGTH_8BIT: assertEquals(3, bytes.readUnsignedByte()); break;
                case LENGTH_16BIT: assertEquals(3, bytes.readUnsignedShort()); break;
                case LENGTH_32BIT: assertEquals(3, bytes.readInt()); break;
            }
            assertEquals(11, bytes.readUnsignedByte());
            assertEquals(22, bytes.readUnsignedByte());
            assertEquals(33, bytes.readUnsignedByte());
            assertEquals(44, bytes.readUnsignedByte());
        } finally {
            bytes.releaseLast();
        }
    }
}
