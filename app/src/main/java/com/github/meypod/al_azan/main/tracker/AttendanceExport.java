package com.github.meypod.al_azan.main.tracker;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Writes only the bundled blank template. Keep the formula caches for mobile viewers. */
public final class AttendanceExport {
    private AttendanceExport() {}

    public static void write(InputStream template, OutputStream destination, LocalDate start,
                             boolean[][] done) throws IOException {
        boolean found = false;
        try (ZipInputStream zip = new ZipInputStream(template);
             ZipOutputStream out = new ZipOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                out.putNextEntry(new ZipEntry(e.getName()));
                boolean main = "xl/worksheets/sheet1.xml".equals(e.getName());
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                for (int n; (n = zip.read(buffer)) != -1;) { if (main) data.write(buffer, 0, n); else out.write(buffer, 0, n); }
                if (main) {
                    String xml = fill(new String(data.toByteArray(), StandardCharsets.UTF_8), start, done);
                    out.write(xml.getBytes(StandardCharsets.UTF_8));
                    found = true;
                }
                out.closeEntry();
            }
            if (!found) throw new IOException("Missing attendance worksheet");
        }
    }

    private static String fill(String xml, LocalDate start, boolean[][] done) throws IOException {
        long serial = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), start);
        Map<String,Number> numbers = new HashMap<>();
        Set<String> ticks = new HashSet<>();
        numbers.put("D4", serial);
        numbers.put("G4", serial + 39);
        int[] totals = new int[5];
        for (int i = 0; i < 40; i++) {
            int row = i + 7, daily = 0;
            numbers.put("B" + row, serial + i);
            for (int j = 0; j < 5; j++) {
                if (done[i][j]) {
                    ticks.add(String.valueOf((char)('C' + j)) + row);
                    daily++;
                    totals[j]++;
                }
            }
            numbers.put("H" + row, daily);
        }
        for (int i = 0; i < 5; i++) numbers.put("B" + (49 + i), totals[i]);
        numbers.put("H49", ticks.size());
        numbers.put("H50", 200);
        numbers.put("H51", ticks.size() / 200.0);

        Matcher cells = Pattern.compile("<c r=\"([A-I][0-9]+)\"[^>]*>.*?</c>", Pattern.DOTALL).matcher(xml);
        StringBuffer result = new StringBuffer();
        while (cells.find()) {
            String address = cells.group(1);
            String cell = cells.group();
            Number value = numbers.remove(address);
            if (value != null) {
                if (!cell.contains("<v>")) throw new IOException("Missing value at " + address);
                cell = cell.replaceFirst("<v>[^<]*</v>", "<v>" + value + "</v>");
            } else if (ticks.remove(address)) {
                if (!cell.endsWith("t=\"n\"></c>")) throw new IOException("Invalid blank at " + address);
                cell = cell.replace("t=\"n\"></c>", "t=\"inlineStr\"><is><t>✓</t></is></c>");
            }
            cells.appendReplacement(result, Matcher.quoteReplacement(cell));
        }
        if (!numbers.isEmpty() || !ticks.isEmpty()) throw new IOException("Incomplete template");
        return cells.appendTail(result).toString();
    }
}
