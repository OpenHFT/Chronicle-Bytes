/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.Test;

import java.nio.BufferOverflowException;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class BytesCursorAndStoreLimitOverflowTest extends BytesTestCommon {

    @Test
    public void writePositionRemainingRejectsOverflowingLimit() {
        Bytes<byte[]> bytes = Bytes.allocateElasticOnHeap(64);
        try {
            bytes.writePositionRemaining(Long.MAX_VALUE - 4L, 16L);
            fail("Expected BufferOverflowException for overflowing position + length");
        } catch (BufferOverflowException expected) {
            // expected
        }
    }

    @Test
    public void vanillaBytesStoreRejectsOverflowWithoutReplacingStore() {
        BytesStore<?, ?> initial = BytesStore.wrap(new byte[32]);
        BytesStore<?, ?> next = BytesStore.wrap(new byte[32]);
        VanillaBytes<byte[]> bytes = new VanillaBytes<>(initial);
        try {
            bytes.bytesStore(next, Long.MAX_VALUE - 4L, 16L);
            fail("Expected ArithmeticException for overflowing offset + length");
        } catch (ArithmeticException expected) {
            assertSame(initial, bytes.bytesStore());
        }
    }

    @Test
    public void nativeBytesStoreRejectsOverflowWithoutReplacingStore() {
        BytesStore<?, ?> initial = BytesStore.wrap(new byte[32]);
        BytesStore<?, ?> next = BytesStore.wrap(new byte[32]);
        NativeBytes<byte[]> bytes = new NativeBytes<>(initial);
        try {
            bytes.bytesStore(next, Long.MAX_VALUE - 4L, 16L);
            fail("Expected ArithmeticException for overflowing offset + length");
        } catch (ArithmeticException expected) {
            assertSame(initial, bytes.bytesStore());
        } finally {
            bytes.releaseLast();
        }
    }
}
