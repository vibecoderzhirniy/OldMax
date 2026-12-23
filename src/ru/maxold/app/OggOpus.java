package ru.maxold.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class OggOpus {

    private static final int[] CRC_TABLE = new int[256];

    private static final int PRE_SKIP = 312;

    private static final int FRAME_SAMPLES = 960;

    static {
        for (int i = 0; i < 256; i++) {

            int r = i << 24;

            for (int j = 0; j < 8; j++) {
                if ((r & 0x80000000) != 0) {
                    r = (r << 1) ^ 0x04c11db7;
                } else {
                    r = r << 1;
                }
            }

            CRC_TABLE[i] = r;
        }
    }

    private static int crc(byte[] data, int off, int len) {

        int c = 0;

        for (int i = 0; i < len; i++) {
            c = (c << 8)
                    ^ CRC_TABLE[
                    ((c >>> 24) ^ data[off + i]) & 255
            ];
        }

        return c;
    }

    private static void writeIntLE(
            ByteArrayOutputStream out,
            int value) {

        out.write(value & 255);
        out.write((value >>> 8) & 255);
        out.write((value >>> 16) & 255);
        out.write((value >>> 24) & 255);
    }

    private static void writeShortLE(
            ByteArrayOutputStream out,
            int value) {

        out.write(value & 255);
        out.write((value >>> 8) & 255);
    }

    public static byte[] write(
            List<byte[]> packets,
            int channels) throws IOException {

        if (packets == null || packets.isEmpty()) {
            throw new IOException("No Opus packets");
        }

        long samples =
                (long) packets.size() * FRAME_SAMPLES
                        - PRE_SKIP;

        return write(packets, channels, samples);
    }

    public static byte[] write(
            List<byte[]> packets,
            int channels,
            long pcmSamples) throws IOException {

        if (packets == null || packets.isEmpty()) {
            throw new IOException("No Opus packets");
        }

        if (channels < 1 || channels > 2) {
            throw new IOException("Invalid channel count");
        }

        ByteArrayOutputStream out =
                new ByteArrayOutputStream();

        int serial =
                (int) (System.nanoTime() & 0x7fffffff);

        int seq = 0;

        // OpusHead

        ByteArrayOutputStream head =
                new ByteArrayOutputStream();

        head.write("OpusHead".getBytes("US-ASCII"));

        head.write(1);
        head.write(channels);

        writeShortLE(head, PRE_SKIP);

        writeIntLE(head, 48000);

        writeShortLE(head, 0);

        head.write(0);

        writePage(
                out,
                serial,
                0x02,
                0,
                seq++,
                head.toByteArray()
        );

        // OpusTags

        ByteArrayOutputStream tags =
                new ByteArrayOutputStream();

        tags.write("OpusTags".getBytes("US-ASCII"));

        byte[] vendor = "OldMax".getBytes("UTF-8");

        writeIntLE(tags, vendor.length);

        tags.write(vendor);

        writeIntLE(tags, 0);

        writePage(
                out,
                serial,
                0x00,
                0,
                seq++,
                tags.toByteArray()
        );

        // Audio packets: 20 ms each.

        long totalSamples =
                (long) packets.size() * FRAME_SAMPLES;

        long maxSamples =
                Math.max(0L, totalSamples - PRE_SKIP);

        long safeSamples =
                Math.max(0L, Math.min(pcmSamples, maxSamples));

        for (int i = 0; i < packets.size(); i++) {

            byte[] packet = packets.get(i);

            if (packet == null || packet.length == 0) {
                throw new IOException(
                        "Empty Opus packet: " + i
                );
            }

            boolean last = i == packets.size() - 1;

            long granule =
                    (long) (i + 1) * FRAME_SAMPLES;

            if (last) {

                long minimum =
                        (long) i * FRAME_SAMPLES;

                granule = Math.max(
                        minimum,
                        safeSamples + PRE_SKIP
                );

                granule = Math.min(
                        granule,
                        totalSamples
                );
            }

            writePage(
                    out,
                    serial,
                    last ? 0x04 : 0x00,
                    granule,
                    seq++,
                    packet
            );
        }

        return out.toByteArray();
    }

    private static void writePage(
            ByteArrayOutputStream out,
            int serial,
            int headerType,
            long granule,
            int seq,
            byte[] data) throws IOException {

        if (data == null) {
            throw new IOException("Empty Ogg page");
        }

        int nseg = data.length / 255 + 1;

        if (nseg > 255) {
            throw new IOException("Ogg packet too large");
        }

        ByteArrayOutputStream page =
                new ByteArrayOutputStream();

        page.write('O');
        page.write('g');
        page.write('g');
        page.write('S');

        page.write(0);

        page.write(headerType);

        for (int i = 0; i < 8; i++) {
            page.write(
                    (int) ((granule >>> (8 * i)) & 255)
            );
        }

        writeIntLE(page, serial);

        writeIntLE(page, seq);

        // CRC placeholder.

        writeIntLE(page, 0);

        page.write(nseg);

        for (int i = 0; i < nseg; i++) {

            int remaining = data.length - i * 255;

            remaining = Math.max(
                    0,
                    Math.min(255, remaining)
            );

            page.write(remaining);
        }

        page.write(data, 0, data.length);

        byte[] arr = page.toByteArray();

        int checksum = crc(arr, 0, arr.length);

        arr[22] = (byte) (checksum & 255);

        arr[23] = (byte) ((checksum >>> 8) & 255);

        arr[24] = (byte) ((checksum >>> 16) & 255);

        arr[25] = (byte) ((checksum >>> 24) & 255);

        out.write(arr, 0, arr.length);
    }

    public static List<byte[]> read(
            byte[] ogg) throws Exception {

        if (ogg == null || ogg.length < 27) {
            throw new IOException("Invalid Ogg file");
        }

        List<byte[]> packets =
                new ArrayList<byte[]>();

        ByteArrayOutputStream current =
                new ByteArrayOutputStream();

        int pos = 0;

        while (pos + 27 <= ogg.length) {

            if (ogg[pos] != 'O'
                    || ogg[pos + 1] != 'g'
                    || ogg[pos + 2] != 'g'
                    || ogg[pos + 3] != 'S') {

                throw new IOException(
                        "Invalid Ogg signature"
                );
            }

            int nseg = ogg[pos + 26] & 255;

            int segTablePos = pos + 27;

            int dataPos = segTablePos + nseg;

            if (dataPos > ogg.length) {
                throw new IOException(
                        "Invalid Ogg segment table"
                );
            }

            int total = 0;

            for (int i = 0; i < nseg; i++) {
                total += ogg[segTablePos + i] & 255;
            }

            if (total > ogg.length - dataPos) {
                throw new IOException(
                        "Truncated Ogg page"
                );
            }

            int segOff = 0;

            for (int i = 0; i < nseg; i++) {

                int segLen =
                        ogg[segTablePos + i] & 255;

                current.write(
                        ogg,
                        dataPos + segOff,
                        segLen
                );

                segOff += segLen;

                if (segLen < 255) {

                    byte[] packet = current.toByteArray();

                    current.reset();

                    boolean header = false;

                    if (packet.length >= 8) {

                        String magic = new String(
                                packet,
                                0,
                                8,
                                "US-ASCII"
                        );

                        header =
                                "OpusHead".equals(magic)
                                || "OpusTags".equals(magic);
                    }

                    if (!header && packet.length > 0) {
                        packets.add(packet);
                    }
                }
            }

            pos = dataPos + total;
        }

        if (current.size() != 0 || pos != ogg.length) {
            throw new IOException("Incomplete Ogg file");
        }

        return packets;
    }
}