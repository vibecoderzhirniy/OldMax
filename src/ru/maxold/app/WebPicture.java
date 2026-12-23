package ru.maxold.app;

import android.graphics.Bitmap;

final class WebPicture {
    static { System.loadLibrary("oldwebp"); }
    private static native long decode(String path, Bitmap target);

    static Bitmap read(String path, int max, long budget) {
        long bounds = decode(path,null);
        if (bounds == 0) return null;
        int w = (int)(bounds >>> 32), h = (int)bounds;
        while (Math.max(w,h) > max || (long)w*h > budget) {
            w = Math.max(1,w/2);
            h = Math.max(1,h/2);
        }
        Bitmap b = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        if (decode(path,b) != 0) return b;
        b.recycle();
        return null;
    }
}
