package ru.maxold.app;

public final class Opus {
    public static final boolean LOADED;
    static {
        boolean ok = false;
        try {
            System.loadLibrary("opus");
            ok = true;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        LOADED = ok;
    }

    public static native int initEncoder(int sampleRate, int channels, int bitrate);
    public static native byte[] encode(short[] pcm);
    public static native int initDecoder(int sampleRate, int channels);
    public static native short[] decode(byte[] packet, int frameSize);
    public static native void destroy();
}