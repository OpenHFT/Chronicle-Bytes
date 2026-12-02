/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import org.junit.jupiter.api.Test;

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
}
