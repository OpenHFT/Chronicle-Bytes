/*
 * Copyright 2013-2025 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.bytes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * hugetlbfs page sizes that do not fit in an int must not wrap to a negative or
 * zero value silently, nor fall back to the 2 MiB default.
 */
class PageUtilPageSizeOverflowTest extends BytesTestCommon {

    private static String mount(String pageSize) {
        return "1110 162 0:61 / /mnt/huge rw,relatime shared:591 - hugetlbfs nodev rw,seclabel,pagesize=" + pageSize + ",size=68719476";
    }

    @ParameterizedTest
    @ValueSource(strings = {"2G", "2048M", "4G", "16G", "16777216K", "3000000000K", "99999999999999999999G"})
    void pageSizeTooLargeForIntIsRejectedWithWarning(String pageSize) {
        expectException("Unsupported hugetlbfs pagesize=" + pageSize);
        assertEquals(0, PageUtil.parsePageSize(mount(pageSize)));
    }

    @Test
    void rejectsZeroAsAnUnsupportedPageSize() {
        expectException("Unsupported hugetlbfs pagesize=0K: outside the supported positive int range");
        assertEquals(0, PageUtil.parsePageSize(mount("0K")));
    }

    @Test
    void supportedPageSizesNearTheIntLimitStillParse() {
        assertEquals(1 << 30, PageUtil.parsePageSize(mount("1048576K")));
        assertEquals(1 << 30, PageUtil.parsePageSize(mount("1G")));
        assertEquals(2047 << 20, PageUtil.parsePageSize(mount("2047M")));
        assertEquals(2097151 << 10, PageUtil.parsePageSize(mount("2097151K")));
    }

}
