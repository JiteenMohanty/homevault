package com.hddcloud.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class RangeParserTest {

    private static final long FILE_SIZE = 1000;

    @Test
    void noHeader_meansNoRange() {
        assertThat(RangeParser.parse(null, FILE_SIZE)).isEmpty();
    }

    @Test
    void startAndEnd() {
        Optional<ByteRange> range = RangeParser.parse("bytes=0-99", FILE_SIZE);
        assertThat(range).contains(new ByteRange(0, 99));
    }

    @Test
    void openEndedRange_goesToEndOfFile() {
        Optional<ByteRange> range = RangeParser.parse("bytes=500-", FILE_SIZE);
        assertThat(range).contains(new ByteRange(500, 999));
    }

    @Test
    void suffixRange_isLastNBytes() {
        Optional<ByteRange> range = RangeParser.parse("bytes=-100", FILE_SIZE);
        assertThat(range).contains(new ByteRange(900, 999));
    }

    @Test
    void suffixRange_largerThanFile_clampsToWholeFile() {
        Optional<ByteRange> range = RangeParser.parse("bytes=-5000", FILE_SIZE);
        assertThat(range).contains(new ByteRange(0, 999));
    }

    @Test
    void endBeyondFileSize_clampsToLastByte() {
        Optional<ByteRange> range = RangeParser.parse("bytes=900-5000", FILE_SIZE);
        assertThat(range).contains(new ByteRange(900, 999));
    }

    @Test
    void caseInsensitivePrefix() {
        Optional<ByteRange> range = RangeParser.parse("BYTES=0-9", FILE_SIZE);
        assertThat(range).contains(new ByteRange(0, 9));
    }

    @Test
    void onlyFirstRange_ofMultipleIsUsed() {
        Optional<ByteRange> range = RangeParser.parse("bytes=0-9,20-29", FILE_SIZE);
        assertThat(range).contains(new ByteRange(0, 9));
    }

    @Test
    void malformedSyntax_isIgnored() {
        assertThat(RangeParser.parse("bytes=abc-def", FILE_SIZE)).isEmpty();
        assertThat(RangeParser.parse("not-a-range-header", FILE_SIZE)).isEmpty();
        assertThat(RangeParser.parse("bytes=", FILE_SIZE)).isEmpty();
        assertThat(RangeParser.parse("bytes=-", FILE_SIZE)).isEmpty();
    }

    @Test
    void invertedRange_isIgnored() {
        assertThat(RangeParser.parse("bytes=100-50", FILE_SIZE)).isEmpty();
    }

    @Test
    void startBeyondFileSize_isUnsatisfiable() {
        assertThatThrownBy(() -> RangeParser.parse("bytes=2000-3000", FILE_SIZE))
                .isInstanceOf(RangeNotSatisfiableException.class)
                .satisfies(e -> assertThat(((RangeNotSatisfiableException) e).totalSize()).isEqualTo(FILE_SIZE));
    }
}
