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
import net.openhft.chronicle.core.onoes.ExceptionHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.channels.FileLock;
import java.nio.channels.spi.AbstractInterruptibleChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static net.openhft.chronicle.core.io.Closeable.closeQuietly;
import static net.openhft.chronicle.core.util.Longs.*;

/**
 * Implementation of {@link MappedFile} that divides a file into multiple
 * potentially overlapping memory-mapped chunks. Only a subset of chunks may be
 * mapped at once allowing access to files larger than a single mapping.
 */
@SuppressWarnings("restriction")
public class ChunkedMappedFile extends MappedFile {
    private static final String INACCESSIBLE_OBJECT_EXCEPTION_CLASS =
            "java.lang.reflect.InaccessibleObjectException";
    private static volatile boolean interruptCloseDisableEncapsulated;

    @NotNull
    private final RandomAccessFile raf;
    private final FileChannel fileChannel;
    private final long chunkSize;
    private final long overlapSize;
    private final int pageSize;
    private final List<MappedBytesStore> stores = new ArrayList<>();
    private final long capacity;
    private long[] chunkCount = {0L};
    private SyncMode syncMode = DEFAULT_SYNC_MODE;

    public ChunkedMappedFile(@NotNull final File file,
                             @NotNull final RandomAccessFile raf,
                             @NonNegative final long chunkSize,
                             @NonNegative final long overlapSize,
                             @NonNegative final long capacity,
                             final boolean readOnly)
            throws IORuntimeException {
        this(file, raf, chunkSize, overlapSize, PageUtil.getPageSize(file.getAbsolutePath()), capacity, readOnly);
    }

    public ChunkedMappedFile(@NotNull final File file,
                             @NotNull final RandomAccessFile raf,
                             @NonNegative final long chunkSize,
                             @NonNegative final long overlapSize,
                             @Positive final int pageSize,
                             @NonNegative final long capacity,
                             final boolean readOnly)
            throws IORuntimeException {
        super(file, readOnly);

        validateArgs(chunkSize, overlapSize, pageSize, capacity);

        this.raf = raf;
        this.fileChannel = raf.getChannel();
        this.capacity = OS.mapAlign(capacity, pageSize);
        this.chunkSize = OS.mapAlign(chunkSize, pageSize);
        this.overlapSize = OS.mapAlign(overlapSize, pageSize);
        this.pageSize = pageSize;

        disableCloseOnInterrupt(getClass(), this.fileChannel);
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

    private void validateArgs(long chunkSize, long overlapSize, int pageSize, long capacity) {
        requireNonNegative(chunkSize);
        requireNonNegative(overlapSize);
        requirePositive(pageSize);
        requireNonNegative(capacity);
        if (this.overlapSize > this.chunkSize)
            throw new IllegalArgumentException("overlapSize cannot be greater than chunkSize");
    }

    /**
     * Not compatible with hugetlbfs
     */
    public static void warmup() {
        final List<Exception> errorsDuringWarmup = new ArrayList<>();
        ExceptionHandler error = Jvm.error().defaultHandler();
        ExceptionHandler warn = Jvm.warn().defaultHandler();
        ExceptionHandler debug = Jvm.debug().defaultHandler();
        ExceptionHandler perf = Jvm.perf().defaultHandler();

        try {
            Jvm.setExceptionHandlers(error, null, null, null);

            final Path path = Files.createTempDirectory("warmup");

            final File file = Files.createTempFile(path.toFile().toPath(), "delete_warming_up", "me").toFile();
            file.deleteOnExit();
            final long mapAlignment = OS.mapAlignment();
            final int chunks = 64;
            final int compileThreshold = Jvm.compileThreshold();
            for (int j = 0; j <= compileThreshold; j += chunks) {
                warmupChunks(errorsDuringWarmup, file, mapAlignment, chunks);
            }
            Thread.yield();
            IOTools.deleteDirWithFiles(path.toFile());
        } catch (IOException e) {
            Jvm.setExceptionHandlers(error, warn, debug, perf);
            Jvm.warn().on(ChunkedMappedFile.class, "Error during warmup", e);
        } finally {
            Jvm.setExceptionHandlers(error, warn, debug, perf);
            if (!errorsDuringWarmup.isEmpty())
                Jvm.warn().on(ChunkedMappedFile.class, errorsDuringWarmup.size() + " errors during warmup: " + errorsDuringWarmup);
        }
    }

    private static void warmupChunks(List<Exception> errorsDuringWarmup,
                                     File file,
                                     long mapAlignment,
                                     @NonNegative int chunks) {
        try {
            try (@NotNull RandomAccessFile raf = new CleaningRandomAccessFile(file, "rw")) {
                try (final ChunkedMappedFile mappedFile = new ChunkedMappedFile(file, raf, mapAlignment, 0, mapAlignment * chunks, false)) {
                    warmup0(mapAlignment, chunks, mappedFile);
                }
            }
            Thread.yield();
        } catch (Exception e) {
            errorsDuringWarmup.add(e);
        }
    }

    private static void warmup0(final long mapAlignment,
                                @NonNegative final int chunks,
                                @NotNull final ChunkedMappedFile mappedFile) throws ClosedIllegalStateException, ThreadingIllegalStateException {
        try {
            ReferenceOwner warmup = ReferenceOwner.temporary("warmup");
            for (int i = 0; i < chunks; i++) {
                mappedFile.acquireBytesForRead(warmup, i * mapAlignment)
                        .release(warmup);
                mappedFile.acquireBytesForWrite(warmup, i * mapAlignment)
                        .release(warmup);
            }
        } catch (BufferUnderflowException | IllegalArgumentException | IOException | IllegalStateException |
                 BufferOverflowException e) {
            throw new AssertionError(e);
        }
    }

    @NotNull
    public MappedBytesStore acquireByteStore(
            ReferenceOwner owner,
            @NonNegative final long position,
            BytesStore<?,?> oldByteStore,
            @NotNull final MappedBytesStoreFactory mappedBytesStoreFactory)
            throws IOException,
            IllegalArgumentException,
            ClosedIllegalStateException, ThreadingIllegalStateException {

        throwExceptionIfClosed();

        if (position < 0)
            throw new IORuntimeException("Attempt to access a negative position: " + position);
        final int chunk = (int) (position / chunkSize);

        final MappedBytesStore mbs;
        synchronized (stores) {
            while (stores.size() <= chunk)
                stores.add(null);
            mbs = stores.get(chunk);
        }
        if (mbs != null) {
            // don't reserve it again if we are already holding it.
            if (mbs == oldByteStore) {
                return mbs;
            }
            if (mbs.tryReserve(owner)) {
                return mbs;
            }
        }

        // It is important to perform this outside the synchronized block below, as this operation can take a while and can block a slow tailer.
        // from acquiring the next block
        resizeRafIfTooSmall(chunk);

        synchronized (stores) {

            // We are back, protected by synchronized, and need to
            // update our view on previous existence (we might have been stalled
            // for a long time since we last checked dues to resizing and another
            // thread might have added a MappedByteStore (very unlikely but still possible))
            final MappedBytesStore mbs1 = stores.get(chunk);
            if (mbs1 != null && mbs1.tryReserve(owner)) {
                return mbs1;
            }
            // *** THIS CAN TAKE A LONG TIME IF A RESIZE HAS TO OCCUR ***
            // let double check it to make sure no other thread change it in the meantime.
            // resize Raf If TooS mall

            final long mappedSize = chunkSize + overlapSize;
            final MapMode mode = readOnly() ? MapMode.READ_ONLY : MapMode.READ_WRITE;
            final long startOfMap = chunk * chunkSize;

            final long beginNs = System.nanoTime();

            throwExceptionIfClosed();

            final long address = OS.map(fileChannel, mode, startOfMap, mappedSize, pageSize);
            final MappedBytesStore mbs2 =
                    mappedBytesStoreFactory.create(owner, this, chunk * this.chunkSize, address, mappedSize, this.chunkSize, pageSize);
            boolean failed = true;
            Throwable primary = null;
            try {
                mbs2.syncMode(syncMode);
                failed = false;
            } catch (Throwable t) {
                primary = t;
                throw Jvm.rethrow(t);
            } finally {
                if (failed) {
                    // The store is not published yet; failed handle retention must unmap it.
                    try {
                        mbs2.release(owner);
                    } catch (Throwable releaseFailure) {
                        if (primary != null) {
                            if (primary != releaseFailure)
                                primary.addSuppressed(releaseFailure);
                        } else {
                            throw Jvm.rethrow(releaseFailure);
                        }
                    }
                }
            }
            if (RETAIN)
                mbs2.reserve(this);
            stores.set(chunk, mbs2);

            final long elapsedNs = System.nanoTime() - beginNs;
            if (newChunkListener != null)
                newChunkListener.onNewChunk(file().getPath(), chunk, elapsedNs / 1000);
            chunkCount[0]++;
            if (elapsedNs >= 2_000_000L)
                Jvm.perf().on(getClass(), "Took " + elapsedNs / 1_000_000L + " ms to add mapping for " + file());

            return mbs2;
        }
    }

    @Override
    public boolean trySyncUpTo(long position, SyncMode mode) throws IOException {
        throwExceptionIfClosed();
        if (position < 0 || position > actualSize())
            throw new IllegalArgumentException("Sync position outside current file: " + position);
        if (position == 0 || mode == SyncMode.NONE || readOnly())
            return true;
        final ReferenceOwner owner = ReferenceOwner.temporary("mapped-file-sync");
        final java.util.List<MappedBytesStore> retained = new java.util.ArrayList<>();
        try {
            synchronized (stores) {
                for (MappedBytesStore store : stores) {
                    if (store != null && store.start() < position && store.tryReserve(owner))
                        retained.add(store);
                }
            }
            boolean complete = true;
            for (MappedBytesStore store : retained)
                complete &= store.trySyncUpTo(position, mode);
            if (mode == SyncMode.SYNC)
                fileChannel.force(false);
            return complete;
        } finally {
            for (MappedBytesStore store : retained)
                store.release(owner);
        }
    }

    @Override
    public void syncMode(SyncMode syncMode) {
        synchronized (stores) {
            for (MappedBytesStore store : stores) {
                if (store != null)
                    store.syncMode(syncMode);
            }
        }
        this.syncMode = syncMode;
    }

    @SuppressWarnings("try")
    private void resizeRafIfTooSmall(@NonNegative final int chunk)
            throws IOException {
        Jvm.safepoint();

        final long minSize = (chunk + 1L) * chunkSize + overlapSize;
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

    protected void performRelease() {
        try {
            synchronized (stores) {
                for (int i = 0; i < stores.size(); i++) {
                    final MappedBytesStore mbs = stores.get(i);
                    if (mbs != null && RETAIN) {
                        // this MappedFile is the only referrer to the MappedBytesStore at this point,
                        // so ensure that it is released
                        try {
                            mbs.release(this);
                        } catch (ClosedIllegalStateException e) {
                            Jvm.debug().on(getClass(), e);
                        }
                    }
                    // Dereference released entities
                    stores.set(i, null);
                }
            }
        } finally {
            closeQuietly(raf);
            setClosed();
        }
    }

    @NotNull
    public String referenceCounts() {
        @NotNull final StringBuilder sb = new StringBuilder();
        sb.append("refCount: ").append(refCount());
        for (@Nullable final MappedBytesStore mbs : stores) {
            long count = 0;
            if (mbs != null)
                count = mbs.refCount();
            sb.append(", ").append(count);
        }
        return sb.toString();
    }

    public long capacity() {
        return capacity;
    }

    public long chunkSize() {
        return chunkSize;
    }

    public long overlapSize() {
        return overlapSize;
    }

    @Override
    public NewChunkListener getNewChunkListener() {
        return newChunkListener;
    }

    @Override
    public void setNewChunkListener(final NewChunkListener listener) {
        this.newChunkListener = listener;
    }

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

    @NotNull
    public RandomAccessFile raf() {
        return raf;
    }

    /**
     * This finalize() is used to detect when a component is not released deterministically. It is not required to be run, but provides a warning
     */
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
     * Calls lock on the underlying file channel
     */
    public FileLock lock(long position, @NonNegative long size, boolean shared) throws IOException {
        return fileChannel.lock(position, size, shared);
    }

    /**
     * Calls tryLock on the underlying file channel
     */
    public FileLock tryLock(@NonNegative long position, @NonNegative long size, boolean shared) throws IOException {
        return fileChannel.tryLock(position, size, shared);
    }

    public long chunkCount() {
        return chunkCount[0];
    }

    public void chunkCount(long[] chunkCount) {
        this.chunkCount = chunkCount;
    }

    @Override
    public MappedBytes createBytesFor() throws ClosedIllegalStateException {
        return new ChunkedMappedBytes(this);
    }
}
