/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.NativeBytesStore;
import net.openhft.chronicle.bytes.internal.ReferenceCountedUtil;
import net.openhft.chronicle.bytes.internal.Unmapper;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.annotation.NonNegative;
import net.openhft.chronicle.core.annotation.Positive;
import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.core.io.ReferenceOwner;
import net.openhft.chronicle.core.io.ThreadingIllegalStateException;
import net.openhft.posix.PosixAPI;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.channels.FileLock;

import static net.openhft.chronicle.assertions.AssertUtil.SKIP_ASSERTIONS;
import static net.openhft.chronicle.core.util.Longs.requireNonNegative;
import static net.openhft.chronicle.core.util.ObjectUtils.requireNonNull;

/**
 * {@link NativeBytesStore} backed by a region of a memory-mapped file.
 * <p>
 * Direct access methods assume the caller performs bounds checking; misuse can
 * corrupt memory.
 */
public class MappedBytesStore extends NativeBytesStore<Void> {
    /** run before each write, throws if read-only */
    protected final Runnable writeCheck;
    /** owning mapped file */
    private final MappedFile mappedFile;
    /** logical start offset within the file */
    private final long start;
    /** region end up to which accesses are always safe */
    private final long safeLimit;
    /** filesystem page size */
    private final int pageSize;
    /** mode used when syncing to disk */
    private SyncMode syncMode = MappedFile.DEFAULT_SYNC_MODE;
    /** length already synced */
    private boolean reportedFlushFailure;
    private long syncLength = 0;
    // An asynchronous flush cannot satisfy a later synchronous request.
    private long synchronousSyncLength = 0;
    private PosixAPI.FileSync retainedFileSync;

    /**
     * Constructs a {@code MappedBytesStore} for a mapped region.
     *
     * @param owner        reference owner
     * @param mappedFile   parent mapped file
     * @param start        logical start offset
     * @param address      native address of the mapping
     * @param capacity     mapped capacity
     * @param safeCapacity portion guaranteed not to cross a chunk
     * @param pageSize     page size for alignment
     */
    @SuppressWarnings("this-escape")
    protected MappedBytesStore(ReferenceOwner owner, MappedFile mappedFile, @NonNegative long start, long address, @NonNegative long capacity, @NonNegative long safeCapacity, @Positive int pageSize)
            throws ClosedIllegalStateException {
        super(address, start + capacity, new Unmapper(address, capacity, pageSize), false);
        this.mappedFile = mappedFile;
        this.start = start;
        this.safeLimit = start + safeCapacity;
        this.writeCheck = mappedFile.readOnly()
                ? MappedBytesStore::throwReadOnly
                : MappedBytesStore::readWriteOk;

        reserveTransfer(INIT, owner);
        this.pageSize = pageSize;

    }

    /**
     * Factory method mirroring the protected constructor.
     */
    public static MappedBytesStore create(ReferenceOwner owner, MappedFile mappedFile, @NonNegative long start, long address, @NonNegative long capacity, @NonNegative long safeCapacity, @Positive int pageSize)
            throws ClosedIllegalStateException {
        return new MappedBytesStore(owner, mappedFile, start, address, capacity, safeCapacity, pageSize);
    }

    static void throwReadOnly() {
        throw new IllegalStateException("Read Only");
    }

    @SuppressWarnings("EmptyMethod")
    static void readWriteOk() {
        // nothing to do
    }

    /**
     * @return capacity of the underlying file, which may differ from
     * {@link #capacity()} if alignment is applied
     */
    public long underlyingCapacity() {
        return mappedFile.capacity();
    }

    @Override
    public @NotNull Bytes<Void> bytesForRead()
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            return new NativeBytes<Void>(this)
                    .readLimit(writeLimit())
                    .readPosition(start());
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            throw new IllegalStateException(e);
        }
    }

    @NotNull
    @Override
    public VanillaBytes<Void> bytesForWrite()
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        return new NativeBytes<>(this);
    }

    /**
     * Returns {@code true} if the given offset lies within this mapping's safe range.
     */
    @Override
    public boolean inside(@NonNegative long offset) {
        return start <= offset && offset < safeLimit;
    }

    /**
     * Same as {@link #inside(long)} but also checks the end of the supplied range. A negative {@code bufferSize}
     * returns {@code false}, as does any range whose end would pass {@link Long#MAX_VALUE}.
     */
    @Override
    public boolean inside(@NonNegative long offset, @NonNegative long bufferSize) {
        return start <= offset && bufferSize >= 0 && bufferSize <= limit - offset;
    }

    @Override
    public long safeLimit() {
        return safeLimit;
    }

    @Override
    public byte readByte(@NonNegative long offset) {
        return memoryOrThrow().readByte(address - start + offset);
    }

    @NotNull
    @Override
    public MappedBytesStore writeOrderedInt(@NonNegative long offset, int i)
            throws IllegalStateException {
        writeCheck.run();

        memoryOrThrow().writeOrderedInt(address - start + offset, i);
        return this;
    }

    /**
     * Converts a logical offset in the file into an offset relative to this mapped region.
     */
    @Override
    public long translate(@NonNegative long offset) {
        assert SKIP_ASSERTIONS || offset >= start;
        assert SKIP_ASSERTIONS || offset < limit;

        return offset - start;
    }

    @Override
    public @NonNegative long start() {
        return start;
    }

    @Override
    public @NonNegative long readPosition() {
        return start();
    }

    /**
     * Acquires a lock on a region of the underlying file.
     * This method blocks until the lock has been acquired.
     *
     * @param position The starting byte position of the region to lock.
     * @param size     The number of bytes to lock, starting from the position.
     * @param shared   If {@code true}, the lock will be shared; otherwise, it will be exclusive.
     * @return A FileLock representing the lock on the specified region.
     * @throws IOException If an I/O error occurs while locking.
     * @see MappedFile#lock(long, long, boolean) for details on how the lock is acquired.
     */
    public FileLock lock(@NonNegative long position, @NonNegative long size, boolean shared) throws IOException {

        return mappedFile.lock(position, size, shared);
    }

    /**
     * Attempts to acquire a lock on a region of the underlying file.
     * This method does not block and returns immediately, either with a lock or with null if the lock could not be acquired.
     *
     * @param position The starting byte position of the region to lock.
     * @param size     The number of bytes to lock, starting from the position.
     * @param shared   If {@code true}, the lock will be shared; otherwise, it will be exclusive.
     * @return A FileLock representing the lock on the specified region or {@code null} if the lock could not be acquired.
     * @throws IOException If an I/O error occurs while trying to lock.
     * @see MappedFile#tryLock(long, long, boolean) for details on how the lock is attempted.
     */
    public FileLock tryLock(@NonNegative long position, @NonNegative long size, boolean shared) throws IOException {
        return mappedFile.tryLock(position, size, shared);
    }

    @NotNull
    @Override
    public MappedBytesStore zeroOut(@NonNegative long start, @NonNegative long end) {
        writeCheck.run();
        super.zeroOut(start, end);
        return this;
    }

    @Override
    public boolean compareAndSwapInt(@NonNegative long offset, int expected, int value)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        return super.compareAndSwapInt(offset, expected, value);
    }

    @Override
    public boolean compareAndSwapLong(@NonNegative long offset, long expected, long value)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        return super.compareAndSwapLong(offset, expected, value);
    }

    @NotNull
    @Override
    public MappedBytesStore writeByte(@NonNegative long offset, byte i8)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeByte(offset, i8);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeShort(@NonNegative long offset, short i16)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeShort(offset, i16);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeInt(@NonNegative long offset, int i32)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeInt(offset, i32);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeLong(@NonNegative long offset, long i64)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeLong(offset, i64);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeOrderedLong(@NonNegative long offset, long i)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeOrderedLong(offset, i);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeFloat(@NonNegative long offset, float f)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeFloat(offset, f);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeDouble(@NonNegative long offset, double d)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeDouble(offset, d);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeVolatileByte(@NonNegative long offset, byte i8)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeVolatileByte(offset, i8);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeVolatileShort(@NonNegative long offset, short i16)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeVolatileShort(offset, i16);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeVolatileInt(@NonNegative long offset, int i32)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeVolatileInt(offset, i32);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore writeVolatileLong(@NonNegative long offset, long i64)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.writeVolatileLong(offset, i64);
        return this;
    }

    @NotNull
    @Override
    public MappedBytesStore write(@NonNegative final long offsetInRDO,
                                  final byte[] byteArray,
                                  @NonNegative final int offset,
                                  @NonNegative final int length)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        // Parameter invariants are checked in the super method
        writeCheck.run();
        super.write(offsetInRDO, byteArray, offset, length);
        return this;
    }

    @Override
    public void write(@NonNegative long offsetInRDO, @NotNull ByteBuffer bytes, @NonNegative int offset, @NonNegative int length)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNull(bytes);
        writeCheck.run();
        super.write(offsetInRDO, bytes, offset, length);
    }

    @NotNull
    @Override
    public MappedBytesStore write(@NonNegative long writeOffset, @NotNull RandomDataInput bytes, @NonNegative long readOffset, @NonNegative long length)
            throws BufferOverflowException, BufferUnderflowException, ClosedIllegalStateException, ThreadingIllegalStateException {
        requireNonNegative(writeOffset);
        ReferenceCountedUtil.throwExceptionIfReleased(bytes);
        requireNonNegative(readOffset);
        requireNonNegative(length);
        throwExceptionIfReleased();
        writeCheck.run();
        super.write(writeOffset, bytes, readOffset, length);
        return this;
    }

    @Override
    public void write0(@NonNegative long offsetInRDO, @NotNull RandomDataInput bytes, @NonNegative long offset, @NonNegative long length)
            throws ClosedIllegalStateException {
        requireNonNull(bytes);
        writeCheck.run();
        super.write0(offsetInRDO, bytes, offset, length);
    }

    @Override
    public void nativeWrite(long address, @NonNegative long position, @NonNegative long size)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        super.nativeWrite(address, position, size);
    }

    @Override
    public long appendUtf8(@NonNegative long pos, char[] chars, @NonNegative int offset, @NonNegative int length)
            throws ClosedIllegalStateException, ThreadingIllegalStateException {
        writeCheck.run();
        return super.appendUtf8(pos, chars, offset, length);
    }

    /**
     * Syncs the mapped region to disk prior to release if required.
     */
    @Override
    protected void performRelease() {
        try {
            if (address != 0 && syncMode != SyncMode.NONE) {
                performMsync(0, safeLimit - start, syncMode());
            }
        } finally {
            // Failed flush must not leak the native mapping.
            try {
                if (retainedFileSync != null)
                    retainedFileSync.close();
            } catch (IOException e) {
                Jvm.warn().on(getClass(), "Failed to close retained file handle", e);
            } finally {
                super.performRelease();
            }
        }
    }

    @Override
    protected boolean canReleaseInBackground() {
        // Windows rename/recovery must not race a pending view flush or handle close.
        return !net.openhft.chronicle.core.OS.isWindows() && super.canReleaseInBackground();
    }

    /**
     * Syncs the ByteStore if required and performs the actual {@code msync} call.
     *
     * @param offset   the offset within the ByteStore from the start to sync, offset must be a multiple of 4K
     * @param length   the length to sync, length must be a multiple of 4K
     * @param syncMode the mode to sync
     */
    private boolean performMsync(@NonNegative long offset, long length, SyncMode syncMode) {
        if (syncMode == SyncMode.NONE || mappedFile.readOnly())
            return true;
        if (syncMode == SyncMode.SYNC)
            retainSyncHandle();
        long start0 = System.currentTimeMillis();
        boolean full = offset == 0;
        // Windows ASYNC uses a blocking view flush, without a file-handle force.
        int ret = net.openhft.chronicle.core.OS.isWindows()
                ? PosixAPI.posix().flushMappedView(address + offset, length)
                : PosixAPI.posix().msync(address + offset, length, syncMode.mSyncFlag());
        if (ret != 0)
            return reportFlushFailure("Mapped view flush failed (errno=" + PosixAPI.posix().lastError() + ")", null);
        if (net.openhft.chronicle.core.OS.isWindows() && syncMode == SyncMode.SYNC) {
            try {
                retainedFileSync.force();
            } catch (IOException e) {
                return reportFlushFailure("Mapped file force failed", e);
            }
        }
        long time0 = System.currentTimeMillis() - start0;
        if (time0 >= 200)
            Jvm.perf().on(getClass(), "Took " + time0 + " ms to " + syncMode + " " + mappedFile.file() + (full ? " (full)" : ""));
        return true;
    }

    private synchronized boolean reportFlushFailure(String message, Throwable cause) {
        if (!reportedFlushFailure) {
            reportedFlushFailure = true;
            Jvm.error().on(getClass(), message + ": " + mappedFile.file(), cause);
        }
        return false;
    }

    /**
     * @return the sync mode for this ByteStore
     */
    public SyncMode syncMode() {
        return syncMode == null ? SyncMode.NONE : syncMode;
    }

    /**
     * Set the sync mode for this ByteStore
     *
     * @param syncMode to use
     */
    public void syncMode(SyncMode syncMode) {
        if (syncMode == SyncMode.SYNC)
            retainSyncHandle();
        this.syncMode = syncMode;
    }

    private void retainSyncHandle() {
        if (net.openhft.chronicle.core.OS.isWindows() && !mappedFile.readOnly() && retainedFileSync == null) {
            try {
                retainedFileSync = PosixAPI.posix().retainFileSync(mappedFile.raf().getFD());
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    /**
     * Synchronise from the last complete page up to this position.
     *
     * @param position to sync with the syncMode()
     */
    public void syncUpTo(long position) {
        syncUpTo(position, this.syncMode);
    }

    /**
     * Synchronise from the last complete page up to this position.
     *
     * @param position to sync with the syncMode()
     * @param syncMode to use
     */
    public void syncUpTo(long position, SyncMode syncMode) {
        if (syncMode == SyncMode.NONE || address == 0 || refCount() <= 0)
            return;
        long positionFromStart = Math.min(limit, position) - start;
        long completedLength = syncMode == SyncMode.SYNC ? synchronousSyncLength : syncLength;
        if (positionFromStart <= completedLength)
            return;
        int mask = -pageSize;
        long pageEnd = (positionFromStart + pageSize - 1) & mask;
        long syncStart = completedLength & mask;
        final long length2 = pageEnd - syncStart;
        if (!performMsync(syncStart, length2, syncMode))
            return;
        syncLength = Math.max(syncLength, positionFromStart);
        if (syncMode == SyncMode.SYNC)
            synchronousSyncLength = positionFromStart;
    }

    /**
     * @return whether the requested position was reached, including a previous successful flush
     */
    public boolean trySyncUpTo(long position, SyncMode syncMode) {
        syncUpTo(position, syncMode);
        long completed = syncMode == SyncMode.SYNC ? synchronousSyncLength : syncLength;
        return syncMode == SyncMode.NONE || Math.min(limit, position) - start <= completed;
    }
}
