/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.Test;

import java.io.File;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.file.Files;

import static org.junit.Assert.fail;

public class BytesSliceAndMoveOverflowTest extends BytesTestCommon {

    @Test
    public void moveRejectsOverflowingDestinationEnd() {
        Bytes<byte[]> heap = Bytes.allocateElasticOnHeap(32);
        try {
            heap.move(0L, Long.MAX_VALUE - 4L, 16L);
            fail("Expected ArithmeticException for overflowing heap move");
        } catch (ArithmeticException expected) {
            // expected
        } finally {
            heap.releaseLast();
        }

        Bytes<Void> unchecked = Bytes.allocateDirect(32).unchecked(true);
        try {
            unchecked.move(0L, Long.MAX_VALUE - 4L, 16L);
            fail("Expected ArithmeticException for overflowing unchecked direct move");
        } catch (ArithmeticException expected) {
            // expected
        } finally {
            unchecked.releaseLast();
        }
    }

    @Test
    public void readCheckOffsetRejectsOverflowingRange() {
        Bytes<byte[]> bytes = Bytes.allocateElasticOnHeap(32);
        try {
            bytes.readLong(Long.MAX_VALUE - 2L);
            fail("Expected BufferUnderflowException for overflowing read offset + adding");
        } catch (BufferUnderflowException expected) {
            // expected
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    public void writeRejectsOverflowingArraySliceOnAllImplementations() throws Exception {
        byte[] src = new byte[8];
        Bytes<byte[]> heap = Bytes.allocateElasticOnHeap(32);
        try {
            heap.write(src, 4, Integer.MAX_VALUE);
            fail("Expected BufferOverflowException for overflowing heap slice");
        } catch (BufferOverflowException expected) {
            // expected
        } finally {
            heap.releaseLast();
        }

        Bytes<Void> unchecked = Bytes.allocateDirect(32).unchecked(true);
        try {
            unchecked.write(src, 4, Integer.MAX_VALUE);
            fail("Expected ArrayIndexOutOfBoundsException for overflowing unchecked slice");
        } catch (ArrayIndexOutOfBoundsException expected) {
            // expected
        } finally {
            unchecked.releaseLast();
        }

        File file = Files.createTempFile("bytes-slice-overflow", ".tmp").toFile();
        file.deleteOnExit();
        MappedBytes chunked = MappedBytes.mappedBytes(file, 4096);
        try {
            chunked.write(0L, src, 4, Integer.MAX_VALUE);
            fail("Expected ArrayIndexOutOfBoundsException for overflowing chunked mapped slice");
        } catch (ArrayIndexOutOfBoundsException expected) {
            // expected
        } finally {
            chunked.releaseLast();
        }

        MappedBytes single = MappedBytes.singleMappedBytes(file, 4096);
        try {
            single.write(0L, src, 4, Integer.MAX_VALUE);
            fail("Expected ArrayIndexOutOfBoundsException for overflowing single mapped slice");
        } catch (ArrayIndexOutOfBoundsException expected) {
            // expected
        } finally {
            single.releaseLast();
        }
    }

    @Test
    public void vanillaBytesWriteCharSequenceRejectsOverflowingSlice() {
        VanillaBytes<byte[]> bytes = new VanillaBytes<>(BytesStore.wrap(new byte[32]));
        try {
            bytes.write(0L, "abcd", 2, Integer.MAX_VALUE);
            fail("Expected IllegalArgumentException for overflowing CharSequence slice");
        } catch (IllegalArgumentException expected) {
            // expected
        } finally {
            bytes.releaseLast();
        }
    }
}
