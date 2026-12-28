/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesStore;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.core.io.ReferenceChangeListener;
import net.openhft.chronicle.core.io.ReferenceCounted;
import net.openhft.chronicle.core.io.ReferenceOwner;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScalarReferenceBindingTest extends BytesTestCommon {
    @Test
    void bindsTheLastBooleanOfAFixedBuffer() {
        Bytes<?> bytes = Bytes.wrapForRead(new byte[]{0, (byte) 0xb1});
        try (BinaryBooleanReference reference = new BinaryBooleanReference()) {
            reference.bytesStore(bytes, 1, 1);
            assertTrue(reference.getValue());
            assertEquals(0, bytes.readPosition());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void sameStoreRebindRetainsItsReservation() {
        BytesStore<?, ?> store = BytesStore.nativeStoreWithFixedCapacity(16);
        List<String> events = new ArrayList<>();
        try (BinaryLongReference reference = new BinaryLongReference()) {
            ReferenceChangeListener listener = trace(events, "store", reference);
            store.addReferenceChangeListener(listener);
            try {
                reference.bytesStore(store, 0, Long.BYTES);
                events.clear();
                reference.bytesStore(store, 8, Long.BYTES);
                reference.setValue(42);
                assertEquals(42, store.readLong(8));
                assertTrue(events.isEmpty(), events.toString());
            } finally {
                store.removeReferenceChangeListener(listener);
            }
        } finally {
            store.releaseLast();
        }
    }

    @Test
    void reservesTheNewStoreBeforeReleasingTheOldOne() {
        BytesStore<?, ?> first = BytesStore.nativeStoreWithFixedCapacity(8);
        BytesStore<?, ?> second = BytesStore.nativeStoreWithFixedCapacity(8);
        List<String> events = new ArrayList<>();
        try (BinaryLongReference reference = new BinaryLongReference()) {
            ReferenceChangeListener oldListener = trace(events, "old", reference);
            ReferenceChangeListener newListener = trace(events, "new", reference);
            first.addReferenceChangeListener(oldListener);
            second.addReferenceChangeListener(newListener);
            try {
                reference.bytesStore(first, 0, Long.BYTES);
                events.clear();
                reference.bytesStore(second, 0, Long.BYTES);
                assertEquals(Arrays.asList("+new", "-old"), events);
                assertEquals(1, first.refCount());
                assertEquals(2, second.refCount());
            } finally {
                first.removeReferenceChangeListener(oldListener);
                second.removeReferenceChangeListener(newListener);
            }
        } finally {
            second.releaseLast();
            first.releaseLast();
        }
    }

    private static ReferenceChangeListener trace(List<String> events, String name, ReferenceOwner owner) {
        return new ReferenceChangeListener() {
            @Override
            public void onReferenceAdded(ReferenceCounted counted, ReferenceOwner actual) {
                if (actual == owner)
                    events.add("+" + name);
            }

            @Override
            public void onReferenceRemoved(ReferenceCounted counted, ReferenceOwner actual) {
                if (actual == owner)
                    events.add("-" + name);
            }
        };
    }
}
