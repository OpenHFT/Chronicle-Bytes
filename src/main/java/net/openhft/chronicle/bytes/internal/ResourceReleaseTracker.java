/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes.internal;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Tracks a backing descriptor and its mappings without retaining released mappings. */
public final class ResourceReleaseTracker {
    private int outstanding = 1;
    private Throwable failure;
    private CompletableFuture<Void> completion;

    public synchronized void acquired() {
        if (outstanding == 0)
            throw new IllegalStateException("Resource already released");
        outstanding++;
    }

    public synchronized void recordFailure(Throwable error) {
        if (error == null) return;
        if (failure == null) failure = error;
        else if (failure != error) failure.addSuppressed(error);
    }

    public void released(Throwable error) {
        CompletableFuture<Void> notify;
        Throwable result;
        synchronized (this) {
            if (outstanding <= 0)
                throw new IllegalStateException("Duplicate resource release");
            recordFailure(error);
            --outstanding;
            notify = outstanding == 0 ? completion : null;
            result = failure;
        }
        complete(notify, result);
    }

    public CompletionStage<Void> completion() {
        CompletableFuture<Void> future;
        boolean released;
        Throwable result;
        synchronized (this) {
            if (completion == null)
                completion = new CompletableFuture<>();
            future = completion;
            released = outstanding == 0;
            result = failure;
        }
        if (released)
            complete(future, result);
        return future.thenApply(ignored -> null);
    }

    private static void complete(CompletableFuture<Void> future, Throwable failure) {
        if (future == null)
            return;
        if (failure == null)
            future.complete(null);
        else
            future.completeExceptionally(failure);
    }
}
