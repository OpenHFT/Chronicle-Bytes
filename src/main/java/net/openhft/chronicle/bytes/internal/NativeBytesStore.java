/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.*;
import net.openhft.chronicle.core.*;
import net.openhft.chronicle.core.annotation.NonNegative;
import net.openhft.chronicle.core.cleaner.CleanerServiceLocator;
import net.openhft.chronicle.core.cleaner.spi.ByteBufferCleanerService;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.IORuntimeException;
import net.openhft.chronicle.core.io.ThreadingIllegalStateException;
import net.openhft.chronicle.core.util.Longs;
import net.openhft.chronicle.core.util.SimpleCleaner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static net.openhft.chronicle.bytes.Bytes.MAX_CAPACITY;
import static net.openhft.chronicle.core.Jvm.uncheckedCast;
import static net.openhft.chronicle.core.UnsafeMemory.MEMORY;
import static net.openhft.chronicle.core.util.Ints.requireNonNegative;
import static net.openhft.chronicle.core.util.Longs.requireNonNegative;
import static net.openhft.chronicle.core.util.ObjectUtils.requireNonNull;

/**
 * A {@link net.openhft.chronicle.bytes.BytesStore} backed by off-heap native
 * memory. Instances are reference counted and must be released to free the
 * underlying memory. Depending on construction the store can grow elastically
 * or stay fixed in size. All access honours Chronicle's alignment and padding
 * rules to reduce false sharing. The implementation coordinates with
 * {@link CleanerServiceLocator} to unmap or free native resources and exposes
 * ordered/atomic primitives for concurrent access patterns, but overall thread
 * safety still depends on how the instance is shared.
 */
@SuppressWarnings({"restriction", "rawtypes"})
public class NativeBytesStore<U>
        extends AbstractBytesStore<NativeBytesStore<U>, U> {
    private static final SimpleCleaner NO_DEALLOCATOR = new NoDeallocator();
    private static final long MEMORY_MAPPED_SIZE = 128 << 10;
    private static final Field BB_ADDRESS;
    private static final Field BB_CAPACITY;
    private static final Field BB_ATT;
    private static final ByteBufferCleanerService CLEANER_SERVICE = CleanerServiceLocator.cleanerService();

    static {
        Class<?> directBB = ByteBuffer.allocateDirect(0).getClass();
        Field address = null;
        Field capacity = null;
        Field att = null;
        try {
            address = Jvm.getField(directBB, "address");
            capacity = Jvm.getField(directBB, "capacity");
            att = Jvm.getField(directBB, "att");
        } catch (Throwable t) {
            Jvm.warn().on(NativeBytesStore.class, "Unable to access ByteBuffer fields", t);
        }
        BB_ADDRESS = address;
        BB_CAPACITY = capacity;
        BB_ATT = att;
    }

    /** Finalizer used to warn about unreleased native memory when resource tracing is enabled. */
    private final Finalizer finalizer;
    /** Base address of the allocated native memory. */
    public long address;
    /** Memory accessor for low-level operations. Cleared on release. */
    public Memory memory = OS.memory();
    /** Maximum capacity that this store can represent. */
    public long maximumLimit;
    /** Actual allocated capacity of the current memory block. */
    protected long limit;
    /** Cleaner used to free the native memory when the reference count drops to zero. */
    @Nullable
    private SimpleCleaner cleaner;
    /** Whether this store can grow when wrapped by an elastic bytes. */
    private boolean elastic;
    /** Optional underlying object, typically a ByteBuffer if wrapping one. */
    @Nullable
    private U underlyingObject;

    private NativeBytesStore() {
        finalizer = null;
    }

    private NativeBytesStore(@NotNull ByteBuffer bb, boolean elastic) {
        this(bb, elastic, Bytes.MAX_HEAP_CAPACITY);
    }

    @Deprecated(/* remove in x.29 */)
    public NativeBytesStore(@NotNull ByteBuffer bb, boolean elastic, int maximumLimit) {
        this(bb, elastic, (long) maximumLimit);
    }

    @SuppressWarnings("this-escape")
    public NativeBytesStore(@NotNull ByteBuffer bb, boolean elastic, long maximumLimit) {
        this();
        init(bb, elastic);
        this.maximumLimit = elastic ? maximumLimit : Math.min(limit, maximumLimit);
    }

    public NativeBytesStore(long address, long limit) {
        this(address, limit, null, false);
    }

    public NativeBytesStore(
            long address, @NonNegative long limit, @Nullable Runnable deallocator, boolean elastic) {
        this(address, limit, deallocator, elastic, false);
    }

    @SuppressWarnings("this-escape")
    protected NativeBytesStore(
            long address, @NonNegative long limit, @Nullable Runnable deallocator, boolean elastic, boolean monitored) {
        super(monitored);
        setAddress(address);
        this.limit = limit;
        this.maximumLimit = elastic ? MAX_CAPACITY : limit;
        this.cleaner = deallocator == null ? null : new SimpleCleaner(deallocator);
        underlyingObject = null;
        this.elastic = elastic;
        if (cleaner == null || !Jvm.isResourceTracing()) {
            finalizer = null;
        } else {
            finalizer = new Finalizer();
        }
    }

    /**
     * @param bb ByteBuffer
     * @return BytesStore
     * @see BytesStore#wrap(ByteBuffer)
     */
    @NotNull
    public static NativeBytesStore<ByteBuffer> wrap(@NotNull ByteBuffer bb) {
        return new NativeBytesStore<>(bb, false);
    }

    /**
     * @param bb ByteBuffer
     * @return BytesStore
     * @see BytesStore#follow(ByteBuffer)
     */
    @NotNull
    public static NativeBytesStore<ByteBuffer> follow(@NotNull ByteBuffer bb) {
        NativeBytesStore<ByteBuffer> store = new NativeBytesStore<>();
        store.init(bb, false);
        store.maximumLimit = store.limit;
        store.cleaner = NO_DEALLOCATOR;
        return store;
    }

    @NotNull
    public static <T> NativeBytesStore<T> uninitialized() {
        return new NativeBytesStore<>();
    }

    /**
     * this is an elastic native store
     *
     * @param capacity of the buffer.
     */
    @NotNull
    public static NativeBytesStore<Void> nativeStore(@NonNegative long capacity)
            throws IllegalArgumentException {
        return of(capacity, true, true);
    }

    @NotNull
    private static NativeBytesStore<Void> of(@NonNegative long capacity, boolean zeroOut, boolean elastic)
            throws IllegalArgumentException {
        if (capacity <= 0)
            return new NativeBytesStore<>(NoBytesStore.NO_PAGE, 0, null, elastic);

        Memory memory = OS.memory();
        long address = memory.allocate(capacity);
        if (zeroOut || capacity < MEMORY_MAPPED_SIZE) {
            memory.setMemory(address, capacity, (byte) 0);
            memory.storeFence();
        }
        @NotNull Deallocator deallocator = new Deallocator(address, capacity);
        return new NativeBytesStore<>(address, capacity, deallocator, elastic);
    }

    @NotNull
    public static NativeBytesStore<Void> nativeStoreWithFixedCapacity(@NonNegative long capacity)
            throws IllegalArgumentException {
        return of(capacity, true, false);
    }

    @NotNull
    public static NativeBytesStore<Void> lazyNativeBytesStoreWithFixedCapacity(@NonNegative long capacity)
            throws IllegalArgumentException {
        return of(capacity, false, false);
    }

    @NotNull
    public static NativeBytesStore<ByteBuffer> elasticByteBuffer() {
        return elasticByteBuffer(OS.pageSize(), MAX_CAPACITY);
    }

    @NotNull
    public static NativeBytesStore<ByteBuffer> elasticByteBuffer(@NonNegative int size, @NonNegative long maxSize) {
        if (maxSize > Bytes.MAX_HEAP_CAPACITY) {
            Jvm.warn().on(NativeBytesStore.class, "maxSize " + maxSize + " exceeds " + Bytes.MAX_HEAP_CAPACITY + ", capping to " + Bytes.MAX_HEAP_CAPACITY);
            maxSize = Bytes.MAX_HEAP_CAPACITY;
        }
        return new NativeBytesStore<>(ByteBuffer.allocateDirect(size), true, maxSize);
    }

    @NotNull
    public static NativeBytesStore from(@NotNull String text) {
        return from(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    @NotNull
    public static NativeBytesStore from(byte[] bytes) {
        @NotNull NativeBytesStore nbs = nativeStoreWithFixedCapacity(bytes.length);
        nbs.write(0, bytes);
        return nbs;
    }

    @Override
    public boolean isDirectMemory() {
        return true;
    }

    @Override
    public boolean canReadDirect(@NonNegative long length) {
        return limit >= length;
    }

    private void init(@NotNull ByteBuffer bb, boolean elastic) {
        this.elastic = elastic;
        underlyingObject = uncheckedCast(bb);
        bb.order(ByteOrder.nativeOrder());
        setAddress(Jvm.address(bb));
        this.limit = bb.capacity();
    }

    @Override
    public void move(@NonNegative long from, @NonNegative long to, @NonNegative long length)
            throws BufferUnderflowException, ClosedIllegalStateException {
        if (from < 0 || to < 0) throw new IllegalArgumentException();
        long addr = this.address;
        if (addr == 0) throwException(null);
        memoryCopyMemory(addr + from, addr + to, length);
    }

    private void memoryCopyMemory(long fromAddress, long toAddress, @NonNegative long length)
            throws ClosedIllegalStateException {
        if (length < 0) throw new IllegalArgumentException();
        try {
            memory.copyMemory(fromAddress, toAddress, length);
        } catch (NullPointerException ifReleased) {
            throwException(ifReleased);
        }
    }

    /**
     * Cold path for an accessor that hit {@code memory == null}: reports a released store as
     * {@link ClosedIllegalStateException}, as {@link HeapBytesStore} does, and otherwise returns the original exception.
     */
    private NullPointerException releasedOrRethrow(NullPointerException ifReleased)
            throws ClosedIllegalStateException {
        throwExceptionIfReleased();
        return ifReleased;
    }

    /**
     * Returns {@code memory}, reporting a released store as {@link ClosedIllegalStateException}. Bulk methods call it
     * once on entry to check this receiver store. Callers must hold reservations on all participating stores
     * (including any source store passed to {@code write8bit}) for the duration of the operation.
     */
    @NotNull
    public final Memory memoryOrThrow()
            throws ClosedIllegalStateException {
        final Memory mem = this.memory;
        if (mem == null)
            throw releasedOrRethrow(new NullPointerException("memory"));
        return mem;
    }

    private void throwException(Throwable ifReleased)
            throws ClosedIllegalStateException {
        throwExceptionIfReleased();
        throw new ClosedIllegalStateException("Closed", ifReleased);
    }

    @NotNull
    @Override
    public BytesStore<NativeBytesStore<U>, U> copy()
            throws ClosedIllegalStateException {
        if (underlyingObject == null) {
            @NotNull NativeBytesStore<Void> copy = of(realCapacity(), false, true);
            memoryCopyMemory(address, copy.address, capacity());
            return uncheckedCast(copy);

        } else if (underlyingObject instanceof ByteBuffer) {
            ByteBuffer bb = ByteBuffer.allocateDirect(Maths.toInt32(capacity()));
            bb.put((ByteBuffer) underlyingObject);
            bb.clear();
            return uncheckedCast(wrap(bb));

        } else {
            throw new UnsupportedOperationException();
        }
    }

    @NotNull
    @Override
    public VanillaBytes<U> bytesForWrite()
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        return elastic
                ? NativeBytes.wrapWithNativeBytes(this, this.capacity())
                : new NativeBytes<>(this);
    }

    @Override
    public @NonNegative long realCapacity() {
        return limit;
    }

    @Override
    public @NonNegative long capacity() {
        return maximumLimit;
    }

    @Nullable
    @Override
    public U underlyingObject() {
        return underlyingObject;
    }

    @NotNull
    @Override
    public NativeBytesStore<U> zeroOut(@NonNegative long start, @NonNegative long end) {
        if (end <= start)
            return this;
        if (start < start())
            start = start();
        if (end > capacity())
            end = capacity();

        final Memory memory = memoryOrThrow();
        // don't dirty cache lines unnecessarily
        long addr = this.address + translate(start);
        long size = end - start;
        // align the start
        while ((addr & 0x7) != 0 && size > 0) {
            memory.writeByte(addr, (byte) 0);
            addr++;
            size--;
        }
        long i = 0;
        for (; i < size - 7; i += 8)
            if (memory.readLong(addr + i) != 0)
                memory.writeLong(addr + i, 0);

        for (; i < size; i++)
            memory.writeByte(addr + i, (byte) 0);
        return this;
    }

    @Override
    public boolean compareAndSwapInt(@NonNegative long offset, int expected, int value)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            return memory.compareAndSwapInt(address + translate(offset), expected, value);
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public void testAndSetInt(@NonNegative long offset, int expected, int value)
            throws ClosedIllegalStateException {
        try {
            memory.testAndSetInt(address + translate(offset), offset, expected, value);
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public boolean compareAndSwapLong(@NonNegative long offset, long expected, long value)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            return memory.compareAndSwapLong(address + translate(offset), expected, value);
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    /**
     * Translates a logical offset to an address offset. For
     * {@code NativeBytesStore} this is an identity mapping.
     *
     * @param offset logical offset within the store
     * @return same value as {@code offset}
     */
    public long translate(@NonNegative long offset) {
        return offset;
    }

    @Override
    public byte readByte(@NonNegative long offset) {
        try {
            return memory.readByte(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public int readUnsignedByte(@NonNegative long offset)
            throws BufferUnderflowException {
        return readByte(offset) & 0xFF;
    }

    @Override
    public short readShort(@NonNegative long offset) {
        try {
            return memory.readShort(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public int readInt(@NonNegative long offset) {
        try {
            return memory.readInt(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public long readLong(@NonNegative long offset) {
        try {
            long addr = this.address;
            assert addr != 0;
            return memory.readLong(addr + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public float readFloat(@NonNegative long offset) {
        try {
            return memory.readFloat(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public double readDouble(@NonNegative long offset) {
        try {
            return memory.readDouble(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public byte readVolatileByte(@NonNegative long offset) {
        try {
            return memory.readVolatileByte(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public short readVolatileShort(@NonNegative long offset) {
        try {
            return memory.readVolatileShort(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public int readVolatileInt(@NonNegative long offset) {
        try {
            return memory.readVolatileInt(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public long readVolatileLong(@NonNegative long offset) {
        try {
            return memory.readVolatileLong(address + translate(offset));
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeByte(@NonNegative long offset, byte i8) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeByte(address + translate(offset), i8);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeShort(@NonNegative long offset, short i16) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeShort(address + translate(offset), i16);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeInt(@NonNegative long offset, int i32)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeInt(address + translate(offset), i32);
            return this;
        } catch (NullPointerException e) {
            throwExceptionIfReleased();
            throw e;
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeOrderedInt(@NonNegative long offset, int i) {
        try {
            memory.writeOrderedInt(address + translate(offset), i);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeLong(@NonNegative long offset, long i64) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeLong(address + translate(offset), i64);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeOrderedLong(@NonNegative long offset, long i) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeOrderedLong(address + translate(offset), i);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeFloat(@NonNegative long offset, float f) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeFloat(address + translate(offset), f);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeDouble(@NonNegative long offset, double d) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeDouble(address + translate(offset), d);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeVolatileByte(@NonNegative long offset, byte i8) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeVolatileByte(address + translate(offset), i8);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeVolatileShort(@NonNegative long offset, short i16) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeVolatileShort(address + translate(offset), i16);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeVolatileInt(@NonNegative long offset, int i32) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeVolatileInt(address + translate(offset), i32);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> writeVolatileLong(@NonNegative long offset, long i64) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            memory.writeVolatileLong(address + translate(offset), i64);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> write(@NonNegative final long offsetInRDO,
                                     final byte[] byteArray,
                                     @NonNegative final int offset,
                                     @NonNegative final int length) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNegative(offsetInRDO);
        requireNonNull(byteArray);
        Longs.requireNonNegative(offset);
        Longs.requireNonNegative(length);
        try {
            memory.copyMemory(byteArray, offset, address + translate(offsetInRDO), length);
            return this;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public void write(
            @NonNegative long offsetInRDO, @NotNull ByteBuffer bytes, @NonNegative int offset, @NonNegative int length)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        if (bytes.isDirect()) {
            memoryCopyMemory(Jvm.address(bytes) + offset, address + translate(offsetInRDO), length);

        } else {
            try {
                memory.copyMemory(bytes.array(), offset, address + translate(offsetInRDO), length);
            } catch (NullPointerException ifReleased) {
                throw releasedOrRethrow(ifReleased);
            }
        }
    }

    @NotNull
    @Override
    public NativeBytesStore<U> write(
            @NonNegative long writeOffset, @NotNull RandomDataInput bytes, @NonNegative long readOffset, @NonNegative long length)
            throws BufferOverflowException, BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNegative(writeOffset);
        ReferenceCountedUtil.throwExceptionIfReleased(bytes);
        requireNonNegative(readOffset);
        requireNonNegative(length);
        throwExceptionIfReleased();
        if (bytes.isDirectMemory()) {
            //! addressForRead(readOffset) promises only the source's overlap, yet the whole length was copied raw: a copy
            //! from a zero-overlap MappedBytes started shortly before its chunk end crashed the JVM or copied garbage.
            //! The call acquires the source's chunk; if the range still does not fit it, copy through checked reads.
            //! MappedBytesReadAcrossMappingTest#copyFromAZeroOverlapSourceAcrossItsMappingEnd crashes without this.
            final long address = bytes.addressForRead(readOffset);
            if (!BytesInternal.insideCurrentStore(bytes, readOffset, length)) {
                writeByteWise(writeOffset, bytes, readOffset, length);
                return this;
            }
            memoryCopyMemory(address, addressForWrite(writeOffset), length);
        } else {
            write0(writeOffset, bytes, readOffset, length);
        }
        return this;
    }

    private void writeByteWise(@NonNegative long writeOffset, @NotNull RandomDataInput bytes, @NonNegative long readOffset, @NonNegative long length)
            throws BufferUnderflowException, ClosedIllegalStateException {
        for (long i = 0; i < length; i++)
            writeByte(writeOffset + i, bytes.readByte(readOffset + i));
    }

    public void write0(@NonNegative long offsetInRDO, @NotNull RandomDataInput bytes, @NonNegative long offset, @NonNegative long length)
            throws BufferUnderflowException, ClosedIllegalStateException {
        long i = 0;
        for (; i < length - 7; i += 8) {
            writeLong(offsetInRDO + i, bytes.readLong(offset + i));
        }
        for (; i < length; i++) {
            writeByte(offsetInRDO + i, bytes.readByte(offset + i));
        }
    }

    @Override
    public long addressForRead(@NonNegative long offset)
            throws BufferUnderflowException {
        if (offset < start() || offset > realCapacity()) {
            if (offset < 0) throw new IllegalArgumentException();
            throw new BufferUnderflowException();
        }
        return address + translate(offset);
    }

    @Override
    public long addressForWrite(@NonNegative long offset)
            throws BufferOverflowException {
        if (offset < start() || offset > realCapacity()) {
            if (offset < 0) throw new IllegalArgumentException();
            throw new BufferOverflowException();
        }
        return address + translate(offset);
    }

    @Override
    public long addressForWritePosition()
            throws UnsupportedOperationException, BufferOverflowException {
        return addressForWrite(start());
    }

    @Override
    protected void backgroundPerformRelease() {
        // eagerly clear
        memory = null;
        super.backgroundPerformRelease();
    }

    @Override
    protected void performRelease() {
        memory = null;
        if (cleaner != null) {
            cleaner.clean();

        } else if (underlyingObject instanceof ByteBuffer) {
            ByteBuffer underlying = (ByteBuffer) this.underlyingObject;
            if (underlying.isDirect())
                CLEANER_SERVICE.clean(underlying);
        }
    }

    @NotNull
    @Override
    public String toString() {
        return BytesInternal.toString(this);
    }

    @Override
    public void nativeRead(@NonNegative long position, long address, @NonNegative long size)
            throws BufferUnderflowException, ClosedIllegalStateException {
        memoryCopyMemory(addressForRead(position), address, size);
    }

    @Override
    public void nativeWrite(long address, @NonNegative long position, @NonNegative long size)
            throws BufferOverflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        memoryCopyMemory(address, addressForWrite(position), size);
    }

    void write8bit(@NonNegative long position, char[] chars, @NonNegative int offset, @NonNegative int length)
            throws ClosedIllegalStateException {
        long addr = address + translate(position);
        final Memory mem = memoryOrThrow();
        for (int i = 0; i < length; i++)
            mem.writeByte(addr + i, (byte) chars[offset + i]);
    }

    @Override
    public long write8bit(@NonNegative long position, @NotNull BytesStore<?, ?> bs) {
        requireNonNegative(position);
        final long length = bs.readRemaining();
        memoryOrThrow();
        long addressForWrite = addressForWrite(position);

        addressForWrite = BytesUtil.writeStopBit(addressForWrite, length);

        if (bs.isDirectMemory()) {
            copy8bit(bs.addressForRead(bs.readPosition()), addressForWrite, length);
        } else {
            final Object o = bs.underlyingObject();
            if (o instanceof byte[])
                copy8bit((byte[]) o, bs.readPosition(), addressForWrite, length);
            else
                BytesUtil.copy8bit(bs, addressForWrite, length);
        }
        return addressForWrite + length;
    }

    @Override
    public long write8bit(@NonNegative long position, @NotNull String s, @NonNegative int start, @NonNegative int length) throws ClosedIllegalStateException {
        requireNonNegative(position);
        requireNonNull(s);
        requireNonNegative(start);
        requireNonNegative(length);
        if (start > s.length() - length)
            throw new IndexOutOfBoundsException();
        long size = (long) BytesUtil.stopBitLength(length) + length;
        if (position < start() || position > realCapacity() - size)
            throw new BufferOverflowException();
        position = BytesUtil.writeStopBit(this, position, length);
        memoryOrThrow();
        if (BytesInternal.isLatin1(s, start, length))
            MEMORY.copy8bit(s, start, length, addressForWrite(position));
        else
            BytesInternal.append8bit(position, this, s, start, length);
        return position + length;
    }

    private void copy8bit(byte[] arr, @NonNegative long readPosition, long addressForWrite, @NonNegative long readRemaining) {
        requireNonNull(arr);
        int readOffset = Math.toIntExact(readPosition);
        int length = Math.toIntExact(readRemaining);
        MEMORY.copyMemory(arr, readOffset, addressForWrite, length);
    }

    private void copy8bit(long addressForRead, long addressForWrite, @NonNegative long length) {
        OS.memory().copyMemory(addressForRead, addressForWrite, length);
    }

    public void read8bit(@NonNegative long position, char[] chars, @NonNegative int length) {
        long addr = address + translate(position);
        final Memory mem = memoryOrThrow();
        for (int i = 0; i < length; i++)
            chars[i] = (char) (mem.readByte(addr + i) & 0xFF);
    }

    @Override
    public long readIncompleteLong(@NonNegative long offset) {
        int remaining = (int) Math.min(8, readRemaining() - offset);
        final Memory memory = memoryOrThrow();
        long l = 0;
        for (int i = 0; i < remaining; i++) {
            byte b = memory.readByte(address + offset + i);
            l |= (long) (b & 0xFF) << (i * 8);
        }
        return l;
    }

    public void setAddress(long address) {
        if ((address & ~0x3FFF) == 0)
            throw new AssertionError("Invalid addressForRead " + Long.toHexString(address));
        this.address = address;
    }

    public long appendUtf8(@NonNegative long pos, char[] chars, @NonNegative int offset, @NonNegative int length)
            throws BufferOverflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(chars);
        if (pos + length > realCapacity())
            throw new BufferOverflowException();

        long addr = this.address + translate(0);
        memoryOrThrow();
        int i;
        ascii:
        {
            for (i = 0; i < length - 3; i += 4) {
                final int i2 = offset + i;
                char c0 = chars[i2];
                char c1 = chars[i2 + 1];
                char c2 = chars[i2 + 2];
                char c3 = chars[i2 + 3];
                if ((c0 | c1 | c2 | c3) > 0x007F)
                    break ascii;
                final int value = (c0) | (c1 << 8) | (c2 << 16) | (c3 << 24);
                UnsafeMemory.unsafePutInt(addr + pos, value);
                pos += 4;
            }
            for (; i < length; i++) {
                char c = chars[offset + i];
                if (c > 0x007F)
                    break ascii;
                UnsafeMemory.unsafePutByte(addr + pos++, (byte) c);
            }

            return pos;
        }
        return appendUtf8a(pos, chars, offset, length, i);
    }

    private long appendUtf8a(@NonNegative long pos, char[] chars, @NonNegative int offset, @NonNegative int length, int i)
            throws ClosedIllegalStateException {
        for (; i < length; i++) {
            char c = chars[offset + i];
            if (c <= 0x007F) {
                writeByte(pos++, (byte) c);

            } else if (c <= 0x07FF) {
                writeByte(pos++, (byte) (0xC0 | ((c >> 6) & 0x1F)));
                writeByte(pos++, (byte) (0x80 | c & 0x3F));

            } else {
                writeByte(pos++, (byte) (0xE0 | ((c >> 12) & 0x0F)));
                writeByte(pos++, (byte) (0x80 | ((c >> 6) & 0x3F)));
                writeByte(pos++, (byte) (0x80 | (c & 0x3F)));
            }
        }
        return pos;
    }

    @Override
    public long copyTo(@NotNull BytesStore<?, ?> store)
            throws ClosedIllegalStateException {
        if (store.isDirectMemory())
            return copyToDirect(store);
        else
            return super.copyTo(store);
    }

    public long copyToDirect(@NotNull BytesStore<?, ?> store)
            throws ClosedIllegalStateException {
        long toCopy = Math.min(limit, store.safeLimit());
        if (toCopy > 0) {
            long addr = address;
            long addr2 = store.addressForWrite(0);
            memoryCopyMemory(addr, addr2, toCopy);
        }
        return toCopy;
    }

    @NotNull
    @Override
    public ByteBuffer toTemporaryDirectByteBuffer() {
        ByteBuffer bb = ByteBuffer.allocateDirect(0);
        try {
            BB_ADDRESS.setLong(bb, address);
            BB_CAPACITY.setInt(bb, Maths.toUInt31(readRemaining()));
            BB_ATT.set(bb, this);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        bb.clear();
        return bb;
    }

    @Override
    public int byteCheckSum()
            throws IORuntimeException {
        return byteCheckSum(start(), readLimit());
    }

    @Override
    public int byteCheckSum(@NonNegative long position, @NonNegative long limit) {
        final Memory mem = memoryOrThrow();
        int b = 0;
        long ptr = address + position;
        long end = address + limit;
        for (; ptr < end - 7; ptr += 8) {
            b += mem.readByte(ptr)
                    + mem.readByte(ptr + 1)
                    + mem.readByte(ptr + 2)
                    + mem.readByte(ptr + 3)
                    + mem.readByte(ptr + 4)
                    + mem.readByte(ptr + 5)
                    + mem.readByte(ptr + 6)
                    + mem.readByte(ptr + 7);
        }
        for (; ptr < end; ptr++) {
            b += mem.readByte(ptr);
        }
        return b & 0xFF;
    }

    @Override
    public boolean sharedMemory() {
        return false;
    }

    @Override
    public long read(@NonNegative long offsetInRDI, byte[] bytes, @NonNegative int offset, @NonNegative int length) {
        requireNonNull(bytes);
        int len = Maths.toUInt31(Math.min(length, requireNonNegative(readLimit() - offsetInRDI)));

        try {
            memory.readBytes(this.address + translate(offsetInRDI), bytes, offset, len);
            return len;
        } catch (NullPointerException ifReleased) {
            throw releasedOrRethrow(ifReleased);
        }
    }

    @Override
    public int peekUnsignedByte(@NonNegative long offset) {
        // MappedBytesStore.translate asserts that the absolute offset belongs to the mapping.
        if (offset < start() || limit <= offset)
            return -1;
        final long addr = this.address;
        @Nullable final Memory mem = this.memory;
        final long translate = translate(offset);
        final long address2 = addr + translate;
        //! translate(offset) is store-relative while start() and limit are absolute for a MappedBytesStore, so every
        //! offset in a later chunk answered -1 although readUnsignedByte(offset) returned the byte. A plain store, with
        //! start() 0, is unchanged. MappedBytesReadAcrossMappingTest#peekUnsignedByteInALaterMappingMatchesTheRead.
        return mem.readByte(address2) & 0xFF;
    }

    @Override
    public int fastHash(@NonNegative long offset, @NonNegative int length)
            throws BufferUnderflowException, ClosedIllegalStateException {
        long ret;
        switch (length) {
            case 0:
                return 0;
            case 1:
                ret = readByte(offset);
                break;
            case 2:
                ret = readShort(offset);
                break;
            case 4:
                ret = readInt(offset);
                break;
            case 8:
                ret = readInt(offset) * 0x6d0f27bdL + readInt(offset + 4);
                break;
            default:
                return super.fastHash(offset, length);
        }
        long hash = ret * 0x855dd4db;
        return (int) (hash ^ (hash >> 32));
    }

    @Override
    public long safeLimit() {
        return limit;
    }

    @Override
    public boolean isEqual(@NonNegative long start, @NonNegative long length, String s) {
        if (s == null || s.length() != length)
            return false;
        // MEMORY and address outlive a release; without this check a released store compared freed memory.
        memoryOrThrow();
        return MEMORY.isEqual(addressForRead(start), s, (int) length);
    }

    // Explicitly overrides because this class adds properties which triggers static analyzing warnings unless
    // this method is overridden
    @SuppressWarnings("EmptyMethod")
    @Override
    public int hashCode() {
        return super.hashCode();
    }

    // Explicitly overrides because this class adds properties which triggers static analyzing warnings unless
    // this method is overridden
    @Override
    public boolean equals(Object obj) {
        return super.equals(obj);
    }

    @Override
    public long appendAndReturnLength(long writePosition, boolean negative, long mantissa, int exponent, boolean append0) {
        if (writePosition + BytesInternal.digitsForExponent(exponent) > capacity())
            throw new IllegalArgumentException();
        throwExceptionIfReleased();
        try {
            long start = address + translate(writePosition);
            long addr = start;

            if (exponent <= 0) {
                if (append0) {
                    memory.writeByte(addr++, (byte) '0');
                    memory.writeByte(addr++, (byte) '.');
                }
                while (exponent++ < 0)
                    memory.writeByte(addr++, (byte) '0');
                exponent = -1;
            }

            do {
                long base = mantissa % 10;
                mantissa /= 10;
                memory.writeByte(addr++, (byte) ('0' + base));
                if (--exponent == 0)
                    memory.writeByte(addr++, (byte) '.');
            } while (mantissa > 0 || exponent >= 0);
            if (negative)
                memory.writeByte(addr++, (byte) '-');

            reverseBytesFrom(start, addr);
            return addr - start;

        } catch (NullPointerException npe) {
            throwExceptionIfReleased();
            throw npe;
        }
    }

    protected void reverseBytesFrom(long start, long end) {
        while (end > start) {
            end--;
            byte b1 = memory.readByte(start);
            byte b2 = memory.readByte(end);
            memory.writeByte(start, b2);
            memory.writeByte(end, b1);
            start++;
        }
    }

    static final class Deallocator implements Runnable {

        private final long size;
        private volatile long address;

        Deallocator(long address, @NonNegative long size) {
            assert address != 0;
            this.address = address;
            this.size = size;
        }

        @Override
        public void run() {
            if (address == 0)
                return;
            long addressToFree = address;
            address = 0;
            OS.memory().freeMemory(addressToFree, size);
        }
    }

    private final class Finalizer {
        /*
         * This finalize() is used to detect when a component is not released deterministically. It is not required to be run, but provides a warning
         */
        @Override
        @SuppressWarnings({"deprecation", "removal"})
        protected void finalize()
                throws Throwable {
            super.finalize();
            warnAndReleaseIfNotReleased();
        }
    }

    private static final class NoDeallocator extends SimpleCleaner {
        private NoDeallocator() {
            super(null);
        }

        @Override
        public void clean() {
            // No-op.
        }
    }
}
