package co.lacava.gestion.shared.csv;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** LCV-HU-26 CA3: formato CSV para Excel (BOM, separador, escapado y protección contra fórmulas). */
class CsvWriterTest {

    @Test
    @DisplayName("CA3 BOM UTF-8 al inicio, separador ; y fin de línea CRLF")
    void bomSeparatorAndCrlf() {
        CsvWriter csv = new CsvWriter().row("a", "b").row("c", null);

        assertThat(csv.toString()).isEqualTo("﻿a;b\r\nc;\r\n");
        assertThat(csv.toBytes()).startsWith(0xEF, 0xBB, 0xBF);
        assertThat(new String(csv.toBytes(), StandardCharsets.UTF_8)).isEqualTo(csv.toString());
    }

    @Test
    @DisplayName("CA3 el texto que empieza por = + - @ tab o CR lleva el prefijo '")
    void formulaPrefix() {
        assertThat(CsvWriter.format("=SUMA(A1)")).isEqualTo("'=SUMA(A1)");
        assertThat(CsvWriter.format("+57")).isEqualTo("'+57");
        assertThat(CsvWriter.format("-1")).isEqualTo("'-1");
        assertThat(CsvWriter.format("@cmd")).isEqualTo("'@cmd");
        assertThat(CsvWriter.format("\tx")).isEqualTo("'\tx");
        assertThat(CsvWriter.format("  =x")).isEqualTo("'  =x");
        assertThat(CsvWriter.format("\rx")).isEqualTo("\"'\rx\"");
    }

    @Test
    @DisplayName("CA3 un Number o BigDecimal negativo no lleva el prefijo y usa punto decimal")
    void negativeNumbersAreNotPrefixed() {
        assertThat(CsvWriter.format(-5)).isEqualTo("-5");
        assertThat(CsvWriter.format(new BigDecimal("-1000"))).isEqualTo("-1000.00");
        assertThat(CsvWriter.format(new BigDecimal("12500.5"))).isEqualTo("12500.50");
    }

    @Test
    @DisplayName("CA3 escapa ; comillas y saltos de línea entre comillas")
    void quoting() {
        assertThat(CsvWriter.format("a;b")).isEqualTo("\"a;b\"");
        assertThat(CsvWriter.format("di \"hola\"")).isEqualTo("\"di \"\"hola\"\"\"");
        assertThat(CsvWriter.format("l1\nl2")).isEqualTo("\"l1\nl2\"");
        assertThat(CsvWriter.format("l1\r\nl2")).isEqualTo("\"l1\r\nl2\"");
        assertThat(CsvWriter.format("simple")).isEqualTo("simple");
        assertThat(CsvWriter.format(null)).isEmpty();
    }
}
