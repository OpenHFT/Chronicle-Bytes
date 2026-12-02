/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParseDoubleSpecialValueTerminatorTest extends BytesTestCommon {

    private static List<Double> parseAll(boolean direct, String text) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
        try {
            bytes.append(text);
            List<Double> values = new ArrayList<>();
            while (bytes.readRemaining() > 0) {
                long start = bytes.readPosition();
                values.add(bytes.parseDouble());
                assertTrue(bytes.readPosition() > start, "parser must consume a token");
            }
            return values;
        } finally {
            bytes.releaseLast();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyTheTerminatorAfterNaNOrInfinityIsConsumed(boolean direct) {
        assertEquals(Arrays.asList(1.0, 5.0, 6.0), parseAll(direct, "1.0 5 6"));
        assertEquals(Arrays.asList(Double.NaN, 5.0, 6.0), parseAll(direct, "NaN 5 6"));
        assertEquals(Arrays.asList(Double.POSITIVE_INFINITY, 12.0, 3.0), parseAll(direct, "Infinity 12 3"));
        assertEquals(Arrays.asList(Double.NEGATIVE_INFINITY, 42.0), parseAll(direct, "-Infinity 42"));
        assertEquals(Arrays.asList(Double.POSITIVE_INFINITY, 4.0), parseAll(direct, "+Infinity 4"));
        assertEquals(Arrays.asList(Double.NaN, 7.0), parseAll(direct, "NaN  7"));
        assertEquals(Arrays.asList(Double.NaN, 5.0), parseAll(direct, "NaN,5"));
        assertEquals(Arrays.asList(Double.NaN), parseAll(direct, "NaN"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyTheTerminatorAfterNaNIsConsumedByParseFloat(boolean direct) {
        Bytes<?> bytes = direct ? Bytes.allocateElasticDirect() : Bytes.allocateElasticOnHeap();
        try {
            bytes.append("NaN 5");
            assertEquals(Float.NaN, bytes.parseFloat());
            assertEquals(5.0f, bytes.parseFloat());
        } finally {
            bytes.releaseLast();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity", "+Infinity"})
    void rejectedSpecialLongLeavesTheFollowingInteger(String special) {
        Bytes<?> bytes = Bytes.from(special + " 1234");
        try {
            assertThrows(IORuntimeException.class, bytes::parseFlexibleLong);
            assertEquals(special.length() + 1, bytes.readPosition());
            assertEquals(1234L, bytes.parseFlexibleLong());
        } finally {
            bytes.releaseLast();
        }
    }
}
