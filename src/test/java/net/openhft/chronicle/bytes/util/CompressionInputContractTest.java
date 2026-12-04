/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.util;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.jupiter.api.Test;

import java.nio.BufferOverflowException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CompressionInputContractTest extends BytesTestCommon {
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

    private static void copy(boolean compress, Bytes<?> source, Bytes<?> destination) {
        if (compress)
            Compression.compress("binary", source, destination);
        else
            Compression.uncompress("binary", source, destination);
    }
}
