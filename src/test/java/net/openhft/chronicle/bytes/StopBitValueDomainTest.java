/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import java.nio.file.Path;
import net.openhft.chronicle.bytes.internal.BytesInternal;
import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StopBitValueDomainTest {
    @Test
    void tenContinuationBytesDoNotRequestAnEleventhByteForADouble() {
        StreamingDataInput<?> source = mock(StreamingDataInput.class);
        byte more = (byte) 0x80;
        when(source.readByte()).thenReturn(more, more, more, more, more, more, more, more, more, more)
                .thenThrow(new AssertionError("read past the double"));
        assertThrows(IORuntimeException.class, () -> BytesInternal.readStopBitDouble(source));
        verify(source, times(10)).readByte();
    }

    @Test
    void outOfRangeCharacterDoesNotAliasAnotherCharacter() {
        Bytes<?> input = Bytes.allocateElasticOnHeap();
        try {
            checkCharacterRange(input);
        } finally {
            input.releaseLast();
        }
    }

    @Test
    void mappedCharacterReadsUseTheSameConversion(@TempDir Path directory) throws Exception {
        try (MappedBytes mapped = MappedBytes.mappedBytes(directory.resolve("values").toFile(), OS.SAFE_PAGE_SIZE)) {
            checkCharacterRange(mapped);
        }
    }

    private static void checkCharacterRange(Bytes<?> input) {
        for (long value : new long[]{65536L, -32769L}) {
            input.clear().writeStopBit(value).writeInt(17);
            assertThrows(IORuntimeException.class, input::readStopBitChar);
            assertEquals(17, input.readInt());
        }
    }

    @Test
    void signedAndUnsignedCharacterRepresentationsRemainReadable() {
        Bytes<?> input = Bytes.allocateElasticOnHeap();
        try {
            for (long value : new long[]{Short.MIN_VALUE, -129, -128, -1, 0, 127, 0x7fff, 0xff80, 0xffff}) {
                input.clear().writeStopBit(value).writeStopBit((char) value).writeInt(17);
                assertEquals((char) value, input.readStopBitChar());
                assertEquals((char) value, input.readStopBitChar());
                assertEquals(17, input.readInt());
            }
        } finally {
            input.releaseLast();
        }
    }

    @Test
    void doublesRoundTripWithTheFollowingField() {
        Bytes<?> input = Bytes.allocateElasticOnHeap();
        try {
            for (double value : new double[]{0.0, -0.0, Math.PI, Double.MIN_VALUE, Double.MAX_VALUE, Double.POSITIVE_INFINITY}) {
                input.clear().writeStopBit(value);
                assertTrue(input.writePosition() <= 10);
                input.writeInt(17);
                assertEquals(Double.doubleToRawLongBits(value), Double.doubleToRawLongBits(input.readStopBitDouble()));
                assertEquals(17, input.readInt());
            }
        } finally {
            input.releaseLast();
        }
    }
}
