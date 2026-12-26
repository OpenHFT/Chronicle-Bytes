/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.NativeBytesStore;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Accessing a released direct store reports {@link ClosedIllegalStateException}, as a heap store does, rather than a
 * raw {@link NullPointerException}. Release clears the receiver store's memory reference before freeing, so calls
 * through it reject a released receiver without touching its freed memory. Unfixed, {@code isEqual} and
 * {@code write8bit(long, BytesStore)} used the receiver's raw address instead and read or wrote the freed block.
 * Callers remain responsible for keeping any source store live during cross-store operations.
 */
class ReleasedNativeStoreAccessTest extends BytesTestCommon {

    private static void assertReleased(String what, Executable call) {
        assertThrows(ClosedIllegalStateException.class, call, what);
    }

    @Test
    void releasedDirectStoreAccessorsReportClosed() {
        BytesStore<?, ?> s = BytesStore.nativeStoreWithFixedCapacity(64);
        s.writeLong(0, 42L);
        s.releaseLast();

        assertReleased("readByte", () -> s.readByte(0));
        assertReleased("readShort", () -> s.readShort(0));
        assertReleased("readInt", () -> s.readInt(0));
        assertReleased("readLong", () -> s.readLong(0));
        assertReleased("readFloat", () -> s.readFloat(0));
        assertReleased("readDouble", () -> s.readDouble(0));
        assertReleased("readVolatileByte", () -> s.readVolatileByte(0));
        assertReleased("readVolatileShort", () -> s.readVolatileShort(0));
        assertReleased("readVolatileInt", () -> s.readVolatileInt(0));
        assertReleased("readVolatileLong", () -> s.readVolatileLong(0));
        assertReleased("writeByte", () -> s.writeByte(0, (byte) 1));
        assertReleased("writeShort", () -> s.writeShort(0, (short) 1));
        assertReleased("writeInt", () -> s.writeInt(0, 1));
        assertReleased("writeOrderedInt", () -> s.writeOrderedInt(0, 1));
        assertReleased("writeLong", () -> s.writeLong(0, 1L));
        assertReleased("writeOrderedLong", () -> s.writeOrderedLong(0, 1L));
        assertReleased("writeFloat", () -> s.writeFloat(0, 1f));
        assertReleased("writeDouble", () -> s.writeDouble(0, 1d));
        assertReleased("writeVolatileByte", () -> s.writeVolatileByte(0, (byte) 1));
        assertReleased("writeVolatileShort", () -> s.writeVolatileShort(0, (short) 1));
        assertReleased("writeVolatileInt", () -> s.writeVolatileInt(0, 1));
        assertReleased("writeVolatileLong", () -> s.writeVolatileLong(0, 1L));
    }

    @Test
    void releasedDirectBytesReportClosedLikeHeap() {
        for (Bytes<?> b : new Bytes<?>[]{Bytes.allocateElasticOnHeap(64), Bytes.allocateDirect(64)}) {
            b.writeLong(42L);
            b.releaseLast();
            assertReleased("readLong(0)", () -> b.readLong(0));
            assertReleased("readLong()", b::readLong);
            assertReleased("writeLong(0, 1)", () -> b.writeLong(0, 1L));
        }
    }

    /**
     * Reports every call that does not throw {@link ClosedIllegalStateException}, not only the first.
     */
    private static void assertAllReleased(String heading, Map<String, Executable> calls) {
        assertAll(heading, calls.entrySet().stream()
                .map(e -> (Executable) () -> assertReleased(e.getKey(), e.getValue())));
    }

    @Test
    void releasedDirectStoreBulkMethodsReportClosed() {
        NativeBytesStore<Void> s = NativeBytesStore.nativeStoreWithFixedCapacity(64);
        s.write8bit(0, "abcdefgh", 0, 8);
        BytesStore<?, ?> source = BytesStore.from("abcd");
        s.releaseLast();

        Map<String, Executable> calls = new LinkedHashMap<>();
        calls.put("compareAndSwapInt", () -> s.compareAndSwapInt(0, 0, 1));
        calls.put("compareAndSwapLong", () -> s.compareAndSwapLong(0, 0, 1));
        calls.put("testAndSetInt", () -> s.testAndSetInt(0, 0, 1));
        calls.put("zeroOut", () -> s.zeroOut(0, 16));
        calls.put("write(byte[])", () -> s.write(0, new byte[4], 0, 4));
        calls.put("write(heap ByteBuffer)", () -> s.write(0, ByteBuffer.allocate(4), 0, 4));
        calls.put("read(byte[])", () -> s.read(0, new byte[4], 0, 4));
        calls.put("write8bit(String)", () -> s.write8bit(0, "ab", 0, 2));
        // Offset 32 keeps the unfixed run away from the allocator header at the start of the freed block.
        calls.put("write8bit(BytesStore)", () -> s.write8bit(32, source));
        calls.put("read8bit", () -> s.read8bit(0, new char[4], 4));
        calls.put("readIncompleteLong", () -> s.readIncompleteLong(0));
        calls.put("appendUtf8", () -> s.appendUtf8(0, "x".toCharArray(), 0, 1));
        calls.put("byteCheckSum", () -> s.byteCheckSum(0, 4));
        // isEqual read the freed memory through the static MEMORY and returned true or false.
        calls.put("isEqual", () -> s.isEqual(0, 4, "abcd"));
        assertAllReleased("store", calls);
        source.releaseLast();
    }

    @Test
    void releasedDirectBytesBulkMethodsReportClosedLikeHeap() {
        String[] kinds = {"elastic heap", "fixed direct", "elastic direct"};
        Bytes<?>[] all = {Bytes.allocateElasticOnHeap(64), Bytes.allocateDirect(64), Bytes.allocateElasticDirect(64)};
        for (int k = 0; k < all.length; k++) {
            Bytes<?> b = all[k];
            b.append("abcdefgh");
            b.releaseLast();
            Map<String, Executable> calls = new LinkedHashMap<>();
            calls.put("compareAndSwapInt", () -> b.compareAndSwapInt(0, 0, 1));
            calls.put("write(byte[])", () -> b.write(0, new byte[4], 0, 4));
            calls.put("read(byte[])", () -> b.read(0, new byte[4], 0, 4));
            calls.put("byteCheckSum", () -> b.byteCheckSum(0, 4));
            calls.put("appendUtf8(char[])", () -> b.appendUtf8("x".toCharArray(), 0, 1));
            calls.put("zeroOut", () -> b.zeroOut(0, 8));
            calls.put("write8bit", () -> b.write8bit(0, "ab", 0, 2));
            calls.put("isEqual", () -> b.isEqual(0, 4, "abcd"));
            assertAllReleased(kinds[k], calls);
        }
    }
}
