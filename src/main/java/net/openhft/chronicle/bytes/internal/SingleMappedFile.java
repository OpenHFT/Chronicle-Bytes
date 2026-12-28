/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import net.openhft.chronicle.bytes.*;
import net.openhft.chronicle.bytes.domestic.ReentrantFileLock;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.annotation.NonNegative;
import net.openhft.chronicle.core.annotation.Positive;
import net.openhft.chronicle.core.io.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.channels.FileLock;
import java.nio.channels.spi.AbstractInterruptibleChannel;

import static net.openhft.chronicle.core.io.Closeable.closeQuietly;

/**
 * {@link MappedFile} implementation that maps the entire file as one contiguous
 * region with no chunking or overlap. This keeps address arithmetic simple and
 * avoids remapping costs, making it suitable for smaller files that fit
 * comfortably in process address space. The class owns the backing
 * {@link RandomAccessFile} and {@link FileChannel}, applies platform-aware
 * page sizing, and coordinates locking via {@link ReentrantFileLock} when
 * required. Instances are {@link ReferenceCounted} through their
 * {@link MappedBytesStore} and must be closed to unmap native resources.
 */
@SuppressWarnings({"rawtypes", "restriction"})
public class SingleMappedFile extends MappedFile {
    private static final String INACCESSIBLE_OBJECT_EXCEPTION_CLASS =
            "java.lang.reflect.InaccessibleObjectException";
    private static volatile boolean interruptCloseDisableEncapsulated;

    /**
     * The RandomAccessFile for this mapped file
     */
    @NotNull
    private final RandomAccessFile raf;

    /**
     * The FileChannel for this mapped file
     */
    private final FileChannel fileChannel;

    /**
     * The MappedBytesStore for this mapped file
     */
    private final MappedBytesStore store;

    /**
     * The capacity of this mapped file
     */
    private final long capacity;

    /**
     * Constructs a new SingleMappedFile with specified parameters, creating a
     * mapping for the entire {@code file}.
     *
     * @param file     the file to be mapped.
     * @param raf      the RandomAccessFile associated with the file.
     * @param capacity the capacity of the mapped file.
     * @param readOnly if the file is read-only.
     * @throws IORuntimeException if any I/O error occurs.
     */
    @SuppressWarnings("this-escape")
    public SingleMappedFile(@NotNull final File file,
                            @NotNull final RandomAccessFile raf,
                            @NonNegative final long capacity,
                            @Positive final int pageSize,
                            final boolean readOnly)
            throws IORuntimeException {
        super(file, readOnly);

        this.raf = raf;
        this.fileChannel = raf.getChannel();
        this.capacity = OS.mapAlign(capacity, PageUtil.getPageSize(file.getAbsolutePath()));

        final MapMode mode = readOnly() ? MapMode.READ_ONLY : MapMode.READ_WRITE;

        final long beginNs = System.nanoTime();
        boolean ok = false;
        try {
            disableCloseOnInterrupt(getClass(), this.fileChannel);

            resizeRafIfTooSmall(this.capacity);
            final long address = OS.map(fileChannel, mode, 0, this.capacity, pageSize);
            final MappedBytesStore mbs2 = MappedBytesStore.create(this, this, 0, address, this.capacity, this.capacity, pageSize);
            mbs2.syncMode(DEFAULT_SYNC_MODE);

            final long elapsedNs = System.nanoTime() - beginNs;
            if (newChunkListener != null)
                newChunkListener.onNewChunk(file().getPath(), 0, elapsedNs / 1000);
            if (elapsedNs >= 2_000_000L)
                Jvm.perf().on(getClass(), "Took " + elapsedNs / 1_000_000L + " ms to add mapping for " + file());

            store = mbs2;

            ok = true;

        } catch (IOException ioe) {
            throw new IORuntimeException(ioe);

        } finally {
            if (!ok)
                close();
        }
    }

    static void disableCloseOnInterrupt(@NotNull final Class<?> callerClass,
                                        @NotNull final FileChannel fc) {
        if (!Jvm.isJava9Plus()) {
            Jvm.doNotCloseOnInterrupt(callerClass, fc);
            return;
        }
        if (interruptCloseDisableEncapsulated) {
            return;
        }
        try {
            final Field interruptorField =
                    AbstractInterruptibleChannel.class.getDeclaredField("interruptor");
            Jvm.setAccessible(interruptorField);
            interruptorField.get(fc);
            Jvm.doNotCloseOnInterrupt(callerClass, fc);
        } catch (IllegalAccessException e) {
            if (!trySetChannelUninterruptible(fc)) {
                handleInterruptDisableFailure(callerClass, e);
            }
        } catch (NoSuchFieldException | RuntimeException | AssertionError e) {
            handleInterruptDisableFailure(callerClass, e);
        }
    }

    private static boolean trySetChannelUninterruptible(@NotNull final FileChannel fc) {
        try {
            final Method method = fc.getClass().getMethod("setUninterruptible");
            Jvm.setAccessible(method);
            method.invoke(fc);
            return true;
        } catch (InvocationTargetException e) {
            final Throwable target = e.getTargetException();
            throw Jvm.rethrow(target != null ? target : e);
        } catch (NoSuchMethodException | IllegalAccessException | RuntimeException | AssertionError e) {
            return false;
        }
    }

    static void handleInterruptDisableFailure(@NotNull final Class<?> callerClass,
                                              @NotNull final Throwable failure) {
        if (isModuleEncapsulationFailure(failure)) {
            if (!interruptCloseDisableEncapsulated) {
                interruptCloseDisableEncapsulated = true;
                Jvm.debug().on(callerClass, "Couldn't disable close on interrupt", failure);
            }
            return;
        }
        Jvm.warn().on(callerClass, "Couldn't disable close on interrupt", failure);
    }

    static boolean isModuleEncapsulationFailure(@Nullable final Throwable failure) {
        for (Throwable cur = failure; cur != null; cur = cur.getCause()) {
            if (cur instanceof IllegalAccessException
                    || INACCESSIBLE_OBJECT_EXCEPTION_CLASS.equals(cur.getClass().getName())) {
                return true;
            }
        }
        return false;
    }

    static boolean isInterruptCloseDisableEncapsulated() {
        return interruptCloseDisableEncapsulated;
    }

    static void resetInterruptCloseDisableEncapsulatedForTesting() {
        interruptCloseDisableEncapsulated = false;
    }

    public SingleMappedFile(@NotNull final File file,
                            @NotNull final RandomAccessFile raf,
                            @NonNegative final long capacity,
                            final boolean readOnly)
            throws IORuntimeException {
        this(file, raf, capacity, PageUtil.getPageSize(file.getAbsolutePath()),readOnly);
    }
    /**
     * Sets the synchronization mode for the underlying MappedBytesStore
     *
     * @param syncMode The synchronization mode to set
     */
    @Override
    public boolean trySyncUpTo(long position, SyncMode mode) throws IOException {
        throwExceptionIfClosed();
        if (position < 0 || position > actualSize())
            throw new IllegalArgumentException("Sync position outside current file: " + position);
        if (position == 0 || mode == SyncMode.NONE || readOnly())
            return true;
        final ReferenceOwner owner = ReferenceOwner.temporary("mapped-file-sync");
        store.reserve(owner);
        try {
            boolean complete = store.trySyncUpTo(position, mode);
            if (mode == SyncMode.SYNC)
                fileChannel.force(false);
            return complete;
        } finally {
            store.release(owner);
        }
    }

    @Override
    public void syncMode(SyncMode syncMode) {
        store.syncMode(syncMode);
    }

    /**
     * Acquires the MappedBytesStore at the specified position
     *
     * @param owner                   The owner of the MappedBytesStore
     * @param position                The position to acquire
     * @param oldByteStore            The old byte store
     * @param mappedBytesStoreFactory The factory to use when creating new MappedBytesStore
     * @return The MappedBytesStore at the specified position
     * @throws IllegalArgumentException       If position is not zero
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    @NotNull
    public MappedBytesStore acquireByteStore(
            ReferenceOwner owner,
            @NonNegative final long position,
            BytesStore<?,?> oldByteStore,
            @NotNull final MappedBytesStoreFactory mappedBytesStoreFactory)
            throws IllegalArgumentException, ClosedIllegalStateException, ThreadingIllegalStateException {

        if (position != 0)
            throw new IllegalArgumentException();
        store.reserve(owner);
        return store;
    }

    /**
     * Ensures {@link RandomAccessFile#length()} is at least {@code minSize}.
     * Synchronises on the file's canonical path to coordinate with other
     * processes.
     */
    @SuppressWarnings("try")
    private void resizeRafIfTooSmall(@NonNegative final long minSize)
            throws IOException {
        Jvm.safepoint();

        long size = fileChannel.size();
        Jvm.safepoint();
        if (size >= minSize || readOnly())
            return;

        // handle a possible race condition between processes.
        try {
            // A single JVM cannot lock a distinct canonical file more than once.

            // We might have several MappedFile objects that maps to
            // the same underlying file (possibly via hard or soft links)
            // so we use the canonical path as a lock key

            // Ensure exclusivity for any and all MappedFile objects handling
            // the same canonical file.
            synchronized (internalizedToken()) {
                size = fileChannel.size();
                if (size < minSize) {
                    final long beginNs = System.nanoTime();
                    try (FileLock ignore = ReentrantFileLock.lock(file(), fileChannel)) {
                        size = fileChannel.size();
                        if (size < minSize) {
                            Jvm.safepoint();
                            raf.setLength(minSize);
                            Jvm.safepoint();
                        }
                    }
                    final long elapsedNs = System.nanoTime() - beginNs;
                    if (elapsedNs >= 1_000_000L) {
                        Jvm.perf().on(getClass(), "Took " + elapsedNs / 1000L + " us to grow file " + file());
                    }
                }
            }
        } catch (IOException ioe) {
            throw new IOException("Failed to resize to " + minSize, ioe);
        }
    }

    /**
     * Releases the single {@link MappedBytesStore} and closes the underlying
     * {@link RandomAccessFile}.
     */
    @Override
    protected void performRelease() {
        try {
            final MappedBytesStore mbs = store;
            if (mbs != null) {
                // This file always owns a reservation in the single store, regardless of chunk retention.
                // Other owners may keep the mapping alive after this file closes.
                try {
                    mbs.release(this);
                } catch (ClosedIllegalStateException e) {
                    Jvm.debug().on(getClass(), e);
                }
            }
        } finally {
            closeQuietly(raf);
            setClosed();
        }
    }

    /**
     * Returns a string representing the reference counts of this mapped file and its store
     *
     * @return A string representing the reference counts
     */
    @NotNull
    public String referenceCounts() {
        @NotNull final StringBuilder sb = new StringBuilder();
        sb.append("refCount: ").append(refCount());
        @Nullable final MappedBytesStore mbs = store;
        long count = 0;
        if (mbs != null)
            count = mbs.refCount();
        sb.append(", ").append(count);

        return sb.toString();
    }

    /**
     * Returns the capacity of this mapped file
     *
     * @return The capacity of this mapped file
     */
    public long capacity() {
        return capacity;
    }

    /**
     * @return capacity of the single mapping
     */
    public long chunkSize() {
        return capacity;
    }

    /**
     * @return always {@code 0} as no overlap is used
     */
    public long overlapSize() {
        return 0;
    }

    @Override
    public NewChunkListener getNewChunkListener() {
        return newChunkListener;
    }

    @Override
    public void setNewChunkListener(final NewChunkListener listener) {
        this.newChunkListener = listener;
    }

    /**
     * Returns the actual size of this mapped file
     *
     * @return The actual size of this mapped file
     * @throws IORuntimeException             If an I/O error occurs
     * @throws ClosedIllegalStateException    If the resource has been released or closed.
     * @throws ThreadingIllegalStateException If this resource was accessed by multiple threads in an unsafe way
     */
    public long actualSize()
            throws IORuntimeException, IllegalStateException {

        boolean interrupted = Thread.interrupted();
        try {
            return fileChannelSize();

            // this was seen once deep in the JVM.
        } catch (ArrayIndexOutOfBoundsException aiooe) {
            // try again.
            return actualSize();

        } catch (ClosedByInterruptException cbie) {
            close();
            interrupted = true;
            throw new ClosedIllegalStateException("FileChannel closed", cbie);

        } catch (IOException e) {
            final boolean open = fileChannel.isOpen();
            if (open) {
                throw new IORuntimeException(e);
            } else {
                close();
                throw new IllegalStateException(e);
            }
        } finally {
            if (interrupted)
                Thread.currentThread().interrupt();
        }
    }

    private long fileChannelSize()
            throws IOException, ArrayIndexOutOfBoundsException {
        return fileChannel.size();
    }

    /**
     * Returns the RandomAccessFile of this mapped file
     *
     * @return The RandomAccessFile of this mapped file
     */
    @NotNull
    public RandomAccessFile raf() {
        return raf;
    }

    /**
     * This finalize() is used to detect when a component is not released deterministically. It is not required to be run, but provides a warning
     */
    // Java 8 leak diagnostics still require finalization; normal ownership releases deterministically.
    @SuppressWarnings("java:S5738")
    @Override
    protected void finalize()
            throws Throwable {
        warnAndReleaseIfNotReleased();
        super.finalize();
    }

    @Override
    protected boolean threadSafetyCheck(boolean isUsed) {
        // component is thread-safe
        return true;
    }

    /**
     * Locks a region of this mapped file
     *
     * @param position The position at which to start the locked region
     * @param size     The size of the locked region
     * @param shared   Whether the lock is shared
     * @return A lock object representing the locked region
     * @throws IOException If an I/O error occurs
     */
    public FileLock lock(@NonNegative long position, @NonNegative long size, boolean shared) throws IOException {
        return fileChannel.lock(position, size, shared);
    }

    /**
     * Attempts to lock a region of this mapped file
     *
     * @param position The position at which to start the locked region
     * @param size     The size of the locked region
     * @param shared   Whether the lock is shared
     * @return A lock object representing the locked region, or null if the region cannot be locked
     * @throws IOException If an I/O error occurs
     */
    public FileLock tryLock(@NonNegative long position, @NonNegative long size, boolean shared) throws IOException {
        return fileChannel.tryLock(position, size, shared);
    }

    /**
     * Returns the number of chunks in this mapped file
     *
     * @return The number of chunks in this mapped file
     */
    public long chunkCount() {
        return 1;
    }

    /**
     * Fills the provided array with the number of chunks in this mapped file
     *
     * @param chunkCount The array to fill
     */
    public void chunkCount(long[] chunkCount) {
        chunkCount[0] = 1;
    }

    /**
     * Creates a new SingleMappedBytes for this mapped file
     *
     * @return A new SingleMappedBytes
     */
    @Override
    public MappedBytes createBytesFor() {
        return new SingleMappedBytes(this);
    }

    @Override
    public void unmonitor() {
        super.unmonitor();
        Monitorable.unmonitor(store);
    }
}
