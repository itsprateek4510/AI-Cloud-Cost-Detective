package com.cloudledger.costdetective.service;

import java.util.List;

/**
 * CSV cells are untrusted spreadsheet input. Formula-like values are prefixed
 * with a single quote to prevent CSV injection, matching the Python exporter.
 */
public final class CsvWriter {

    private CsvWriter() {
    }

    public static String row(List<String> values) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(cell(values.get(i)));
        }
        return line.append('\n').toString();
    }

    public static String sanitize(String value) {
        String safe = value == null ? "" : value;
        if (safe.startsWith("\t") || safe.startsWith("\r") || safe.startsWith("\n")
                || safe.stripLeading().startsWith("=") || safe.stripLeading().startsWith("+")
                || safe.stripLeading().startsWith("-") || safe.stripLeading().startsWith("@")) {
            return "'" + safe;
        }
        return safe;
    }

    private static String cell(String value) {
        String safe = sanitize(value);
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }
}
