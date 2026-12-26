/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextArrayUsedCountTest {
    @ParameterizedTest(name = "longWidth={0}")
    @ValueSource(booleans = {false, true})
    void increasingUsedCountPreservesFirstElement(boolean longWidth) {
        Bytes<?> bytes = Bytes.allocateDirect(256);
        try (AbstractReference array = longWidth ? new TextLongArrayReference() : new TextIntArrayReference()) {
            bytes.writeSkip(2); // Align the four-byte lock at array offset 10.
            long offset = bytes.writePosition();
            if (longWidth) {
                TextLongArrayReference.write(bytes, 3);
                TextLongArrayReference longs = (TextLongArrayReference) array;
                longs.bytesStore(bytes, offset, bytes.writePosition() - offset);
                longs.setValueAt(0, 1L << 40);
                longs.setMaxUsed(2);
                assertEquals(2, longs.getUsed());
                assertEquals(1L << 40, longs.getValueAt(0));
                longs.setMaxUsed(1);
                assertEquals(2, longs.getUsed());
            } else {
                TextIntArrayReference.write(bytes, 3);
                TextIntArrayReference ints = (TextIntArrayReference) array;
                ints.bytesStore(bytes, offset, bytes.writePosition() - offset);
                ints.setValueAt(0, 42);
                ints.setMaxUsed(2);
                assertEquals(2, ints.getUsed());
                assertEquals(42, ints.getValueAt(0));
                ints.setMaxUsed(1);
                assertEquals(2, ints.getUsed());
            }
        } finally {
            bytes.releaseLast();
        }
    }
}
