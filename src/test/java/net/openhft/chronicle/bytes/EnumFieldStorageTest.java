/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnumFieldStorageTest {
    enum Status {
        NEW,
        PENDING { @Override public String toString() { return "NEW"; } },
        DONE { @Override public String toString() { return "Completed order"; } }
    }

    static class Order implements BytesMarshallable {
        Status status;
        int quantity;
    }

    @Test
    void aDisplayAliasCannotSerializeAnotherConstant() {
        check(Status.PENDING);
    }

    @Test
    void descriptiveTextIsSeparateFromTheStoredName() {
        check(Status.DONE);
    }

    @Test
    void ordinaryNamesAndNullStillRoundTrip() {
        check(Status.NEW);
        check(null);
    }

    private static void check(Status status) {
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            Order sent = new Order();
            sent.status = status;
            sent.quantity = 37;
            sent.writeMarshallable(bytes);
            assertEquals(status == null ? null : status.name(), bytes.readUtf8());
            assertEquals(37, bytes.readInt());
            bytes.readPosition(0);
            Order read = new Order();
            read.status = Status.PENDING;
            read.readMarshallable(bytes);
            assertEquals(status, read.status);
            assertEquals(37, read.quantity);
            assertEquals(0L, bytes.readRemaining());
        } finally {
            bytes.releaseLast();
        }
    }
}
