/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import java.nio.BufferUnderflowException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Length16ReadWindowTest {
    static class Quantity implements ReadBytesMarshallable {
        int value = -1;
        int calls;

        public void readMarshallable(BytesIn<?> in) {
            calls++;
            value = in.readInt();
        }
    }

    @Test
    void shortPayloadCanBeRetriedWithoutCallingTheObject() {
        Bytes<?> incoming = Bytes.allocateElasticOnHeap();
        try {
            incoming.writeByte((byte) 0).writeShort((short) 4).writeByte((byte) 0);
            incoming.readPosition(1);
            Quantity item = new Quantity();
            long limit = incoming.readLimit();
            assertThrows(BufferUnderflowException.class,
                    () -> incoming.readMarshallableLength16(Quantity.class, item));
            assertEquals(0, item.calls);
            assertEquals(1, incoming.readPosition());
            assertEquals(limit, incoming.readLimit());
            incoming.writeByte((byte) 0).writeByte((byte) 0).writeByte((byte) 0);
            incoming.writeInt(19);
            assertSame(item, incoming.readMarshallableLength16(Quantity.class, item));
            assertEquals(0, item.value);
            assertEquals(1, item.calls);
            assertEquals(19, incoming.readInt());
        } finally {
            incoming.releaseLast();
        }
    }

    interface UnregisteredQuantity extends ReadBytesMarshallable {
    }

    @Test
    void constructionFailureLeavesRecordAvailableForRetry() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeByte((byte) 1);
            bytes.writeMarshallableLength16(out -> out.writeInt(17));
            bytes.readPosition(1);
            assertThrows(IllegalArgumentException.class,
                    () -> bytes.readMarshallableLength16(UnregisteredQuantity.class, null));
            assertEquals(1, bytes.readPosition());
            assertEquals(17, bytes.readMarshallableLength16(Quantity.class, null).value);
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void incompletePrefixLeavesTheWindowUnchanged() {
        for (int count = 0; count < Short.BYTES; count++) {
            Bytes<?> bytes = Bytes.wrapForRead(new byte[count]);
            try {
                Quantity item = new Quantity();
                assertThrows(BufferUnderflowException.class,
                        () -> bytes.readMarshallableLength16(Quantity.class, item));
                assertEquals(0, bytes.readPosition());
                assertEquals(count, bytes.readLimit());
                assertEquals(0, item.calls);
                assertFalse(bytes.lenient());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void missingPrefixReadsDefaultsInLenientMode() {
        for (int count = 0; count < Short.BYTES; count++) {
            Bytes<?> bytes = Bytes.wrapForRead(new byte[count]);
            try {
                bytes.lenient(true);
                Quantity item = new Quantity();
                assertSame(item, bytes.readMarshallableLength16(Quantity.class, item));
                assertEquals(0, item.value);
                assertEquals(1, item.calls);
                assertEquals(0, bytes.readPosition());
                assertEquals(count, bytes.readLimit());
                assertTrue(bytes.lenient());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void truncatedPayloadIsRejectedInLenientMode() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeShort((short) 4).writeByte((byte) 1);
            bytes.lenient(true);
            Quantity item = new Quantity();
            assertThrows(BufferUnderflowException.class,
                    () -> bytes.readMarshallableLength16(Quantity.class, item));
            assertEquals(0, item.calls);
            assertEquals(0, bytes.readPosition());
        } finally {
            bytes.releaseLast();
        }
    }

    static class OldOrder implements BytesMarshallable {
        int id;

        @Override
        public void readMarshallable(BytesIn<?> in) {
            id = in.readInt();
        }

        @Override
        public void writeMarshallable(BytesOut<?> out) {
            out.writeInt(id);
        }
    }

    /** The same record after a nested object was added at the end. */
    static class NewOrder implements ReadBytesMarshallable {
        int id;
        Quantity added;

        @Override
        public void readMarshallable(BytesIn<?> in) {
            id = in.readInt();
            added = in.readMarshallableLength16(Quantity.class, added);
        }
    }

    @Test
    void olderShorterRecordsReadDefaultsForAnAddedNestedObject() {
        for (Bytes<?> bytes : new Bytes<?>[]{Bytes.allocateElasticOnHeap(), Bytes.allocateElasticDirect()}) {
            try {
                for (int id = 1; id <= 2; id++) {
                    OldOrder old = new OldOrder();
                    old.id = id;
                    bytes.writeMarshallableLength16(old);
                }
                for (int id = 1; id <= 2; id++) {
                    NewOrder order = bytes.readMarshallableLength16(NewOrder.class, null);
                    assertEquals(id, order.id);
                    assertEquals(0, order.added.value);
                }
                assertEquals(0, bytes.readRemaining());
                assertFalse(bytes.lenient());
            } finally {
                bytes.releaseLast();
            }
        }
    }

    @Test
    void completePayloadCreatesTheRequestedTypeAndLeavesTheNextRecord() {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeMarshallableLength16(out -> out.writeInt(23));
            bytes.writeMarshallableLength16(out -> out.writeInt(50));
            assertEquals(23, bytes.readMarshallableLength16(Quantity.class, null).value);
            assertEquals(50, bytes.readMarshallableLength16(Quantity.class, null).value);
            assertEquals(0, bytes.readRemaining());
        } finally {
            bytes.releaseLast();
        }
    }
}
