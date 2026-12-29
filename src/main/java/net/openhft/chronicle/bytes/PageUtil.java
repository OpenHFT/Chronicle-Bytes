/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.annotation.Positive;
import org.jetbrains.annotations.NotNull;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.text.MessageFormat.format;

/**
 * Utility to determine page size for memory mapping, aware of hugetlbfs mounts.
 */
public final class PageUtil {

    /**
     * assumed page size when no explicit value is found
     */
    public static final int DEFAULT_HUGE_PAGE_SIZE = 2 * 1024 * 1024;

    private static final Pattern PAGE_SIZE_PATTERN = Pattern.compile("pagesize=([0-9]+)([KkMmGg])");
    private static final TrieNode root = new TrieNode();

    static {
        if (OS.isLinux()) {
            List<String> mounts = readMountInfo("/proc/self/mountinfo");
            for (String mount : mounts) {
                if (mount.contains("hugetlbfs")) {
                    int size = parsePageSize(mount);
                    String path = parseMountPoint(mount);
                    insert(path, size);
                }
            }
        }
    }

    static List<String> readMountInfo(String path) {
        // Use FileInputStream rather than Files.readAllLines (which opens an InterruptibleChannel)
        // so first class init on an interrupted thread does not throw ClosedByInterruptException,
        // clear the interrupt flag, or permanently cache an empty hugetlbfs table.
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(path), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                lines.add(line);
            }
            return lines;
        } catch (IOException e) {
            Jvm.warn().on(PageUtil.class, format("Error reading ''{0}'': {1}", path, e.getMessage()), e);
            return Collections.emptyList();
        }
    }

    /**
     * Parses the {@code pagesize=<n><K|M|G>} option of a hugetlbfs mount line.
     * <p>
     * The size is computed in {@code long} arithmetic. A size that does not fit in a positive {@code int}
     * (for example {@code pagesize=2G} or {@code pagesize=16G}) cannot be represented by {@link #getPageSize(String)},
     * so a warning is logged and {@code 0} is returned, which makes {@link #getPageSize(String)} fall back to
     * {@link OS#defaultOsPageSize()} for that mount.
     *
     * @param mount a line of {@code /proc/self/mountinfo}
     * @return the page size in bytes, {@code 0} if it is not supported, or {@link #DEFAULT_HUGE_PAGE_SIZE}
     * if the line has no {@code pagesize} option
     */
    static int parsePageSize(String mount) {
        Matcher matcher = PAGE_SIZE_PATTERN.matcher(mount);
        if (matcher.find()) {
            try {
                long size = Math.multiplyExact(Long.parseLong(matcher.group(1)), mult(matcher.group(2)));
                if (size > 0 && size <= Integer.MAX_VALUE)
                    return (int) size;
            } catch (NumberFormatException | ArithmeticException e) {
                // too large for a long, reported below
            }
            Jvm.warn().on(PageUtil.class, format("Unsupported hugetlbfs pagesize={0}{1}: outside the supported positive int range, using the OS default page size",
                    matcher.group(1), matcher.group(2)));
            return 0;
        }
        return DEFAULT_HUGE_PAGE_SIZE;
    }

    private static long mult(String s) {
        if (s.equalsIgnoreCase("K"))
            return 1L << 10;
        if (s.equalsIgnoreCase("G"))
            return 1L << 30;

        return 1L << 20;
    }

    static String parseMountPoint(String line) {
        String[] parts = line.split("\\s+");
        assert parts[4].matches("^\\S+$");
        return parts[4];
    }

    static void insert(String path, int size) {
        TrieNode curr = root;
        for (String dir : path.split("/")) {
            if (dir.isEmpty()) continue;
            curr.childs.putIfAbsent(dir, new TrieNode());
            curr = curr.childs.get(dir);
        }
        curr.isLeaf = true;
        curr.pageSize = size;
        Jvm.perf().on(PageUtil.class, format("Found pageSize={0} for mount point ''{1}''", size, path));
    }

    /**
     * Returns page size obtained from auto-scanned hugetlbfs mount points
     * or OS default page size for a given absolute file path
     *
     * @param absolutePath file path
     */
    @Positive
    public static int getPageSize(@NotNull String absolutePath) {
        if (OS.isLinux()) {
            String[] dirs = absolutePath.split("/");
            TrieNode curr = root;
            for (int i = 0; i < dirs.length && curr != null && !curr.isLeaf; i++) {
                if (dirs[i].isEmpty()) continue;
                curr = curr.childs.get(dirs[i]);
            }
            if (curr != null && curr.isLeaf && curr.pageSize != 0)
                return curr.pageSize;
        }
        return OS.defaultOsPageSize();
    }

    /**
     * Whether given file is located on hugetlbfs
     *
     * @param absolutePath file path
     * @return true if file is located on hugetlbfs
     */
    public static boolean isHugePage(@NotNull String absolutePath) {
        return OS.isLinux() && getPageSize(absolutePath) != OS.defaultOsPageSize();
    }

    static class TrieNode {
        boolean isLeaf = false;
        final Map<String, TrieNode> childs = new HashMap<>();

        int pageSize;
    }
}
