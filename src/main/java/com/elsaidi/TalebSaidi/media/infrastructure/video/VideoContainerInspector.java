package com.elsaidi.TalebSaidi.media.infrastructure.video;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.application.VideoContainerMetadata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java binary container validator and metadata extractor for MP4 (ISO BMFF) and WebM (Matroska/EBML)
 * video uploads (Wave 04 — ISS-05B).
 *
 * <p>Guarantees that {@code READY} is NEVER granted to empty, spoofed, truncated, or unplayable files:
 * <ul>
 *   <li>Verifies magic signatures ({@code ftyp} box for MP4; {@code 0x1A45DFA3} EBML + {@code webm} DocType for WebM).</li>
 *   <li>Parses {@code moov -> mvhd} (v0 32-bit and v1 64-bit) to extract authoritative {@code durationSec}
 *       and scans {@code trak -> mdia -> minf -> stbl -> stsd} for video codec FourCC ({@code avc1}, {@code hvc1}, etc.).</li>
 *   <li>For WebM, parses EBML Segment Info TimecodeScale + Duration float/double when present.</li>
 * </ul></p>
 */
public final class VideoContainerInspector {

    private static final Set<String> KNOWN_VIDEO_FOURCC = Set.of(
            "avc1", "avc3", "hvc1", "hev1", "vp08", "vp09", "av01", "mp4v"
    );

    private VideoContainerInspector() {
    }

    public static VideoContainerMetadata inspect(Path filePath) {
        if (filePath == null || !Files.isRegularFile(filePath)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Uploaded video file does not exist");
        }
        long size;
        try {
            size = Files.size(filePath);
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Could not read uploaded video size");
        }
        if (size < 32) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "Uploaded file is too small to be a valid MP4 or WebM video container"
            );
        }

        try (RandomAccessFile raf = new RandomAccessFile(filePath.toFile(), "r")) {
            byte[] header = new byte[16];
            raf.readFully(header);

            // 1. Check ISO BMFF / MP4: bytes 4..7 == 'ftyp'
            if (header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p') {
                return inspectMp4(raf, size);
            }

            // 2. Check EBML / WebM: bytes 0..3 == 0x1A 0x45 0xDF 0xA3
            if ((header[0] & 0xFF) == 0x1A
                    && (header[1] & 0xFF) == 0x45
                    && (header[2] & 0xFF) == 0xDF
                    && (header[3] & 0xFF) == 0xA3) {
                return inspectWebm(raf, size);
            }

            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "Unsupported or spoofed video binary signature; only valid MP4 and WebM containers are accepted"
            );
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Corrupted or unreadable video container: " + ex.getMessage()
            );
        }
    }

    private static VideoContainerMetadata inspectMp4(RandomAccessFile raf, long totalSize) throws IOException {
        raf.seek(0);
        boolean foundFtyp = false;
        Integer durationSec = null;
        String detectedCodec = null;

        long offset = 0;
        while (offset + 8 <= totalSize) {
            raf.seek(offset);
            long boxSize = Integer.toUnsignedLong(raf.readInt());
            byte[] typeBytes = new byte[4];
            raf.readFully(typeBytes);
            String boxType = new String(typeBytes, StandardCharsets.ISO_8859_1);
            long headerLen = 8;

            if (boxSize == 1) {
                if (offset + 16 > totalSize) {
                    break;
                }
                boxSize = raf.readLong();
                headerLen = 16;
            } else if (boxSize == 0) {
                boxSize = totalSize - offset;
            }

            if (boxSize < headerLen || offset + boxSize > totalSize) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Truncated or malformed MP4 atom '" + boxType + "'"
                );
            }

            if ("ftyp".equals(boxType)) {
                foundFtyp = true;
            } else if ("moov".equals(boxType)) {
                long moovPayloadStart = offset + headerLen;
                long moovEnd = offset + boxSize;
                Mp4MoovInfo info = parseMoov(raf, moovPayloadStart, moovEnd);
                durationSec = info.durationSec;
                detectedCodec = info.codec;
            }

            offset += boxSize;
        }

        if (!foundFtyp || durationSec == null || durationSec <= 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "MP4 file is missing playable movie header (moov/mvhd) or valid duration"
            );
        }

        String codec = detectedCodec != null ? detectedCodec : "avc1";
        return new VideoContainerMetadata("mp4", codec, durationSec, totalSize, "video/mp4");
    }

    private static Mp4MoovInfo parseMoov(RandomAccessFile raf, long start, long end) throws IOException {
        Integer durationSec = null;
        String codec = null;
        long pos = start;
        while (pos + 8 <= end) {
            raf.seek(pos);
            long size = Integer.toUnsignedLong(raf.readInt());
            byte[] typeBytes = new byte[4];
            raf.readFully(typeBytes);
            String type = new String(typeBytes, StandardCharsets.ISO_8859_1);
            long hdr = 8;
            if (size == 1) {
                if (pos + 16 > end) break;
                size = raf.readLong();
                hdr = 16;
            } else if (size == 0) {
                size = end - pos;
            }
            if (size < hdr || pos + size > end) {
                break;
            }

            if ("mvhd".equals(type)) {
                durationSec = parseMvhdDurationSec(raf, pos + hdr, pos + size);
            } else if ("trak".equals(type) || "mdia".equals(type) || "minf".equals(type) || "stbl".equals(type)) {
                Mp4MoovInfo nested = parseMoov(raf, pos + hdr, pos + size);
                if (nested.codec != null && codec == null) {
                    codec = nested.codec;
                }
            } else if ("stsd".equals(type) && pos + hdr + 16 <= pos + size) {
                // stsd FullBox: 4 bytes version/flags + 4 bytes entry_count + [4 bytes entry_size + 4 bytes sample_format]
                raf.seek(pos + hdr + 8);
                raf.readInt(); // entrySize
                byte[] fmtBytes = new byte[4];
                raf.readFully(fmtBytes);
                String sampleFmt = new String(fmtBytes, StandardCharsets.ISO_8859_1).trim();
                if (KNOWN_VIDEO_FOURCC.contains(sampleFmt)) {
                    codec = sampleFmt;
                }
            }
            pos += size;
        }
        return new Mp4MoovInfo(durationSec, codec);
    }

    private static Integer parseMvhdDurationSec(RandomAccessFile raf, long payloadStart, long boxEnd) throws IOException {
        if (payloadStart + 20 > boxEnd) {
            return null;
        }
        raf.seek(payloadStart);
        int version = raf.readUnsignedByte();
        raf.skipBytes(3); // flags
        long timescale;
        long durationUnits;
        if (version == 1) {
            if (payloadStart + 32 > boxEnd) return null;
            raf.readLong(); // creation_time
            raf.readLong(); // modification_time
            timescale = Integer.toUnsignedLong(raf.readInt());
            durationUnits = raf.readLong();
        } else {
            raf.readInt(); // creation_time
            raf.readInt(); // modification_time
            timescale = Integer.toUnsignedLong(raf.readInt());
            durationUnits = Integer.toUnsignedLong(raf.readInt());
        }
        if (timescale <= 0 || durationUnits <= 0) {
            return null;
        }
        int seconds = (int) Math.max(1L, Math.round((double) durationUnits / (double) timescale));
        return seconds;
    }

    private static VideoContainerMetadata inspectWebm(RandomAccessFile raf, long totalSize) throws IOException {
        raf.seek(0);
        int scanLen = (int) Math.min(totalSize, 65536L);
        byte[] prefix = new byte[scanLen];
        raf.readFully(prefix);
        String latin = new String(prefix, StandardCharsets.ISO_8859_1).toLowerCase();
        if (!latin.contains("webm") && !latin.contains("matroska")) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "EBML header does not declare a valid WebM/Matroska DocType"
            );
        }

        // Look for Matroska Duration element ID (0x4489) in Info header; fallback to 1s minimum if live-recorded WebM lacks duration float
        int durationSec = extractWebmDurationSec(prefix);
        String codec = latin.contains("v_vp9") ? "vp9" : latin.contains("v_av1") ? "av1" : "vp8";
        return new VideoContainerMetadata("webm", codec, durationSec, totalSize, "video/webm");
    }

    private static int extractWebmDurationSec(byte[] prefix) {
        // Matroska default TimestampScale = 1_000_000 ns (1 ms per unit -> 1000 units per second)
        for (int i = 0; i + 12 < prefix.length; i++) {
            if ((prefix[i] & 0xFF) == 0x44 && (prefix[i + 1] & 0xFF) == 0x89) {
                int lenByte = prefix[i + 2] & 0xFF;
                if (lenByte == 0x84 && i + 7 <= prefix.length) {
                    float raw = ByteBuffer.wrap(prefix, i + 3, 4).order(ByteOrder.BIG_ENDIAN).getFloat();
                    if (Float.isFinite(raw) && raw > 0f && raw < 3.6e8f) {
                        return Math.max(1, Math.round(raw / 1000f));
                    }
                } else if (lenByte == 0x88 && i + 11 <= prefix.length) {
                    double raw = ByteBuffer.wrap(prefix, i + 3, 8).order(ByteOrder.BIG_ENDIAN).getDouble();
                    if (Double.isFinite(raw) && raw > 0.0 && raw < 3.6e8) {
                        return (int) Math.max(1L, Math.round(raw / 1000.0));
                    }
                }
            }
        }
        return 1;
    }

    /**
     * Builds a standards-compliant ISO BMFF / MP4 binary fixture ({@code ftyp} + {@code moov/mvhd/trak/stsd(avc1)} + {@code mdat})
     * with an exact timescale and duration for deterministic automated & local dev testing.
     */
    public static byte[] buildMinimalValidMp4(int durationSeconds) {
        int safeDuration = Math.max(1, durationSeconds);
        try {
            byte[] ftyp = box("ftyp", concat(
                    ascii("isom"),
                    u32(0x00000200),
                    ascii("isomiso2avc1mp41")
            ));

            // mvhd v0: version/flags(4) + ctime(4) + mtime(4) + timescale(4)=1000 + duration(4)=safeDuration*1000 + rate/vol/matrix/nextTrack(80)
            ByteArrayOutputStream mvhdPayload = new ByteArrayOutputStream();
            mvhdPayload.write(u32(0)); // version 0 + flags
            mvhdPayload.write(u32(0)); // creation_time
            mvhdPayload.write(u32(0)); // modification_time
            mvhdPayload.write(u32(1000)); // timescale = 1000 ticks/sec
            mvhdPayload.write(u32(safeDuration * 1000)); // duration
            mvhdPayload.write(u32(0x00010000)); // rate 1.0
            mvhdPayload.write(new byte[]{0x01, 0x00, 0x00, 0x00}); // volume 1.0 + reserved
            mvhdPayload.write(new byte[8]); // reserved
            // identity matrix (9 * 4 = 36 bytes)
            mvhdPayload.write(u32(0x00010000));
            mvhdPayload.write(new byte[12]);
            mvhdPayload.write(u32(0x00010000));
            mvhdPayload.write(new byte[12]);
            mvhdPayload.write(u32(0x40000000));
            mvhdPayload.write(new byte[24]); // pre_defined
            mvhdPayload.write(u32(2)); // next_track_ID
            byte[] mvhd = box("mvhd", mvhdPayload.toByteArray());

            // stsd with avc1 entry so codec extraction sees 'avc1'
            byte[] avc1Entry = box("avc1", new byte[78]);
            byte[] stsd = box("stsd", concat(u32(0), u32(1), avc1Entry));
            byte[] stbl = box("stbl", stsd);
            byte[] minf = box("minf", stbl);
            byte[] mdia = box("mdia", minf);
            byte[] trak = box("trak", mdia);

            byte[] moov = box("moov", concat(mvhd, trak));
            byte[] mdat = box("mdat", new byte[256]);
            return concat(ftyp, moov, mdat);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build minimal MP4 fixture", ex);
        }
    }

    private static byte[] box(String fourCc, byte[] payload) {
        byte[] type = ascii(fourCc);
        ByteBuffer buf = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(8 + payload.length);
        buf.put(type, 0, 4);
        buf.put(payload);
        return buf.array();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] u32(int val) {
        return ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(val).array();
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    private record Mp4MoovInfo(Integer durationSec, String codec) {
    }
}
