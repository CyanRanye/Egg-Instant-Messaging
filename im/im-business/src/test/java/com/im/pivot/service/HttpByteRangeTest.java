package com.im.pivot.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Range 头解析：只处理单段 bytes，语法问题按规范忽略（回整份），
 * 只有"语法合法但落在对象外"才回 416。
 */
class HttpByteRangeTest {

    private static final long SIZE = 1000;

    @Test
    void parsesClosedRange() {
        HttpByteRange range = HttpByteRange.parse("bytes=0-99", SIZE);
        assertEquals(0, range.start());
        assertEquals(99, range.endInclusive());
        assertEquals(100, range.length());
        assertEquals("bytes 0-99/1000", range.contentRange(SIZE));
    }

    @Test
    void parsesSingleByteRange() {
        HttpByteRange range = HttpByteRange.parse("bytes=0-0", SIZE);
        assertEquals(0, range.start());
        assertEquals(0, range.endInclusive());
        assertEquals(1, range.length());
    }

    @Test
    void openEndedRangeReadsToTheEnd() {
        HttpByteRange range = HttpByteRange.parse("bytes=500-", SIZE);
        assertEquals(500, range.start());
        assertEquals(999, range.endInclusive());
        assertEquals(500, range.length());
    }

    @Test
    void suffixRangeReadsTail() {
        HttpByteRange range = HttpByteRange.parse("bytes=-100", SIZE);
        assertEquals(900, range.start());
        assertEquals(999, range.endInclusive());
    }

    @Test
    void suffixLongerThanObjectStartsAtZero() {
        HttpByteRange range = HttpByteRange.parse("bytes=-5000", SIZE);
        assertEquals(0, range.start());
        assertEquals(999, range.endInclusive());
    }

    @Test
    void endBeyondSizeIsClamped() {
        HttpByteRange range = HttpByteRange.parse("bytes=900-99999", SIZE);
        assertEquals(900, range.start());
        assertEquals(999, range.endInclusive());
    }

    @Test
    void startBeyondSizeIsUnsatisfiable() {
        assertThrows(HttpByteRange.UnsatisfiableException.class,
                () -> HttpByteRange.parse("bytes=1000-1005", SIZE));
    }

    @Test
    void zeroLengthSuffixIsUnsatisfiable() {
        assertThrows(HttpByteRange.UnsatisfiableException.class,
                () -> HttpByteRange.parse("bytes=-0", SIZE));
    }

    @Test
    void unknownUnitIsIgnored() {
        assertNull(HttpByteRange.parse("items=0-10", SIZE));
    }

    @Test
    void multipleRangesFallBackToFullContent() {
        assertNull(HttpByteRange.parse("bytes=0-10,20-30", SIZE));
    }

    @Test
    void malformedRangesAreIgnored() {
        assertNull(HttpByteRange.parse("bytes=abc-def", SIZE));
        assertNull(HttpByteRange.parse("bytes=50-10", SIZE));
        assertNull(HttpByteRange.parse("bytes=", SIZE));
        assertNull(HttpByteRange.parse(null, SIZE));
        assertNull(HttpByteRange.parse("", SIZE));
    }

    @Test
    void unknownObjectSizeDisablesRange() {
        assertNull(HttpByteRange.parse("bytes=0-10", 0));
        assertNull(HttpByteRange.parse("bytes=0-10", -1));
    }
}
