package co.lacava.gestion.shared.csv;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * CSV para Excel en español (LCV-HU-26, D60), copiado de Proto y adaptado: separador {@code ;}, BOM UTF-8 y fin de
 * línea {@code \r\n}. Los textos que empiezan como fórmula ({@code = + - @}) se anteponen con {@code '} para evitar
 * inyección de fórmulas; los números se escriben tal cual (punto decimal, sin separador de miles).
 */
public final class CsvWriter {

    public static final char SEPARATOR = ';';
    private static final Pattern NEEDS_QUOTES = Pattern.compile("[;\"\r\n]");

    private final StringBuilder out = new StringBuilder("﻿");

    /** Agrega una fila. Los números se escriben tal cual; el resto como texto protegido. */
    public CsvWriter row(List<?> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.append(SEPARATOR);
            }
            out.append(format(cells.get(i)));
        }
        out.append("\r\n");
        return this;
    }

    /** Las celdas nulas se escriben vacías. */
    public CsvWriter row(Object... cells) {
        return row(Arrays.asList(cells));
    }

    public byte[] toBytes() {
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return out.toString();
    }

    static String format(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        }
        if (value instanceof Number) {
            return value.toString();
        }
        String text = value.toString();
        String leading = text.stripLeading();
        boolean formula = !leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0;
        if (formula || (!text.isEmpty() && "\t\r".indexOf(text.charAt(0)) >= 0)) {
            text = "'" + text;
        }
        if (NEEDS_QUOTES.matcher(text).find()) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
