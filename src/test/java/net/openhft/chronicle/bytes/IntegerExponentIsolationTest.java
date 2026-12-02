/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IntegerExponentIsolationTest {
    @Test
    void integerOverflowDoesNotChangeTheFloatingExponentException() {
        Bytes<?> bytes = Bytes.from("1e99999999999999999999,17");
        try {
            assertEquals(Double.POSITIVE_INFINITY, bytes.parseDouble());
            assertEquals(17, bytes.parseLong());
            bytes.readPosition(0);
            assertThrows(IORuntimeException.class, bytes::parseFlexibleLong);
            assertEquals(17, bytes.parseLong());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void ordinarySignedExponentsAndTheirFollowingFieldsRemainReadable() {
        Bytes<?> bytes = Bytes.from("100e-2,100e+2,17");
        try {
            assertEquals(1.0, bytes.parseDouble());
            assertEquals(10000, bytes.parseFlexibleLong());
            assertEquals(17, bytes.parseLong());
        } finally {
            bytes.releaseLast();
        }
    }
}
