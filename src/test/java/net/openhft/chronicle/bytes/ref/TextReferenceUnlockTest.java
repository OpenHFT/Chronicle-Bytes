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

    @Test
    void secondThreadReacquiresIntAndLongReferenceLocksAfterReadFailure() throws Exception {
        Bytes<?> intBytes = Bytes.allocateDirect(128);
        Bytes<?> longBytes = Bytes.allocateDirect(128);
        IllegalStateException intFailure = new IllegalStateException("int read failed");
        IllegalStateException longFailure = new IllegalStateException("long read failed");
        try (TextIntReference intRef = new TextIntReference();
             TextLongReference longRef = new TextLongReference()) {
            TextIntReference.write(intBytes, 7);
            TextLongReference.write(longBytes, 7);
            intRef.bytesStore(failingFirstRead(intBytes, intFailure), 0, intRef.maxSize());
            longRef.bytesStore(failingFirstRead(longBytes, longFailure), 0, longRef.maxSize());

            assertSame(intFailure, assertThrows(IllegalStateException.class, intRef::getValue));
            assertSame(longFailure, assertThrows(IllegalStateException.class, longRef::getValue));

            java.util.concurrent.atomic.AtomicReference<Throwable> workerError = new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicInteger intAfter = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicLong longAfter = new java.util.concurrent.atomic.AtomicLong();
            Thread second = new Thread(() -> {
                try {
                    assertEquals(12, intRef.addAtomicValue(5));
                    intAfter.set(intRef.getValue());
                    assertEquals(12L, longRef.addAtomicValue(5L));
                    longAfter.set(longRef.getValue());
                } catch (Throwable t) {
                    workerError.set(t);
                }
            }, "text-ref-second-thread");
            second.start();
            second.join(5_000L);
            if (second.isAlive()) {
                second.interrupt();
                throw new AssertionError("Second thread deadlocked waiting for released Text*Reference spinlock");
            }
            if (workerError.get() != null)
                throw new AssertionError("Second thread failed after lock release", workerError.get());
            assertEquals(12, intAfter.get());
            assertEquals(12L, longAfter.get());
            assertEquals(1L, intBytes.refCount());
            assertEquals(1L, longBytes.refCount());
        } finally {
            longBytes.releaseLast();
            intBytes.releaseLast();
        }
    }
}
