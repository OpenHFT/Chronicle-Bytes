/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.ChunkedMappedFile;
import net.openhft.chronicle.bytes.internal.ResourceReleaseTracker;
import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.ReferenceOwner;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class MappedFileReleaseCompletionTest extends BytesTestCommon {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void waitsForRetainedMappingAndIsolatesObservers() throws Exception {
        MappedFile file = MappedFile.mappedFile(temporaryFolder.newFile(), OS.pageSize(), 0);
        ReferenceOwner owner = ReferenceOwner.temporary("reader");
        MappedBytesStore mapping = file.acquireByteStore(owner, 0);
        CompletableFuture<Void> cancelled = file.releaseCompletion().toCompletableFuture();
        CompletableFuture<Void> observed = file.releaseCompletion().toCompletableFuture();
        cancelled.cancel(false);
        file.close();
        assertFalse("A live mapping is not physically released", observed.isDone());
        mapping.release(owner);
        observed.get(10, TimeUnit.SECONDS);
        file.releaseCompletion().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Test
    public void singleMappingReleasesItsOwnReservation() throws Exception {
        MappedFile file = MappedFile.ofSingle(temporaryFolder.newFile(), OS.pageSize(), false);
        ReferenceOwner owner = ReferenceOwner.temporary("reader");
        MappedBytesStore mapping = file.acquireByteStore(owner, 0);
        CompletableFuture<Void> observed = file.releaseCompletion().toCompletableFuture();
        file.close();
        assertFalse(observed.isDone());
        mapping.release(owner);
        observed.get(2, TimeUnit.SECONDS);
    }

    @Test
    public void fileCloseFailureIsNotReportedAsSuccess() throws Exception {
        ignoreException("Error closing mapped file");
        java.io.File path = temporaryFolder.newFile();
        IOException failure = new IOException("Injected descriptor close failure");
        RandomAccessFile raf = new RandomAccessFile(path, "rw") {
            @Override
            public void close() throws IOException {
                super.close();
                throw failure;
            }
        };
        MappedFile file = new ChunkedMappedFile(path, raf, OS.pageSize(), 0, OS.pageSize(), false);
        CompletableFuture<Void> observed = file.releaseCompletion().toCompletableFuture();
        file.close();
        try {
            observed.get(10, TimeUnit.SECONDS);
            fail("A suppressed close failure must reach the observer");
        } catch (ExecutionException expected) {
            assertSame(failure, expected.getCause());
        }
    }

    @Test
    public void failedMappingIsAggregatedAfterOtherResourcesRelease() throws Exception {
        ResourceReleaseTracker tracker = new ResourceReleaseTracker();
        tracker.acquired();
        tracker.acquired();
        CompletableFuture<Void> completion = tracker.completion().toCompletableFuture();
        IOException failure = new IOException("Injected unmap failure");
        tracker.released(failure);
        tracker.released(null);
        assertFalse(completion.isDone());
        tracker.released(null);
        try {
            completion.get(10, TimeUnit.SECONDS);
            fail("Unmap failure must be retained");
        } catch (ExecutionException expected) {
            assertSame(failure, expected.getCause());
        }
    }
}
