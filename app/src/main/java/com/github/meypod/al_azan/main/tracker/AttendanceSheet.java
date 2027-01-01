package com.github.meypod.al_azan.main.tracker;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/** Offline reader for the 40-day chart. Only reads values, never evaluates formulas. */
public final class AttendanceSheet {
    public final LocalDate start;
    public final boolean[][] done = new boolean[40][5];
    public final int checked;

    public static AttendanceSheet read(InputStream input) throws Exception {
        Map<String, Document> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(input)) {
            byte[] buffer = new byte[8192];
            int total = 0, entries = 0;
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                require(++entries <= 256);
                String name = entry.getName();
                boolean keep = name.equals("xl/sharedStrings.xml") || name.equals("xl/workbook.xml")
                        || name.equals("xl/worksheets/sheet1.xml");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                for (int n; (n = zip.read(buffer)) != -1;) {
                    total += n;
                    require(total <= 8388608);
                    if (keep) {
                        require(bytes.size() + n <= 524288);
                        bytes.write(buffer, 0, n);
                    }
                }
                if (keep) {
                    String xml = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
                    require(!xml.contains("<!DOCTYPE") && !xml.contains("<!ENTITY") && !parts.containsKey(name));
                    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                    factory.setNamespaceAware(true);
                    factory.setExpandEntityReferences(false);
                    parts.put(name, factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml))));
                }
            }
        }
        return new AttendanceSheet(parts);
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid 40-day chart");
    }

    private static String text(Element element, String tag) {
        NodeList nodes = element.getElementsByTagNameNS("*", tag);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < nodes.getLength(); i++) result.append(nodes.item(i).getTextContent());
        return result.toString().trim();
    }

    private AttendanceSheet(Map<String, Document> parts) {
        Document sheet = parts.get("xl/worksheets/sheet1.xml");
        require(sheet != null);
        Document shared = parts.get("xl/sharedStrings.xml");
        List<String> strings = new ArrayList<>();
        if (shared != null) {
            NodeList items = shared.getElementsByTagNameNS("*", "si");
            for (int i = 0; i < items.getLength(); i++) strings.add(text((Element) items.item(i), "t"));
        }
        Map<String,String> cells = new HashMap<>();
        NodeList list = sheet.getElementsByTagNameNS("*", "c");
        for (int i = 0; i < list.getLength(); i++) {
            Element cell = (Element) list.item(i);
            String type = cell.getAttribute("t");
            String value = text(cell, "inlineStr".equals(type) ? "t" : "v");
            if ("s".equals(type) && !value.isEmpty()) value = strings.get(Integer.parseInt(value));
            require(cells.put(cell.getAttribute("r"), value) == null);
        }
        String[] labels = {"Day","Date","Fajr","Zuhr","Asr","Maghrib","Isha"};
        for (int i = 0; i < labels.length; i++) {
            String label = cells.get((char)('A'+i) + "6");
            require(labels[i].equalsIgnoreCase(label) || (i == 3 && "Dhuhr".equalsIgnoreCase(label)));
        }
        Document book = parts.get("xl/workbook.xml");
        boolean mac = false;
        if (book != null) {
            Element props = (Element) book.getElementsByTagNameNS("*", "workbookPr").item(0);
            if (props != null) {
                String flag = props.getAttribute("date1904");
                mac = "1".equals(flag) || "true".equalsIgnoreCase(flag);
            }
        }
        double serial = Double.parseDouble(cells.get("D4"));
        require(serial >= 1 && serial < 100000);
        start = (mac ? LocalDate.of(1904,1,1) : LocalDate.of(1899,12,30)).plusDays((long)serial);
        int count = 0;
        for (int day = 0; day < 40; day++) {
            int row = day + 7;
            require(Double.parseDouble(cells.get("A" + row)) == day + 1);
            for (int col = 0; col < 5; col++) {
                String value = cells.getOrDefault(String.valueOf((char)('C'+col)) + row, "");
                if (value.isEmpty()) continue;
                require("✓".equals(value) || "✔".equals(value) || "✅".equals(value));
                done[day][col] = true;
                count++;
            }
        }
        checked = count;
    }
}
