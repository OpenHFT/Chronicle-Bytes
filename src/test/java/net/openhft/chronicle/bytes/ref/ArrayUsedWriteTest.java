/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.ref;

import net.openhft.chronicle.bytes.Bytes;
import net.openhft.chronicle.bytes.BytesTestCommon;
import net.openhft.chronicle.core.io.IORuntimeException;
import org.junit.jupiter.api.Test;

import java.util.function.LongConsumer;

import static org.junit.jupiter.api.Assertions.*;

class ArrayUsedWriteTest extends BytesTestCommon {
    private static final long CAPACITY = 2;
    private static final long START = Long.BYTES;
    private static final long MARKER = 808;

    private static void rejectsInvalidCounts(LongConsumer setter) {
        for (long used : new long[]{-1, CAPACITY + 1, Long.MIN_VALUE, Long.MAX_VALUE})
            assertThrows(IllegalArgumentException.class, () -> setter.accept(used), "used = " + used);
    }

    @Test
    void incompleteValueRegionsAreRejected() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (BinaryIntArrayReference ints = new BinaryIntArrayReference();
             BinaryLongArrayReference longs = new BinaryLongArrayReference()) {
            b.writeLong(2);
            b.writeLong(3);
            b.writeInt(17);
            assertThrows(IORuntimeException.class, () -> ints.readMarshallable(b));
            b.readPosition(0);
            assertThrows(IORuntimeException.class, () -> longs.readMarshallable(b));
        } finally {
            b.releaseLast();
        }
    }

    @Test
    void binaryIntRejectsInvalidWrites() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (BinaryIntArrayReference a = new BinaryIntArrayReference()) {
            b.writeLong(MARKER);
            BinaryIntArrayReference.write(b, CAPACITY);
            a.bytesStore(b, START, b.writePosition() - START);
            a.setValueAt(0, 17);
            a.setMaxUsed(0);
            a.setMaxUsed(CAPACITY);
            a.setMaxUsed(1);
            rejectsInvalidCounts(a::setMaxUsed);
            assertEquals(CAPACITY, a.getUsed());
            assertEquals(17, a.getValueAt(0));
            assertEquals(MARKER, b.readLong(0));
        } finally {
            b.releaseLast();
        }
    }

    @Test
    void binaryIntDistinguishesDirectFrameReadsFromBoundInspection() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (BinaryIntArrayReference a = new BinaryIntArrayReference()) {
            b.writeLong(MARKER);
            BinaryIntArrayReference.write(b, CAPACITY);
            b.writeLong(MARKER);
            for (long used : new long[]{-1, 0, CAPACITY, CAPACITY + 1}) {
                b.writeLong(START + Long.BYTES, used);
                b.readPosition(START);
                if (used < 0 || used > CAPACITY) {
                    IORuntimeException error = assertThrows(IORuntimeException.class, () -> a.readMarshallable(b));
                    assertEquals("Corrupt used value", error.getMessage());
                    assertEquals(START + 2 * Long.BYTES, b.readPosition());
                    a.bytesStore(b, START, b.writePosition() - START - Long.BYTES);
                    assertEquals(used, a.getUsed());
                } else {
                    a.readMarshallable(b);
                    assertEquals(used, a.getUsed());
                    assertEquals(MARKER, b.readLong());
                    assertEquals(0, b.readRemaining());
                }
            }
        } finally {
            b.releaseLast();
        }
    }

    @Test
    void binaryIntValidatesBeforeWritingAFrame() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        Bytes<?> out = Bytes.allocateElasticDirect();
        try (BinaryIntArrayReference a = new BinaryIntArrayReference()) {
            BinaryIntArrayReference.write(b, CAPACITY);
            a.bytesStore(b, 0, b.writePosition());
            out.writeLong(MARKER);
            for (long used : new long[]{-1, CAPACITY + 1, 1L << 32}) {
                b.writeLong(Long.BYTES, used);
                assertThrows(IllegalArgumentException.class, () -> a.writeMarshallable(out));
                assertEquals(START, out.writePosition());
            }
            b.writeLong(Long.BYTES, CAPACITY);
            a.setValueAt(0, 23);
            a.writeMarshallable(out);
            out.readLong();
            assertArrayEquals(b.toByteArray(), out.toByteArray());
        } finally {
            out.releaseLast();
            b.releaseLast();
        }
    }

    @Test
    void textIntRejectsInvalidWritesAndReadsLegacyCounts() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (TextIntArrayReference a = new TextIntArrayReference()) {
            b.writeLong(MARKER);
            TextIntArrayReference.write(b, CAPACITY);
            a.bytesStore(b, START, TextIntArrayReference.peakLength(b, START));
            a.setValueAt(0, 17);
            b.readPosition(START);
            String text = b.toString();
            int usedField = text.indexOf("used: ") + "used: ".length();
            int width = text.indexOf(',', usedField) - usedField;
            for (long used : new long[]{0, CAPACITY, CAPACITY + 1, -1}) {
                b.append(START + usedField, used, width);
                byte[] original = b.toByteArray();
                rejectsInvalidCounts(a::setMaxUsed);
                assertEquals(used, a.getUsed());
                assertArrayEquals(original, b.toByteArray());
                assertEquals(17, a.getValueAt(0));
            }
            assertEquals(MARKER, b.readLong(0));
        } finally {
            b.releaseLast();
        }
    }

    @Test
    void binaryLongRejectsInvalidWrites() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (BinaryLongArrayReference a = new BinaryLongArrayReference()) {
            b.writeLong(MARKER);
            BinaryLongArrayReference.write(b, CAPACITY);
            a.bytesStore(b, START, b.writePosition() - START);
            a.setValueAt(0, 17);
            a.setMaxUsed(0);
            a.setMaxUsed(CAPACITY);
            a.setMaxUsed(1);
            rejectsInvalidCounts(a::setMaxUsed);
            rejectsInvalidCounts(a::setUsed);
            b.writeLong(START, 99);
            assertThrows(IllegalArgumentException.class, () -> a.setUsed(3));
            b.writeLong(START, CAPACITY);
            assertEquals(CAPACITY, a.getUsed());
            assertEquals(17, a.getValueAt(0));
            assertEquals(MARKER, b.readLong(0));
        } finally {
            b.releaseLast();
        }
    }

    @Test
    void binaryLongDistinguishesDirectFrameReadsFromBoundInspection() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (BinaryLongArrayReference a = new BinaryLongArrayReference()) {
            b.writeLong(MARKER);
            BinaryLongArrayReference.write(b, CAPACITY);
            b.writeLong(MARKER);
            for (long used : new long[]{-1, 0, CAPACITY, CAPACITY + 1}) {
                b.writeLong(START + Long.BYTES, used);
                b.readPosition(START);
                if (used < 0 || used > CAPACITY) {
                    IORuntimeException error = assertThrows(IORuntimeException.class, () -> a.readMarshallable(b));
                    assertEquals("Corrupt used value", error.getMessage());
                    assertEquals(START + 2 * Long.BYTES, b.readPosition());
                    a.bytesStore(b, START, b.writePosition() - START - Long.BYTES);
                    assertEquals(used, a.getUsed());
                } else {
                    a.readMarshallable(b);
                    assertEquals(used, a.getUsed());
                    assertEquals(MARKER, b.readLong());
                    assertEquals(0, b.readRemaining());
                }
            }
        } finally {
            b.releaseLast();
        }
    }

    @Test
    void binaryLongValidatesBeforeWritingAFrame() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        Bytes<?> out = Bytes.allocateElasticDirect();
        try (BinaryLongArrayReference a = new BinaryLongArrayReference()) {
            BinaryLongArrayReference.write(b, CAPACITY);
            a.bytesStore(b, 0, b.writePosition());
            out.writeLong(MARKER);
            for (long used : new long[]{-1, CAPACITY + 1, 1L << 32}) {
                b.writeLong(Long.BYTES, used);
                assertThrows(IllegalArgumentException.class, () -> a.writeMarshallable(out));
                assertEquals(START, out.writePosition());
            }
            b.writeLong(Long.BYTES, CAPACITY);
            a.setValueAt(0, 23);
            a.writeMarshallable(out);
            out.readLong();
            assertArrayEquals(b.toByteArray(), out.toByteArray());
        } finally {
            out.releaseLast();
            b.releaseLast();
        }
    }

    @Test
    void textLongRejectsInvalidWritesAndReadsLegacyCounts() {
        Bytes<?> b = Bytes.allocateElasticDirect();
        try (TextLongArrayReference a = new TextLongArrayReference()) {
            b.writeLong(MARKER);
            TextLongArrayReference.write(b, CAPACITY);
            a.bytesStore(b, START, TextLongArrayReference.peakLength(b, START));
            a.setValueAt(0, 17);
            b.readPosition(START);
            String text = b.toString();
            int usedField = text.indexOf("used: ") + "used: ".length();
            int width = text.indexOf(',', usedField) - usedField;
            for (long used : new long[]{0, CAPACITY, CAPACITY + 1, -1}) {
                b.append(START + usedField, used, width);
                byte[] original = b.toByteArray();
                rejectsInvalidCounts(a::setMaxUsed);
                rejectsInvalidCounts(a::setUsed);
                assertEquals(used, a.getUsed());
                assertArrayEquals(original, b.toByteArray());
                assertEquals(17, a.getValueAt(0));
            }
            assertEquals(MARKER, b.readLong(0));
        } finally {
            b.releaseLast();
        }
    }
}
