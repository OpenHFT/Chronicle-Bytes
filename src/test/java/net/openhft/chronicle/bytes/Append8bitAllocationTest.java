/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.SingleMappedBytes;
import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.io.ReferenceOwner;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.lang.management.ManagementFactory;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Checks that {@code append8bit(String)} to native memory does not allocate in a JVM started without
 * {@code --add-opens} or {@code --add-exports}. The build passes these flags to every test JVM, so the
 * check runs in a separate one.
 */
public class Append8bitAllocationTest extends BytesTestCommon {

    @Test
    public void appendsToDirectBytesWithoutAllocatingWhenJdkInternalsAreClosed() throws Exception {
        runAppender("direct");
    }

    @Test
    public void appendsToMappedBytesWithoutAllocatingWhenJdkInternalsAreClosed() throws Exception {
        runAppender("mapped");
    }

    private static void runAppender(String type) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                Paths.get(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                Appender.class.getName(), type);
        // These variables could open the JDK internals again.
        builder.environment().remove("JAVA_TOOL_OPTIONS");
        builder.environment().remove("JDK_JAVA_OPTIONS");
        Process process = builder.redirectErrorStream(true).start();
        process.getOutputStream().close();
        String output = readFully(process.getInputStream());

        assertEquals(output, 0, process.waitFor());
        assertTrue(output, output.contains("APPENDED"));
    }

    private static String readFully(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int read; (read = in.read(buffer)) > 0; )
            out.write(buffer, 0, read);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    public static class Appender {
        private static final int CALLS = 20_000;
        private static final int CAPACITY = 4096;

        public static void main(String[] args) {
            StringBuilder latin1 = new StringBuilder();
            for (char c = 0; c < 256; c++)
                latin1.append(c);
            String text = latin1.toString();

            Bytes<?> direct = Bytes.allocateDirect(CAPACITY);
            boolean mapped = "mapped".equals(args[0]);
            Bytes<?> bytes = mapped
                    ? new SingleMappedBytes(new DirectMemoryMappedFile(direct.addressForRead(0)))
                    : direct;
            append(bytes, text);
            long before = allocatedBytes();
            append(bytes, text);
            long allocated = allocatedBytes() - before;

            for (int i = 0; i < 256; i++)
                if (bytes.readUnsignedByte(i) != i)
                    throw new AssertionError("Wrong byte for char " + i + ": " + bytes.readUnsignedByte(i));
            // Java 9 to 15 allow access to the JDK internals by default, so they are only closed from Java 16.
            if (mapped && Jvm.isJava9Plus() && Jvm.maxDirectMemory() == 0) {
                bytes.clear().append8bit("a\u4e2db");
                if (bytes.readUnsignedByte(1) != '?' || bytes.readUnsignedByte(2) != 'b')
                    throw new AssertionError("Wrong bytes for a char above 255");
            }
            direct.releaseLast();
            // Allow for the measurement itself. One copy of the text for each call would be over 5 MB.
            if (allocated >= CALLS)
                throw new AssertionError(allocated + " bytes allocated by " + CALLS + " calls");
            System.out.println("APPENDED");
        }

        private static void append(Bytes<?> bytes, String text) {
            for (int i = 0; i < CALLS; i++)
                bytes.clear().append8bit(text);
        }

        @SuppressWarnings("deprecation") // Thread.getId(), whose replacement needs Java 19
        private static long allocatedBytes() {
            return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean())
                    .getThreadAllocatedBytes(Thread.currentThread().getId());
        }
    }

    /**
     * Presents direct memory as a mapped file. Chronicle Core cannot map a real file when the JDK internals are
     * closed, unless an application supplies its own memory provider. The memory is not freed: the JVM exits.
     */
    private static class DirectMemoryMappedFile extends MappedFile {
        private final MappedBytesStore store;

        DirectMemoryMappedFile(long address) {
            super(new File("unused"), false);
            store = MappedBytesStore.create(this, this, 0, address, Appender.CAPACITY, Appender.CAPACITY, Appender.CAPACITY);
        }

        @NotNull
        @Override
        public MappedBytesStore acquireByteStore(ReferenceOwner owner, long position, BytesStore<?, ?> oldByteStore,
                                                 @NotNull MappedBytesStoreFactory mappedBytesStoreFactory) {
            store.reserve(owner);
            return store;
        }

        @Override
        public long capacity() {
            return Appender.CAPACITY;
        }

        @Override
        public long chunkSize() {
            return Appender.CAPACITY;
        }

        @Override
        public long overlapSize() {
            return 0;
        }

        @Override
        public long actualSize() {
            return Appender.CAPACITY;
        }

        @Override
        public long chunkCount() {
            return 1;
        }

        @Override
        public void chunkCount(long[] chunkCount) {
            chunkCount[0] = 1;
        }

        @Override
        public MappedBytes createBytesFor() {
            return new SingleMappedBytes(this);
        }

        @Override
        public String referenceCounts() {
            return "";
        }

        @Override
        public void syncMode(SyncMode syncMode) {
            // nothing to sync
        }

        @Override
        public NewChunkListener getNewChunkListener() {
            return null;
        }

        @Override
        public void setNewChunkListener(NewChunkListener listener) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RandomAccessFile raf() {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileLock lock(long position, long size, boolean shared) {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileLock tryLock(long position, long size, boolean shared) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void performRelease() {
            // the JVM exits instead
        }
    }
}
