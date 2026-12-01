package com.elsaidi.TalebSaidi.assessment.infrastructure.extraction;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * Pure-Java media & PDF document inspector enforcing PDF page count limits, extracting embedded
 * PDF text streams (uncompressed & FlateDecode), and evaluating raster image sharpness, resolution,
 * and skew/aspect warnings without writing any temporary files to disk (Wave 06 — ISS-06).
 */
@Component
public class DocumentMediaInspector {

    public static final String WARNING_LOW_RES_IMAGE =
            "دقة الصورة منخفضة — قد تتأثر قراءة الحروف الصغيرة أو الرموز الرياضية؛ راجع النص بعناية";
    public static final String WARNING_BLURRY_IMAGE =
            "الصورة ضبابية أو منخفضة التباين — يلزم مراجعة النص والاختيارات يدويًا بدقة";
    public static final String WARNING_SKEWED_IMAGE =
            "أبعاد الصورة غير متوازنة أو ملتقطة بزاوية مائلة — تحقق من اكتمال الأسطر والاختيارات";

    private static final Pattern PDF_PAGE_OBJECT_PATTERN = Pattern.compile("/Type\\s*/Page\\b(?![sS])");
    private static final Pattern PDF_STREAM_BLOCK_PATTERN = Pattern.compile(
            "<<(.*?)>>\\s*stream\\r?\\n",
            Pattern.DOTALL
    );

    public record ImageQualityAssessment(
            int width,
            int height,
            boolean lowResolution,
            boolean blurryOrLowContrast,
            boolean skewedAspect,
            double confidenceCap,
            List<String> warnings
    ) {
    }

    public record PdfInspectionResult(
            int pageCount,
            List<String> pageTexts
    ) {
    }

    public ImageQualityAssessment inspectImage(byte[] imageBytes) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
                throw new BusinessException(
                        ErrorCode.QUESTION_EXTRACTION_INVALID_INPUT,
                        "Uploaded image could not be decoded as a valid raster image");
            }

            int w = img.getWidth();
            int h = img.getHeight();
            boolean lowRes = w < 450 || h < 450;
            double aspect = (double) Math.max(w, h) / (double) Math.max(1, Math.min(w, h));
            boolean skewed = aspect > 4.2;
            double edgeEnergy = estimateEdgeSharpness(img);
            boolean blurry = edgeEnergy < 8.5;

            List<String> warnings = new ArrayList<>();
            double cap = 0.92;
            if (lowRes) {
                warnings.add(WARNING_LOW_RES_IMAGE);
                cap = Math.min(cap, 0.58);
            }
            if (blurry) {
                warnings.add(WARNING_BLURRY_IMAGE);
                cap = Math.min(cap, 0.52);
            }
            if (skewed) {
                warnings.add(WARNING_SKEWED_IMAGE);
                cap = Math.min(cap, 0.62);
            }

            return new ImageQualityAssessment(w, h, lowRes, blurry, skewed, cap, List.copyOf(warnings));
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_INVALID_INPUT,
                    "Uploaded image file is corrupted or unreadable");
        }
    }

    public PdfInspectionResult inspectPdf(byte[] pdfBytes, int maxAllowedPages) {
        String rawIso = new String(pdfBytes, StandardCharsets.ISO_8859_1);
        Matcher pageMatcher = PDF_PAGE_OBJECT_PATTERN.matcher(rawIso);
        int pageCount = 0;
        while (pageMatcher.find()) {
            pageCount++;
        }
        if (pageCount == 0) {
            // Fallback when PDF uses compressed object streams without literal /Type /Page tokens
            pageCount = 1;
        }
        if (pageCount > maxAllowedPages) {
            throw new BusinessException(
                    ErrorCode.QUESTION_EXTRACTION_LIMIT_EXCEEDED,
                    "PDF page count (" + pageCount + ") exceeds maximum allowed (" + maxAllowedPages + " pages)");
        }

        List<String> extractedStreams = extractTextStreams(pdfBytes, rawIso);
        return new PdfInspectionResult(pageCount, extractedStreams);
    }

    private static double estimateEdgeSharpness(BufferedImage img) {
        int stepX = Math.max(1, img.getWidth() / 120);
        int stepY = Math.max(1, img.getHeight() / 120);
        double sumDiff = 0.0;
        long samples = 0L;

        for (int y = stepY; y < img.getHeight() - stepY; y += stepY) {
            for (int x = stepX; x < img.getWidth() - stepX; x += stepX) {
                int c = luminance(img.getRGB(x, y));
                int right = luminance(img.getRGB(x + stepX, y));
                int down = luminance(img.getRGB(x, y + stepY));
                sumDiff += Math.abs(c - right) + Math.abs(c - down);
                samples += 2;
            }
        }
        return samples == 0 ? 0.0 : (sumDiff / samples);
    }

    private static int luminance(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    private static List<String> extractTextStreams(byte[] pdfBytes, String rawIso) {
        List<String> pageTexts = new ArrayList<>();
        Matcher streamMatcher = PDF_STREAM_BLOCK_PATTERN.matcher(rawIso);
        while (streamMatcher.find()) {
            String dict = streamMatcher.group(1);
            int dataStart = streamMatcher.end();
            int endStreamIdx = rawIso.indexOf("endstream", dataStart);
            if (endStreamIdx <= dataStart) {
                continue;
            }
            int dataEnd = endStreamIdx;
            while (dataEnd > dataStart && (pdfBytes[dataEnd - 1] == '\n' || pdfBytes[dataEnd - 1] == '\r')) {
                dataEnd--;
            }
            int len = dataEnd - dataStart;
            if (len <= 0 || len > 5_000_000) {
                continue;
            }
            byte[] slice = new byte[len];
            System.arraycopy(pdfBytes, dataStart, slice, 0, len);

            byte[] decoded = dict.contains("FlateDecode") ? inflateSafely(slice) : slice;
            if (decoded == null || decoded.length == 0) {
                continue;
            }

            String content = new String(decoded, StandardCharsets.ISO_8859_1);
            if (!content.contains("BT") && !content.contains("Tj") && !content.contains("TJ")) {
                continue;
            }
            String extracted = extractPdfTextOperators(content).trim();
            if (!extracted.isEmpty()) {
                pageTexts.add(extracted);
            }
        }
        return pageTexts;
    }

    private static byte[] inflateSafely(byte[] compressed) {
        byte[] attempt1 = tryInflate(compressed, false);
        if (attempt1 != null) {
            return attempt1;
        }
        return tryInflate(compressed, true);
    }

    private static byte[] tryInflate(byte[] compressed, boolean nowrap) {
        Inflater inflater = new Inflater(nowrap);
        try {
            inflater.setInput(compressed);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(compressed.length * 3, 1_048_576));
            byte[] buf = new byte[8192];
            int total = 0;
            while (!inflater.finished()) {
                int count = inflater.inflate(buf);
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        break;
                    }
                }
                total += count;
                if (total > 4_194_304) {
                    break;
                }
                out.write(buf, 0, count);
            }
            return out.size() > 0 ? out.toByteArray() : null;
        } catch (Exception ignored) {
            return null;
        } finally {
            inflater.end();
        }
    }

    private static String extractPdfTextOperators(String streamContent) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int n = streamContent.length();
        while (i < n) {
            char ch = streamContent.charAt(i);
            if (ch == '(') {
                int depth = 1;
                i++;
                ByteArrayOutputStream literalBytes = new ByteArrayOutputStream();
                while (i < n && depth > 0) {
                    char c = streamContent.charAt(i);
                    if (c == '\\' && i + 1 < n) {
                        char next = streamContent.charAt(++i);
                        switch (next) {
                            case 'n' -> literalBytes.write('\n');
                            case 'r' -> literalBytes.write('\r');
                            case 't' -> literalBytes.write('\t');
                            case '(', ')', '\\' -> literalBytes.write(next);
                            default -> {
                                if (next >= '0' && next <= '7') {
                                    StringBuilder oct = new StringBuilder().append(next);
                                    while (oct.length() < 3 && i + 1 < n
                                            && streamContent.charAt(i + 1) >= '0'
                                            && streamContent.charAt(i + 1) <= '7') {
                                        oct.append(streamContent.charAt(++i));
                                    }
                                    literalBytes.write(Integer.parseInt(oct.toString(), 8));
                                } else {
                                    literalBytes.write(next & 0xFF);
                                }
                            }
                        }
                    } else if (c == '(') {
                        depth++;
                        literalBytes.write('(');
                    } else if (c == ')') {
                        depth--;
                        if (depth > 0) {
                            literalBytes.write(')');
                        }
                    } else {
                        literalBytes.write(c & 0xFF);
                    }
                    i++;
                }
                sb.append(decodePdfBytes(literalBytes.toByteArray()));
                continue;
            } else if (ch == '<' && (i + 1 < n && streamContent.charAt(i + 1) != '<')) {
                int close = streamContent.indexOf('>', i + 1);
                if (close > i + 1) {
                    String hex = streamContent.substring(i + 1, close).replaceAll("\\s+", "");
                    byte[] raw = decodeHex(hex);
                    if (raw != null && raw.length > 0) {
                        sb.append(decodePdfBytes(raw));
                    }
                    i = close + 1;
                    continue;
                }
            } else if (ch == 'T' && i + 1 < n) {
                char op = streamContent.charAt(i + 1);
                if (op == '*' || op == 'd' || op == 'D' || op == 'm') {
                    sb.append('\n');
                }
            } else if (ch == 'E' && i + 1 < n && streamContent.charAt(i + 1) == 'T') {
                sb.append('\n');
            }
            i++;
        }
        return sb.toString();
    }

    private static String decodePdfBytes(byte[] raw) {
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF) {
            return new String(raw, 2, raw.length - 2, StandardCharsets.UTF_16BE);
        }
        return new String(raw, StandardCharsets.UTF_8);
    }

    private static byte[] decodeHex(String hex) {
        if (hex.isEmpty()) {
            return null;
        }
        String padded = (hex.length() % 2 == 0) ? hex : (hex + "0");
        byte[] out = new byte[padded.length() / 2];
        try {
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) Integer.parseInt(padded.substring(i * 2, i * 2 + 2), 16);
            }
            return out;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
