package ru.maxold.app;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Запись с микрофона (16 кГц, моно) и упаковка Opus-пакетов в корректный Ogg. */
final class VoiceRecorder {
    private static final int RATE = 16000, FRAME = 320, PRESKIP = 312, SERIAL = 0x4f6c6458;
    private static final int[] CRC = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int r = i << 24;
            for (int k = 0; k < 8; k++) r = (r & 0x80000000) != 0 ? (r << 1) ^ 0x04c11db7 : r << 1;
            CRC[i] = r;
        }
    }

    private volatile boolean recording;
    private AudioRecord rec;
    private Thread thread;
    private short[] all = new short[0];
    private volatile int length;

void start() throws Exception {
    if (recording || rec != null) return;

    if (!Opus.LOADED) {
        throw new Exception("Не загрузилась библиотека Opus");
    }

    int minSize = AudioRecord.getMinBufferSize(
            RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
    );

    if (minSize <= 0) {
        throw new Exception(
                "Микрофон не поддерживает запись 16000 Гц"
        );
    }

    int size = Math.max(minSize, 8192);

    final AudioRecord r = new AudioRecord(
            MediaRecorder.AudioSource.MIC,
            RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            size
    );

    try {
        if (r.getState() != AudioRecord.STATE_INITIALIZED) {
            throw new Exception("Не удалось открыть микрофон");
        }

        all = new short[RATE * 60];
        length = 0;

        r.startRecording();

        if (r.getRecordingState()
                != AudioRecord.RECORDSTATE_RECORDING) {
            throw new Exception("Микрофон не начал запись");
        }

        rec = r;
        recording = true;

        thread = new Thread(new Runnable() {
            public void run() {
                short[] buf = new short[1024];

                while (recording && length < all.length) {

                    int count = Math.min(
                            buf.length,
                            all.length - length
                    );

                    int n = r.read(buf, 0, count);

                    if (n < 0) {
                        break;
                    }

                    if (n == 0) {
                        android.os.SystemClock.sleep(10);
                        continue;
                    }

                    System.arraycopy(
                            buf, 0,
                            all, length,
                            n
                    );

                    length += n;
                }
            }
        }, "OldMax-Microphone");

        thread.start();

    } catch (Exception e) {
        recording = false;
        rec = null;
        thread = null;

        try {
            r.stop();
        } catch (Exception ignored) {
        }

        r.release();

        throw e;
    }
}

    /** Возвращает готовый OGG или null, если запись слишком короткая. */
    byte[] stop() throws Exception {
        return stop(false);
    }

    byte[] stop(boolean discard) throws Exception {
if (rec == null) return null;

recording = false;

AudioRecord r = rec;
Thread worker = thread;

try {
    r.stop();
} catch (Exception ignored) {
}

if (worker != null) {
    worker.join(2000);

    if (worker.isAlive()) {
        throw new Exception(
                "Поток микрофона не завершился"
        );
    }
}

r.release();

rec = null;
thread = null;

if (discard) return null;
if (length < 8000) {
    throw new Exception(
            "Запись слишком короткая. Удерживайте микрофон дольше"
    );
}

all = Arrays.copyOf(all, length);
        if (Opus.initEncoder(RATE, 1, 24000) != 0) throw new Exception("не запустился кодер Opus");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] head = new byte[19];
        System.arraycopy("OpusHead".getBytes("US-ASCII"), 0, head, 0, 8);
        head[8] = 1;
        head[9] = 1;
        head[10] = (byte) (PRESKIP & 255);
        head[11] = (byte) (PRESKIP >> 8);
        head[12] = (byte) (RATE & 255);
        head[13] = (byte) (RATE >> 8);
        page(out, 2, 0, 0, new byte[] {19}, 1, head, 19);
        byte[] tags = new byte[16];
        System.arraycopy("OpusTags".getBytes("US-ASCII"), 0, tags, 0, 8);
        page(out, 0, 0, 1, new byte[] {16}, 1, tags, 16);

        int frames = (length + FRAME - 1) / FRAME;
        byte[] segs = new byte[255];
        byte[] data = new byte[255 * 255];
        int nseg = 0, dl = 0, seq = 2;
        short[] frame = new short[FRAME];
        for (int f = 0; f < frames; f++) {
            Arrays.fill(frame, (short) 0);
            System.arraycopy(all, f * FRAME, frame, 0, Math.min(FRAME, length - f * FRAME));
            byte[] pkt = Opus.encode(frame);
            if (pkt == null || pkt.length == 0) throw new Exception("кодер вернул пустой пакет");
            int need = pkt.length / 255 + 1;
            if (nseg + need > 255 || dl + pkt.length > data.length) {
                page(out, 0, (long) f * 960, seq++, segs, nseg, data, dl);
                nseg = 0;
                dl = 0;
            }
            for (int k = 0; k < pkt.length / 255; k++) segs[nseg++] = (byte) 255;
            segs[nseg++] = (byte) (pkt.length % 255);
            System.arraycopy(pkt, 0, data, dl, pkt.length);
            dl += pkt.length;
            if (f == frames - 1) {
                page(out, 4, (long) length * 3 + PRESKIP, seq++, segs, nseg, data, dl);
            }
        }
        return out.toByteArray();
    }

    private static void page(ByteArrayOutputStream out, int type, long gp, int seq,
                             byte[] segs, int nseg, byte[] data, int dlen) {
        byte[] p = new byte[27 + nseg + dlen];
        p[0] = 'O'; p[1] = 'g'; p[2] = 'g'; p[3] = 'S';
        p[5] = (byte) type;
        for (int i = 0; i < 8; i++) p[6 + i] = (byte) (gp >>> (8 * i));
        for (int i = 0; i < 4; i++) {
            p[14 + i] = (byte) (SERIAL >>> (8 * i));
            p[18 + i] = (byte) (seq >>> (8 * i));
        }
        p[26] = (byte) nseg;
        System.arraycopy(segs, 0, p, 27, nseg);
        System.arraycopy(data, 0, p, 27 + nseg, dlen);
        int c = 0;
        for (int i = 0; i < p.length; i++) c = (c << 8) ^ CRC[((c >>> 24) & 255) ^ (p[i] & 255)];
        for (int i = 0; i < 4; i++) p[22 + i] = (byte) (c >>> (8 * i));
        out.write(p, 0, p.length);
    }

    int getDurationMs() { return length * 1000 / RATE; }

    byte[] getWave() {
        byte[] wave = new byte[80];
        int[] peaks = new int[80];
        int step = Math.max(1, all.length / 80), top = 1;
        for (int i = 0; i < 80; i++) {
            int peak = 0;
            for (int k = i * step; k < Math.min(all.length, (i + 1) * step); k++) {
                peak = Math.max(peak, Math.abs((int) all[k]));
            }
            peaks[i] = peak;
            top = Math.max(top, peak);
        }
        for (int i = 0; i < 80; i++) wave[i] = (byte) Math.max(1, peaks[i] * 127 / top);
        return wave;
    }
    
}
