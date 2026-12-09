package com.cloudledger.costdetective.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvWriterTest {

    @Test
    void joinsCellsWithCommasAndEndsTheRow() {
        assertThat(CsvWriter.row(List.of("a", "b", "c"))).isEqualTo("a,b,c\n");
    }

    @Test
    void quotesCellsContainingSeparatorsOrQuotes() {
        assertThat(CsvWriter.row(List.of("a,b", "say \"hi\"", "line\nbreak")))
                .isEqualTo("\"a,b\",\"say \"\"hi\"\"\",\"line\nbreak\"\n");
    }

    @Test
    void prefixesSpreadsheetFormulas() {
        assertThat(CsvWriter.sanitize("=1+1")).isEqualTo("'=1+1");
        assertThat(CsvWriter.sanitize("+cmd")).isEqualTo("'+cmd");
        assertThat(CsvWriter.sanitize("-2+3")).isEqualTo("'-2+3");
        assertThat(CsvWriter.sanitize("@SUM(A1)")).isEqualTo("'@SUM(A1)");
    }

    @Test
    void prefixesWhenWhitespacePrecedesTheFormula() {
        assertThat(CsvWriter.sanitize("  =1+1")).isEqualTo("'  =1+1");
    }

    @Test
    void prefixesLeadingControlCharacters() {
        assertThat(CsvWriter.sanitize("\t=1+1")).isEqualTo("'\t=1+1");
        assertThat(CsvWriter.sanitize("\r=1+1")).isEqualTo("'\r=1+1");
    }

    @Test
    void leavesOrdinaryTextAlone() {
        assertThat(CsvWriter.sanitize("i-123")).isEqualTo("i-123");
        assertThat(CsvWriter.sanitize(null)).isEmpty();
    }
}
