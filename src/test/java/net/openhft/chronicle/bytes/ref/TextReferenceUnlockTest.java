/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class TextReferenceUnlockTest extends BytesTestCommon {
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BytesStore<?, ?> failingFirstRead(Bytes<?> bytes, RuntimeException failure) {
        BytesStore delegate = bytes.bytesStore();
        BytesStore store = mock(BytesStore.class, delegatesTo(delegate));
        doReturn(store).when(store).bytesStore();
        doThrow(failure).doAnswer(call -> delegate.parseLong(call.getArgument(0, Long.class)))
                .when(store).parseLong(anyLong());
        return store;
    }

    @Test
    void intReferenceReleasesTheLockAfterAReadFailure() {
        Bytes<?> bytes = Bytes.allocateDirect(128);
        IllegalStateException failure = new IllegalStateException("read failed");
        try (TextIntReference ref = new TextIntReference()) {
            TextIntReference.write(bytes, 7);
            String before = bytes.toString();
            ref.bytesStore(failingFirstRead(bytes, failure), 0, ref.maxSize());
            assertSame(failure, assertThrows(IllegalStateException.class, ref::getValue));
            assertEquals(before, bytes.toString());
            assertEquals(7, ref.getValue());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void longReferenceReleasesTheLockAfterAReadFailure() {
        Bytes<?> bytes = Bytes.allocateDirect(128);
        IllegalStateException failure = new IllegalStateException("read failed");
        try (TextLongReference ref = new TextLongReference()) {
            TextLongReference.write(bytes, 7);
            String before = bytes.toString();
            ref.bytesStore(failingFirstRead(bytes, failure), 0, ref.maxSize());
            assertSame(failure, assertThrows(IllegalStateException.class, ref::getValue));
            assertEquals(before, bytes.toString());
            assertEquals(7, ref.getValue());
        } finally {
            bytes.releaseLast();
        }
    }
}
