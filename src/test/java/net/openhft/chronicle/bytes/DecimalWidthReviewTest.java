/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DecimalWidthReviewTest {
    @Test
    void widerFractionReplacesPreviousWholeField() {
        byte[] data = "X999.99Y".getBytes(StandardCharsets.US_ASCII);
        Bytes<byte[]> bytes = Bytes.wrapForWrite(data);
        try {
            bytes.append(1L, 0.05, 2, 6);
            assertEquals(0, bytes.writePosition());
            assertEquals("X000.05Y", new String(data, StandardCharsets.US_ASCII));
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void widerZeroAndNegativeFractionReplacePreviousWholeField() {
        byte[] zeroData = "X999.99Y".getBytes(StandardCharsets.US_ASCII);
        Bytes<byte[]> zeroBytes = Bytes.wrapForWrite(zeroData);
        try {
            zeroBytes.append(1L, 0.0, 2, 6);
            assertEquals(0, zeroBytes.writePosition());
            assertEquals("X000.00Y", new String(zeroData, StandardCharsets.US_ASCII));
        } finally {
            zeroBytes.releaseLast();
        }

        byte[] negativeData = "X999.99Y".getBytes(StandardCharsets.US_ASCII);
        Bytes<byte[]> negativeBytes = Bytes.wrapForWrite(negativeData);
        try {
            negativeBytes.append(1L, -0.05, 2, 6);
            assertEquals(0, negativeBytes.writePosition());
            assertEquals("X-00.05Y", new String(negativeData, StandardCharsets.US_ASCII));
        } finally {
            negativeBytes.releaseLast();
        }
    }

    @Test
    void widerWholeReplacesPreviousWholeField() {
        byte[] data = "X999.99Y".getBytes(StandardCharsets.US_ASCII);
        Bytes<byte[]> bytes = Bytes.wrapForWrite(data);
        try {
            bytes.append(1L, 1.25, 2, 6);
            assertEquals("X001.25Y", new String(data, StandardCharsets.US_ASCII));
        } finally {
            bytes.releaseLast();
        }
    }
}
