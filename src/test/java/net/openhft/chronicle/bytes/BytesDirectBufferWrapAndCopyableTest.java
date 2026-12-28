/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.io.IOTools;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class BytesDirectBufferWrapAndCopyableTest extends BytesTestCommon {

    public static final class SampleCopyable {
        public long a;
        public int b;
    }

    private static ByteBuffer filledDirect(int size) {
        ByteBuffer buf = ByteBuffer.allocateDirect(size);
        for (int i = 0; i < size; i++) {
            buf.put(i, (byte) i);
        }
        return buf;
    }

    @Test
    public void wrapPositionedSlicedAndReadOnlyDirectBuffersResolvesBaseAddress() {
        // 1. Positioned root direct ByteBuffer (owner can be released cleanly)
        ByteBuffer positionedBuf = filledDirect(64);
        positionedBuf.position(7);
        BytesStore<?, ByteBuffer> positioned = BytesStore.wrap(positionedBuf);
        try {
            assertEquals(0, positionedBuf.get(0));
            assertEquals(0, positioned.readByte(0));
            assertEquals(7, positioned.readByte(7));
            assertEquals(7, positionedBuf.position());
        } finally {
            positioned.releaseLast();
        }

        // 2. Sliced direct ByteBuffer at slice.position(0) and slice.position(5)
        //    (JDK Unsafe.invokeCleaner rejects slices/duplicates, so release the backing owner, not the slice)
        ByteBuffer sliceParent = filledDirect(64);
        sliceParent.position(10).limit(30);
        ByteBuffer slice = sliceParent.slice();
        slice.position(5);
        BytesStore<?, ByteBuffer> sliced = BytesStore.wrap(slice);
        IOTools.unmonitor(sliced);
        assertEquals(10, slice.get(0));
        assertEquals(10, sliced.readByte(0));
        assertEquals(15, sliced.readByte(5));
        assertEquals(5, slice.position());

        // 3. Positioned read-only direct ByteBuffer
        ByteBuffer roParent = filledDirect(64);
        roParent.position(7);
        ByteBuffer readOnly = roParent.asReadOnlyBuffer();
        BytesStore<?, ByteBuffer> readOnlyStore = BytesStore.wrap(readOnly);
        IOTools.unmonitor(readOnlyStore);
        assertEquals(0, readOnlyStore.readByte(0));
        assertEquals(7, readOnlyStore.readByte(7));
        assertEquals(7, readOnly.position());
    }

    @Test
    public void isTriviallyCopyableNeverThrowsAndMatchesRangeContract() {
        boolean copyable = BytesUtil.isTriviallyCopyable(SampleCopyable.class);
        int[] range = BytesUtil.triviallyCopyableRange(SampleCopyable.class);
        assertNotNull(range);
        if (copyable) {
            assertEquals(2, range.length);
        } else {
            assertEquals(0, range.length);
        }
    }

    @Test
    public void triviallyCopyableFallbackWarningEmitsExactlyOnce() {
        BytesUtil.resetTriviallyCopyableFallbackWarningForTest();
        AtomicInteger warnCount = new AtomicInteger();
        Jvm.setExceptionHandlers(null, (c, msg, t) -> warnCount.incrementAndGet(), null);
        try {
            UnsupportedOperationException denied = new UnsupportedOperationException("Unsafe denied");
            BytesUtil.warnTriviallyCopyableFallbackOnce(SampleCopyable.class, denied);
            BytesUtil.warnTriviallyCopyableFallbackOnce(SampleCopyable.class, denied);
            BytesUtil.warnTriviallyCopyableFallbackOnce(String.class, denied);
            assertEquals(1, warnCount.get());
        } finally {
            Jvm.resetExceptionHandlers();
            BytesUtil.resetTriviallyCopyableFallbackWarningForTest();
        }
    }
}
