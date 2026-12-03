/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.core.values.IntArrayValues;
import net.openhft.chronicle.core.values.LongArrayValues;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ArrayReferenceResetTest {
    @Test
    void binaryIntResetReturnsTheReservation() {
        exercise(new BinaryIntArrayReference(), b -> BinaryIntArrayReference.write(b, 2));
    }

    @Test
    void binaryLongResetReturnsTheReservation() {
        exercise(new BinaryLongArrayReference(), b -> BinaryLongArrayReference.write(b, 2));
    }

    @Test
    void textIntResetReturnsTheReservation() {
        exercise(new TextIntArrayReference(), b -> TextIntArrayReference.write(b, 2));
    }

    @Test
    void textLongResetReturnsTheReservation() {
        exercise(new TextLongArrayReference(), b -> TextLongArrayReference.write(b, 2));
    }

    private static void reset(AbstractReference reference) {
        if (reference instanceof IntArrayValues)
            ((IntArrayValues) reference).reset();
        else
            ((LongArrayValues) reference).reset();
    }

    private static void exercise(AbstractReference reference, Consumer<Bytes<?>> initialise) {
        Bytes<?> first = Bytes.allocateElasticDirect(256);
        Bytes<?> second = Bytes.allocateElasticDirect(256);
        BytesStore<?, ?> original = first.bytesStore();
        BytesStore<?, ?> next = second.bytesStore();
        int firstCount = original.refCount();
        int nextCount = next.refCount();
        try {
            initialise.accept(first);
            initialise.accept(second);
            reset(reference);
            reference.bytesStore(first, 0, first.writePosition());
            assertEquals(firstCount + 1, original.refCount());
            reset(reference);
            assertNull(reference.bytesStore());
            assertEquals(firstCount, original.refCount());
            reset(reference);
            assertEquals(firstCount, original.refCount());
            reference.bytesStore(second, 0, second.writePosition());
            assertSame(next, reference.bytesStore());
            assertEquals(nextCount + 1, next.refCount());
            reference.close();
            assertEquals(nextCount, next.refCount());
        } finally {
            reference.close();
            // Also release the reservation left by versions that forgot it during reset.
            if (original.refCount() == firstCount + 1)
                original.release(reference);
            first.releaseLast();
            second.releaseLast();
        }
    }
}
