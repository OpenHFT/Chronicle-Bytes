/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.bytes.internal.NativeBytesStore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MoveLongMaxCrashTest extends BytesTestCommon {

    @Rule
    public final TemporaryFolder tmpDir = new TemporaryFolder();

    private static List<String> childJvmFlags() {
        List<String> flags = new ArrayList<>();
        for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (arg.startsWith("--add-opens") || arg.startsWith("--add-exports")
                    || arg.startsWith("--add-reads") || arg.startsWith("--enable-native-access")
                    || arg.startsWith("--sun-misc-unsafe-memory-access")) {
                flags.add(arg);
            }
        }
        String spec = System.getProperty("java.specification.version", "1.8");
        if (!spec.startsWith("1.") && flags.isEmpty()) {
            flags.addAll(Arrays.asList(
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.nio=ALL-UNNAMED",
                    "--add-opens=java.base/java.nio.channels.spi=ALL-UNNAMED",
                    "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
                    "--add-exports=java.base/jdk.internal.ref=ALL-UNNAMED",
                    "--add-exports=java.base/sun.nio.ch=ALL-UNNAMED"
            ));
        }
        return flags;
    }

    private static void runInChild(String mode, String path) throws Exception {
        String javaBin = new File(System.getProperty("java.home"), "bin/java").getAbsolutePath();
        String cp = System.getProperty("java.class.path");
        List<String> cmd = new ArrayList<>();
        cmd.add(javaBin);
        cmd.add("-Xmx256m");
        cmd.addAll(childJvmFlags());
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(MoveLongMaxChild.class.getName());
        cmd.add(mode);
        cmd.add(path);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        int exit = p.waitFor();
        assertEquals("Child crashed/failed mode=" + mode + " exit=" + exit + " output:\n" + sb, 0, exit);
        assertTrue("Missing OK marker:\n" + sb, sb.toString().contains("OK:" + mode));
    }

    @Test
    public void nativeStoreMoveRejectsLongMaxWithoutCrashing() throws Exception {
        runInChild("native-store", "");
    }

    @Test
    public void elasticDirectMoveNearLongMaxRejectsWithoutCrashing() throws Exception {
        runInChild("elastic-direct", "");
    }

    @Test
    public void chunkedMappedMoveNearLongMaxRejectsWithoutCrashing() throws Exception {
        runInChild("chunked-mapped", new File(tmpDir.newFolder(), "mapped.dat").getAbsolutePath());
    }

    @Test
    public void invalidMappedMoveDoesNotExtendFileOrMapNewChunk() throws Exception {
        File file = new File(tmpDir.newFolder(), "no-map.dat");
        MappedBytes b = MappedBytes.mappedBytes(file, 4096, 4096);
        try {
            long initialChunks = b.mappedFile().chunkCount();
            long initialLength = file.length();
            // Invalid from beyond chunk capacity, and invalid to beyond chunk capacity (which would map chunk 2 if ensureCapacity ran first!)
            MoveLongMaxChild.expectReject(() -> b.move(Long.MAX_VALUE - 4, 0, 4));
            MoveLongMaxChild.expectReject(() -> b.move(Long.MAX_VALUE - 4, 8192, 4));
            MoveLongMaxChild.expectReject(() -> b.move(0, 8192, 4));
            MoveLongMaxChild.expectReject(() -> b.move(0, Long.MAX_VALUE - 4, 4));
            assertEquals("invalid move must not map extra chunks", initialChunks, b.mappedFile().chunkCount());
            assertEquals("invalid move must not grow backing file", initialLength, file.length());
        } finally {
            b.releaseLast();
        }
    }

    public static class MoveLongMaxChild {
        public static void main(String[] args) throws Exception {
            String mode = args[0];
            if ("native-store".equals(mode)) {
                NativeBytesStore<Void> store = NativeBytesStore.nativeStoreWithFixedCapacity(64);
                try {
                    expectReject(() -> store.move(Long.MAX_VALUE - 4, 0, 4));
                    expectReject(() -> store.move(0, Long.MAX_VALUE - 4, 4));
                    expectReject(() -> store.move(60, 0, 8));
                    expectReject(() -> store.move(0, 60, 8));
                } finally {
                    store.releaseLast();
                }
            } else if ("elastic-direct".equals(mode)) {
                Bytes<Void> b = Bytes.allocateElasticDirect(64);
                try {
                    expectReject(() -> b.move(Long.MAX_VALUE - 4, 0, 4));
                    expectReject(() -> b.move(0, Long.MAX_VALUE - 4, 4));
                } finally {
                    b.releaseLast();
                }
            } else if ("chunked-mapped".equals(mode)) {
                MappedBytes b = MappedBytes.mappedBytes(new File(args[1]), 4096, 4096);
                try {
                    expectReject(() -> b.move(Long.MAX_VALUE - 4, 0, 4));
                    expectReject(() -> b.move(0, Long.MAX_VALUE - 4, 4));
                } finally {
                    b.releaseLast();
                }
            }
            System.out.println("OK:" + mode);
        }

        static void expectReject(Runnable r) {
            try {
                r.run();
            } catch (IllegalArgumentException | ArithmeticException | BufferOverflowException | BufferUnderflowException | IllegalStateException expected) {
                return;
            }
            throw new AssertionError("Expected rejection exception");
        }
    }
}
