package com.elsaidi.TalebSaidi.enrollment.application;

import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Pure Java, zero-dependency printable sheet renderer for activation code batches (ENR-004).
 *
 * <ul>
 *   <li><strong>CSV:</strong> UTF-8 with BOM ({@code \uFEFF}) for clean Arabic rendering in Excel,
 *       RFC 4180 quoting, and CSV formula injection neutralization ({@code =, +, -, @, \t, \r}).</li>
 *   <li><strong>PDF:</strong> Standards-compliant PDF 1.4 printable A4 voucher card sheet (2 columns × 6 rows =
 *       12 cuttable cards per page) with dashed cut borders, serial numbers, bold monospace activation codes,
 *       batch ID, and expiration date.</li>
 * </ul>
 */
@Component
public class ActivationCodeSheetRenderer {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);

    // A4 dimensions in PDF points (1 pt = 1/72 inch)
    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final int CARDS_PER_ROW = 2;
    private static final int ROWS_PER_PAGE = 6;
    private static final int CARDS_PER_PAGE = CARDS_PER_ROW * ROWS_PER_PAGE;

    /**
     * Renders activation codes as Excel-safe UTF-8 CSV (with BOM and formula-injection protection).
     */
    public byte[] renderCsv(
            UUID batchId,
            String courseTitle,
            Instant expiresAt,
            String note,
            List<String> plaintextCodes) {
        StringBuilder sb = new StringBuilder(plaintextCodes.size() * 96 + 128);
        // UTF-8 BOM ensures Microsoft Excel opens Arabic course titles and notes cleanly
        sb.append('\uFEFF');
        sb.append("serial,activation_code,batch_id,course_title,expires_at,note\r\n");

        String expiryStr = expiresAt != null ? DATE_FORMAT.format(expiresAt) : "NO_EXPIRY";
        String safeTitle = csvCell(courseTitle != null ? courseTitle : "");
        String safeNote = csvCell(note != null ? note : "");
        String safeBatchId = csvCell(batchId.toString());

        for (int i = 0; i < plaintextCodes.size(); i++) {
            sb.append(i + 1).append(',')
                    .append(csvCell(plaintextCodes.get(i))).append(',')
                    .append(safeBatchId).append(',')
                    .append(safeTitle).append(',')
                    .append(csvCell(expiryStr)).append(',')
                    .append(safeNote).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Renders activation codes as a multi-page printable PDF 1.4 A4 voucher sheet (12 cuttable cards per page).
     */
    public byte[] renderPdf(
            UUID batchId,
            UUID courseId,
            String courseTitle,
            Instant expiresAt,
            String note,
            Instant generatedAt,
            List<String> plaintextCodes) {
        int totalCodes = plaintextCodes.size();
        int totalPages = Math.max(1, (totalCodes + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE);
        String expiryLabel = expiresAt != null ? DATE_FORMAT.format(expiresAt) : "No Expiration";
        String createdLabel = generatedAt != null ? DATE_FORMAT.format(generatedAt) : DATE_FORMAT.format(Instant.now());
        String asciiTitle = toPdfAsciiLabel(courseTitle, "Course " + shortUuid(courseId));
        String asciiNote = (note != null && !note.isBlank()) ? toPdfAsciiLabel(note, "") : "";
        String shortBatch = shortUuid(batchId);

        // Object numbering:
        // 1 = Catalog
        // 2 = Pages
        // 3 = Font Helvetica (F1)
        // 4 = Font Courier-Bold (F2)
        // 5 = Font Helvetica-Bold (F3)
        // Then for each page p (0..totalPages-1):
        //   pageObjId    = 6 + p * 2
        //   contentObjId = 7 + p * 2
        List<byte[]> objects = new ArrayList<>(5 + totalPages * 2);

        StringBuilder kidsRef = new StringBuilder();
        for (int p = 0; p < totalPages; p++) {
            int pageObjId = 6 + p * 2;
            if (p > 0) {
                kidsRef.append(' ');
            }
            kidsRef.append(pageObjId).append(" 0 R");
        }

        objects.add("<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.US_ASCII));
        objects.add(("<< /Type /Pages /Kids [" + kidsRef + "] /Count " + totalPages + " >>")
                .getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Courier-Bold >>".getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>".getBytes(StandardCharsets.US_ASCII));

        for (int pageIndex = 0; pageIndex < totalPages; pageIndex++) {
            int pageObjId = 6 + pageIndex * 2;
            int contentObjId = pageObjId + 1;

            String pageDict = "<< /Type /Page /Parent 2 0 R "
                    + "/MediaBox [0 0 " + PAGE_WIDTH + " " + PAGE_HEIGHT + "] "
                    + "/Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >> >> "
                    + "/Contents " + contentObjId + " 0 R >>";
            objects.add(pageDict.getBytes(StandardCharsets.US_ASCII));

            String streamBody = buildPageContentStream(
                    pageIndex, totalPages, totalCodes, shortBatch, batchId, asciiTitle,
                    expiryLabel, createdLabel, asciiNote, plaintextCodes);
            byte[] streamBytes = streamBody.getBytes(StandardCharsets.US_ASCII);
            ByteArrayOutputStream objStream = new ByteArrayOutputStream(streamBytes.length + 64);
            writeAscii(objStream, "<< /Length " + streamBytes.length + " >>\nstream\n");
            objStream.writeBytes(streamBytes);
            writeAscii(objStream, "\nendstream");
            objects.add(objStream.toByteArray());
        }

        return assemblePdfDocument(objects);
    }

    private String buildPageContentStream(
            int pageIndex,
            int totalPages,
            int totalCodes,
            String shortBatch,
            UUID batchId,
            String asciiTitle,
            String expiryLabel,
            String createdLabel,
            String asciiNote,
            List<String> codes) {
        StringBuilder s = new StringBuilder(4096);

        // Page Header
        s.append("BT /F3 13 Tf 36 812 Td (Taleb Saidi - Activation Code Print Sheet) Tj ET\n");
        s.append("BT /F1 8 Tf 36 798 Td (Batch: ").append(pdfEscape(batchId.toString()))
                .append("  |  Course: ").append(pdfEscape(truncate(asciiTitle, 44)))
                .append("  |  Count: ").append(totalCodes).append(") Tj ET\n");
        s.append("BT /F1 8 Tf 36 786 Td (Expires: ").append(pdfEscape(expiryLabel))
                .append("  |  Generated: ").append(pdfEscape(createdLabel))
                .append("  |  Page ").append(pageIndex + 1).append(" of ").append(totalPages).append(") Tj ET\n");
        if (!asciiNote.isEmpty()) {
            s.append("BT /F1 8 Tf 36 774 Td (Note: ").append(pdfEscape(truncate(asciiNote, 80))).append(") Tj ET\n");
        }

        // Divider rule
        s.append("0.6 w 36 766 m 559 766 l S\n");

        // Card Grid: 2 cols x 6 rows
        int marginX = 36;
        int gapX = 15;
        int gapY = 12;
        int cardWidth = 254;
        int cardHeight = 110;
        int startTopY = 754;

        int startIdx = pageIndex * CARDS_PER_PAGE;
        int endIdx = Math.min(startIdx + CARDS_PER_PAGE, codes.size());

        for (int idx = startIdx; idx < endIdx; idx++) {
            int local = idx - startIdx;
            int row = local / CARDS_PER_ROW;
            int col = local % CARDS_PER_ROW;

            int x = marginX + col * (cardWidth + gapX);
            int y = startTopY - (row + 1) * cardHeight - row * gapY;

            // Dashed cut border
            s.append("q 0.8 w [4 3] 0 d ")
                    .append(x).append(' ').append(y).append(' ')
                    .append(cardWidth).append(' ').append(cardHeight).append(" re S Q\n");

            // Inner header bar line
            s.append("0.4 w ").append(x + 8).append(' ').append(y + 84).append(" m ")
                    .append(x + cardWidth - 8).append(' ').append(y + 84).append(" l S\n");

            String serial = String.format(Locale.ROOT, "#%04d", idx + 1);
            String code = codes.get(idx);

            // Card top label
            s.append("BT /F3 9 Tf ").append(x + 10).append(' ').append(y + 92)
                    .append(" Td (TALEB SAIDI VOUCHER  ").append(serial).append(") Tj ET\n");
            s.append("BT /F1 7 Tf ").append(x + cardWidth - 78).append(' ').append(y + 92)
                    .append(" Td (Batch ").append(pdfEscape(shortBatch)).append(") Tj ET\n");

            // Course title
            s.append("BT /F1 8 Tf ").append(x + 10).append(' ').append(y + 68)
                    .append(" Td (Course: ").append(pdfEscape(truncate(asciiTitle, 34))).append(") Tj ET\n");

            // Activation Code (bold monospace, centered visually)
            s.append("BT /F2 14 Tf ").append(x + 28).append(' ').append(y + 42)
                    .append(" Td (").append(pdfEscape(code)).append(") Tj ET\n");

            // Footer metadata inside card
            s.append("BT /F1 7 Tf ").append(x + 10).append(' ').append(y + 18)
                    .append(" Td (Valid until: ").append(pdfEscape(expiryLabel)).append(") Tj ET\n");
            s.append("BT /F1 7 Tf ").append(x + 10).append(' ').append(y + 8)
                    .append(" Td (Single-use personal code - Do not share) Tj ET\n");
        }

        // Page Footer
        s.append("BT /F1 7 Tf 36 16 Td (CONFIDENTIAL - Teacher Copy - One-time print export; codes cannot be re-exported.) Tj ET\n");
        return s.toString();
    }

    private static byte[] assemblePdfDocument(List<byte[]> objects) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        writeAscii(out, "%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n");

        List<Integer> offsets = new ArrayList<>(objects.size() + 1);
        offsets.add(0);

        for (int i = 0; i < objects.size(); i++) {
            offsets.add(out.size());
            writeAscii(out, (i + 1) + " 0 obj\n");
            out.writeBytes(objects.get(i));
            writeAscii(out, "\nendobj\n");
        }

        int xrefStart = out.size();
        writeAscii(out, "xref\n");
        writeAscii(out, "0 " + (objects.size() + 1) + "\n");
        writeAscii(out, "0000000000 65535 f \n");
        for (int i = 1; i <= objects.size(); i++) {
            writeAscii(out, String.format(Locale.ROOT, "%010d 00000 n \n", offsets.get(i)));
        }
        writeAscii(out, "trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R >>\n");
        writeAscii(out, "startxref\n" + xrefStart + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    /**
     * Escapes a CSV cell per RFC 4180 and neutralizes spreadsheet formula injection (CWE-1236).
     */
    static String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        String sanitized = raw;
        if (!sanitized.isEmpty()) {
            char first = sanitized.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                sanitized = "'" + sanitized;
            }
        }
        boolean mustQuote = sanitized.contains(",")
                || sanitized.contains("\"")
                || sanitized.contains("\n")
                || sanitized.contains("\r");
        if (!mustQuote) {
            return sanitized;
        }
        return "\"" + sanitized.replace("\"", "\"\"") + "\"";
    }

    private static String pdfEscape(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\\' || c == '(' || c == ')') {
                sb.append('\\').append(c);
            } else if (c >= 32 && c <= 126) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private static String toPdfAsciiLabel(String text, String fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        StringBuilder ascii = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 32 && c <= 126) {
                ascii.append(c);
            }
        }
        String cleaned = ascii.toString().replaceAll("\\s+", " ").trim();
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s != null ? s : "";
        }
        return s.substring(0, Math.max(0, max - 3)) + "...";
    }

    private static String shortUuid(UUID id) {
        if (id == null) {
            return "N/A";
        }
        return id.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }
}
