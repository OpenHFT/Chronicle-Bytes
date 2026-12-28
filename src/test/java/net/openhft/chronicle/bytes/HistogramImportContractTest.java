/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.util.Histogram;
import org.junit.jupiter.api.Test;

import java.nio.BufferUnderflowException;

import static org.junit.jupiter.api.Assertions.*;

class HistogramImportContractTest {
    private static final int SENTINEL = 0x12345678;

    private static void writeLegacy(Bytes<?> bytes, Histogram source, int declaredPowers, int length) {
        bytes.writeStopBit(declaredPowers);
        bytes.writeStopBit(source.fractionBits());
        bytes.writeStopBit(source.overRange());
        bytes.writeStopBit(source.totalCount());
        bytes.writeStopBit(source.floor());
        bytes.writeStopBit(length);
        for (int n = 0; n < length; n++)
            bytes.writeStopBit(source.sampleCount()[n]);
        bytes.writeInt(SENTINEL);
    }

    @Test
    void zeroRangeAndPopulatedLegacyTailBothRoundTrip() {
        Histogram recorded = new Histogram(0, 2);
        recorded.sample(144);
        Histogram withTail = new Histogram(16, 2);
        withTail.sample(144);
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            for (Histogram source : new Histogram[]{recorded, withTail}) {
                bytes.clear();
                writeLegacy(bytes, source, 0, source.sampleCount().length);
                Histogram copy = new Histogram(32, 2);
                bytes.readHistogram(copy);
                assertEquals(SENTINEL, bytes.readInt());
                assertArrayEquals(source.sampleCount(), copy.sampleCount());
                assertEquals(source.overRange(), copy.overRange());
                assertEquals(source.max(), copy.max());
                copy.sample(144);
                bytes.clear();
                bytes.writeHistogram(copy);
                bytes.writeInt(SENTINEL);
                Histogram again = new Histogram(1, 0);
                bytes.readHistogram(again);
                assertArrayEquals(copy.sampleCount(), again.sampleCount());
                assertEquals(2, again.totalCount());
                assertEquals(source == recorded ? 2 : 0, again.overRange());
                assertEquals(source.max(), again.max());
                assertEquals(SENTINEL, bytes.readInt());
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void legacyHighBucketsSurviveReuseNewSamplesAndRewrite() {
        Histogram recorded = new Histogram(16, 2);
        recorded.sample(1.625);
        recorded.sample(144);
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            for (int initial : new int[]{2, 16, 32}) {
                Histogram h = new Histogram(initial, 2);
                h.sample(4);
                bytes.clear();
                writeLegacy(bytes, recorded, 2, 64);
                bytes.readHistogram(h);
                assertEquals(SENTINEL, bytes.readInt());
                assertEquals(144.0, h.max());
                assertArrayEquals(recorded.sampleCount(), h.sampleCount());
                assertEquals(recorded.floor(), h.floor());
                assertEquals(16, h.powersOf2());
                int bucket = h.sample(320);
                int[] expected = recorded.sampleCount().clone();
                expected[bucket]++;
                assertArrayEquals(expected, h.sampleCount());
                bytes.clear();
                bytes.writeHistogram(h);
                bytes.writeInt(SENTINEL);
                Histogram copy = new Histogram(1, 0);
                bytes.readHistogram(copy);
                assertEquals(h.max(), copy.max());
                assertEquals(3, copy.totalCount());
                assertEquals(0, copy.overRange());
                assertArrayEquals(expected, copy.sampleCount());
                assertEquals(SENTINEL, bytes.readInt());
            }
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void partialFinalPowerRetainsExactSamplingBoundary() {
        Histogram legacy = new Histogram(3, 2);
        legacy.sample(5.0);
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            writeLegacy(bytes, legacy, 2, 10);
            Histogram h = new Histogram(16, 2);
            bytes.readHistogram(h);
            assertEquals(10, h.sampleCount().length);
            assertEquals(SENTINEL, bytes.readInt());
            h.sample(5.0);
            h.sample(6.0);
            assertEquals(2, h.sampleCount()[9]);
            assertEquals(1, h.overRange());
            assertEquals(3, h.totalCount());
            bytes.clear();
            bytes.writeHistogram(h);
            bytes.writeInt(SENTINEL);
            assertEquals(3, bytes.readStopBit());
            bytes.readPosition(0);
            Histogram copy = new Histogram(1, 0);
            bytes.readHistogram(copy);
            assertArrayEquals(h.sampleCount(), copy.sampleCount());
            assertEquals(h.overRange(), copy.overRange());
            assertEquals(h.totalCount(), copy.totalCount());
            assertEquals(SENTINEL, bytes.readInt());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void writerAdvertisesEveryPhysicalBucketToOldReaders() {
        Histogram h = new Histogram(16, 2);
        h.init(2, 2, 0, 0, h.floor());
        h.sample(144);
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            bytes.writeHistogram(h);
            assertEquals(16, bytes.readStopBit());
            assertEquals(2, bytes.readStopBit());
            assertEquals(0, bytes.readStopBit());
            assertEquals(1, bytes.readStopBit());
            assertEquals(h.floor(), bytes.readStopBit());
            assertEquals(64, bytes.readStopBit());
            for (int count : h.sampleCount())
                assertEquals(count, bytes.readStopBit());
            assertEquals(0, bytes.readRemaining());
        } finally {
            bytes.releaseLast();
        }
    }

    @Test
    void incompleteImportPreservesTheDestination() {
        Histogram h = new Histogram(16, 2);
        h.sample(144);
        int[] previous = h.sampleCount().clone();
        Bytes<?> bytes = Bytes.allocateElasticOnHeap();
        try {
            for (long value : new long[]{2, 2, 0, 9, h.floor(), 8, 0})
                bytes.writeStopBit(value);
            assertThrows(BufferUnderflowException.class, () -> bytes.readHistogram(h));
            assertEquals(1, h.totalCount());
            assertArrayEquals(previous, h.sampleCount());
            bytes.clear();
            for (long value : new long[]{3, 2, 0, 9, h.floor(), 8})
                bytes.writeStopBit(value);
            assertThrows(IllegalArgumentException.class, () -> bytes.readHistogram(h));
            assertEquals(1, h.totalCount());
            assertArrayEquals(previous, h.sampleCount());
        } finally {
            bytes.releaseLast();
        }
    }
}
