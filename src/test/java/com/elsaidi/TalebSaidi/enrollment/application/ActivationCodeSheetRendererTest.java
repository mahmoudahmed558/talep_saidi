package com.elsaidi.TalebSaidi.enrollment.application;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ActivationCodeSheetRenderer Unit Tests (ENR-004)")
class ActivationCodeSheetRendererTest {

    private final ActivationCodeSheetRenderer renderer = new ActivationCodeSheetRenderer();

    @Test
    @DisplayName("CSV export includes UTF-8 BOM, preserves Arabic course title, and contains all codes in order")
    void renderCsv_includesBomAndAllCodes() {
        UUID batchId = UUID.randomUUID();
        List<String> codes = List.of("ABCD-EFGH-JKMN-PQRS", "2345-6789-ABCD-EFGH");
        Instant expiresAt = Instant.parse("2027-06-30T23:59:00Z");

        byte[] bytes = renderer.renderCsv(batchId, "كورس الفيزياء للثانوية العامة", expiresAt, "دفعة سنتر سوهاج", codes);
        assertThat(bytes).hasSizeGreaterThan(3);
        // UTF-8 BOM: EF BB BF
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);

        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csv).contains("serial,activation_code,batch_id,course_title,expires_at,note");
        assertThat(csv).contains("1,ABCD-EFGH-JKMN-PQRS," + batchId + ",كورس الفيزياء للثانوية العامة,2027-06-30 23:59 UTC,دفعة سنتر سوهاج");
        assertThat(csv).contains("2,2345-6789-ABCD-EFGH,");
    }

    @Test
    @DisplayName("CSV export neutralizes spreadsheet formula injection (CWE-1236) and escapes quotes/commas")
    void renderCsv_neutralizesFormulaInjection() {
        UUID batchId = UUID.randomUUID();
        byte[] bytes = renderer.renderCsv(
                batchId,
                "=CMD|' /C calc'!A0",
                null,
                "+HYPERLINK(\"http://evil.test\",\"click\"), \"quoted\"",
                List.of("WXYZ-2345-6789-ABCD"));

        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csv).contains("'=CMD|' /C calc'!A0");
        assertThat(csv).contains("\"'+" + "HYPERLINK(\"\"http://evil.test\"\",\"\"click\"\"), \"\"quoted\"\"\"");
        assertThat(csv).contains("NO_EXPIRY");
    }

    @Test
    @DisplayName("PDF export produces valid multi-page PDF 1.4 printable voucher sheet with %PDF-1.4, xref, %%EOF, and all codes")
    void renderPdf_producesValidMultiPagePrintablePdf() {
        UUID batchId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        List<String> codes = IntStream.range(1, 16)
                .mapToObj(i -> String.format(java.util.Locale.ROOT, "CODE-%04d-ABCD-EFGH", i))
                .toList();

        byte[] pdf = renderer.renderPdf(
                batchId,
                courseId,
                "كورس الفيزياء - Physics 3rd Sec",
                Instant.parse("2027-05-01T12:00:00Z"),
                "Sohag Center Batch (A)",
                Instant.parse("2026-11-22T10:00:00Z"),
                codes);

        String pdfText = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(pdfText).startsWith("%PDF-1.4\n");
        assertThat(pdfText).contains("/Type /Catalog");
        assertThat(pdfText).contains("/Type /Pages");
        assertThat(pdfText).contains("/Count 2"); // 15 codes -> 12 on page 1 + 3 on page 2
        assertThat(pdfText).contains("Page 1 of 2");
        assertThat(pdfText).contains("Page 2 of 2");
        assertThat(pdfText).contains("xref\n");
        assertThat(pdfText).contains("startxref\n");
        assertThat(pdfText).endsWith("%%EOF\n");
        for (String code : codes) {
            assertThat(pdfText).contains(code);
        }
    }
}
