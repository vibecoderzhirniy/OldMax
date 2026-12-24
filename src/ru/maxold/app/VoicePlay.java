package ru.maxold.app;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Воспроизведение голосовых: пауза, продолжение, прогресс. Состояние общее для всех плашек. */
final class VoicePlay {
    private static final int RATE = 16000;
    private static final Object DECODER = new Object();
    private static String url;
    private static AudioTrack track;
    private static int total, generation;
    private static boolean loading, playing;

    static synchronized boolean isLoading(String u) { return loading && u.equals(url); }

    static synchronized boolean isPlaying(String u) { return playing && u.equals(url); }

    /** Идёт загрузка, воспроизведение или пауза именно этого файла. */
    static synchronized boolean isCurrent(String u) {
        return u.equals(url) && (loading || track != null);
    }

    static synchronized float progress(String u) {
        if (!u.equals(url) || track == null || total <= 0) return 0f;
        int head;
        try {
            head = track.getPlaybackHeadPosition();
        } catch (Exception e) {
            return 0f;
        }
        if (head >= total) {
            android.util.Log.d("OldMax", "Голосовое воспроизведено: " + total + " PCM-отсчётов");
            release();
            return 0f;
        }
        return head / (float) total;
    }

    static synchronized void stop() { release(); }

    private static void release() {
        generation++;
        loading = false;
        playing = false;
        url = null;
        total = 0;
        if (track != null) {
            try { track.stop(); } catch (Exception ignored) { }
            track.release();
            track = null;
        }
    }

    static synchronized void toggle(final MainActivity ui, final String u) {
        toggle(ui,u,null);
    }

    static synchronized void toggle(final MainActivity ui, final String u, final byte[] local) {
        if (u.equals(url) && track != null) {
            if(playing && total>0 && track.getPlaybackHeadPosition()>=total){
                release();toggle(ui,u,local);return;
            }
            if (playing) {
                track.pause();
                playing = false;
            } else {
                track.play();
                playing = true;
            }
            return;
        }
        if (u.equals(url) && loading) return;
        release();
        url = u;
        loading = true;
        final int gen = ++generation;
        new Thread(new Runnable() {
            public void run() {
                try {
                    short[] pcm = decode(local == null ? Photos.download(ui, u) : local);
                    if (pcm == null || pcm.length == 0) throw new Exception("не удалось раскодировать");
                    AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, RATE,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            pcm.length * 2, AudioTrack.MODE_STATIC);
                    int written = t.write(pcm, 0, pcm.length);
                    if (written != pcm.length) {
                        t.release();
                        throw new IllegalStateException("Не удалось подготовить звук");
                    }
                    synchronized (VoicePlay.class) {
                        if (gen != generation) {
                            t.release();
                            return;
                        }
                        track = t;
                        total = pcm.length;
                        loading = false;
                        playing = true;
                        t.play();
                        android.util.Log.d("OldMax", "Воспроизведение голосового: " + total + " PCM-отсчётов");
                    }
                } catch (final Throwable e) {
                    synchronized (VoicePlay.class) {
                        if (gen == generation) release();
                    }
                    ui.runOnUiThread(new Runnable() {
                        public void run() {
                            Toast.makeText(ui, "Голосовое: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    /** Ogg Opus -> PCM 16 кГц, моно (декодер из вашей обёртки Opus). */
    private static short[] decode(byte[] d) throws Exception {
        synchronized (DECODER) {
            if (Opus.initDecoder(RATE, 1) != 0) throw new Exception("не запустился декодер Opus");
            List<short[]> chunks = new ArrayList<short[]>();
            ByteArrayOutputStream pkt = new ByteArrayOutputStream();
            int pos = 0, idx = 0, pre = 0, count = 0;
            while (pos + 27 <= d.length && d[pos] == 'O' && d[pos + 1] == 'g'
                    && d[pos + 2] == 'g' && d[pos + 3] == 'S') {
                int nseg = d[pos + 26] & 255;
                int off = pos + 27 + nseg;
                if (off > d.length) break;
                for (int i = 0; i < nseg; i++) {
                    int len = d[pos + 27 + i] & 255;
                    if (off + len > d.length) {
                        off = d.length;
                        break;
                    }
                    pkt.write(d, off, len);
                    off += len;
                    if (len < 255) {
                        byte[] p = pkt.toByteArray();
                        pkt.reset();
                        if (idx == 0) {
                            if (p.length >= 12) pre = ((p[10] & 255) | ((p[11] & 255) << 8)) / 3;
                        } else if (idx >= 2 && p.length > 0) {
                            short[] s = Opus.decode(p, 1920);
                            if (s != null) {
                                chunks.add(s);
                                count += s.length;
                            }
                        }
                        idx++;
                    }
                }
                pos = off;
            }
            if (count <= pre) return null;
            short[] out = new short[count - pre];
            int at = 0, skip = pre;
            for (short[] s : chunks) {
                int from = Math.min(skip, s.length);
                skip -= from;
                System.arraycopy(s, from, out, at, s.length - from);
                at += s.length - from;
            }
            return out;
        }
    }
}
