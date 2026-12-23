package ru.maxold.app;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import java.util.List;

public final class VoicePlayer {
    private static final int SAMPLE_RATE = 48000;

    public static void play(byte[] ogg) throws Exception {
        List<byte[]> packets = OggOpus.read(ogg);
        if (packets.isEmpty()) throw new Exception("Нет пакетов в файле");
        int err = Opus.initDecoder(SAMPLE_RATE, 1);
        if (err != 0) throw new Exception("Opus decoder: " + err);
        AudioTrack track = new AudioTrack(
                AudioManager.STREAM_MUSIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                SAMPLE_RATE * 2, AudioTrack.MODE_STREAM);
        track.play();
        try {
            for (byte[] p : packets) {
                short[] pcm = Opus.decode(p, SAMPLE_RATE / 50);
                if (pcm != null) track.write(pcm, 0, pcm.length);
            }
        } finally {
            try { track.stop(); } catch (Exception ignored) { }
            track.release();
            Opus.destroy();
        }
    }
}