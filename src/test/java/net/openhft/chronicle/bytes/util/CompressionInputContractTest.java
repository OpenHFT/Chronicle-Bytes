/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.util;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.BufferOverflowException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CompressionInputContractTest extends BytesTestCommon {
    @Test
    void gzipHeaderFailureReportsIoRuntimeExceptionWithIoCause() {
        for (byte[] input : new byte[][]{new byte[0], {1, 2, 3}}) {
            IORuntimeException arrayFailure = assertThrows(IORuntimeException.class,
                    () -> Compressions.GZIP.uncompress(input));
            assertTrue(arrayFailure.getCause() instanceof IOException);

            Bytes<?> source = Bytes.wrapForRead(input);
            Bytes<?> destination = Bytes.allocateElasticOnHeap();
            try {
                IORuntimeException streamFailure = assertThrows(IORuntimeException.class,
                        () -> Compressions.GZIP.uncompress(source, destination));
                assertTrue(streamFailure.getCause() instanceof IOException);
            } finally {
                source.releaseLast();
                destination.releaseLast();
            }
        }
        byte[] good = {1, 2, 3};
        assertArrayEquals(good, Compressions.GZIP.uncompress(Compressions.GZIP.compress(good)));
    }

    @Test
    void shortBinaryDestinationRetainsBothCursorsAndEveryByte() {
        for (boolean compress : new boolean[]{false, true}) {
            byte[] storage = {11, 12, 13, 14};
            Bytes<?> destination = Bytes.wrapForWrite(storage);
            Bytes<?> source = Bytes.from("abcdef");
            try {
                destination.writePosition(1);
                source.readPosition(2);
                assertThrows(BufferOverflowException.class, () -> copy(compress, source, destination));
                assertEquals(1, destination.writePosition());
                assertEquals(2, source.readPosition());
                assertArrayEquals(new byte[]{11, 12, 13, 14}, storage);
            } finally {
                destination.releaseLast();
                source.releaseLast();
            }
        }
    }

    @Test
    void exactFitBinaryDestinationSucceedsWithoutOverflow() {
        for (boolean compress : new boolean[]{false, true}) {
            byte[] storage = {11, 12, 13, 14, 15};
            Bytes<?> destination = Bytes.wrapForWrite(storage);
            Bytes<?> source = Bytes.from("abcdef");
            try {
                destination.writePosition(1);
                source.readPosition(2);
                assertEquals(source.readRemaining(), destination.writeRemaining());
                copy(compress, source, destination);
                assertEquals(5, destination.writePosition());
                assertArrayEquals(new byte[]{11, 'c', 'd', 'e', 'f'}, storage);
            } finally {
                destination.releaseLast();
                source.releaseLast();
            }
        }
    }

    @Test
    void binaryCopyGrowsFromTheCurrentWritePosition() {
        byte[] data = new byte[2048];
        Arrays.fill(data, (byte) 'x');
        Bytes<?> source = Bytes.wrapForRead(data);
        Bytes<?> destination = Bytes.allocateElasticOnHeap(16);
        try {
            destination.append("prefix");
            source.readPosition(1);
            Compressions.Binary.compress(source, destination);
            assertEquals(2053, destination.writePosition());
            assertEquals('p', destination.readUnsignedByte(0));
            assertEquals('x', destination.readUnsignedByte(2052));
        } finally {
            destination.releaseLast();
            source.releaseLast();
        }
    }

    @Test
    void emptyNameFollowsTheThreeOverloads() {
        byte[] storage = {11, 12, 13, 14};
        Bytes<?> source = Bytes.from("abcd");
        Bytes<?> destination = Bytes.wrapForWrite(storage);
        try {
            source.readPosition(1);
            destination.writePosition(1);
            assertThrows(IllegalArgumentException.class, () -> Compression.compress("", source, destination));
            assertEquals(1, source.readPosition());
            assertEquals(1, destination.writePosition());
            assertArrayEquals(new byte[]{11, 12, 13, 14}, storage);

            assertThrows(IllegalArgumentException.class, () -> Compression.uncompress("", source, destination));
            assertEquals(1, source.readPosition());
            assertEquals(1, destination.writePosition());
            assertArrayEquals(new byte[]{11, 12, 13, 14}, storage);

            assertNull(Compression.uncompress("", source, data -> fail("unknown tag consumed its value")));
            assertEquals(1, source.readPosition());
        } finally {
            source.releaseLast();
            destination.releaseLast();
        }
    }

    private static void copy(boolean compress, Bytes<?> source, Bytes<?> destination) {
        if (compress)
            Compression.compress("binary", source, destination);
        else
            Compression.uncompress("binary", source, destination);
    }
}
