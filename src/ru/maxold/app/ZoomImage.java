package ru.maxold.app;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.ImageView;

final class ZoomImage extends ImageView {
    private final Matrix transform = new Matrix();
    private final GestureDetector taps;
    private final ScaleGestureDetector pinch;
    private float fit, scale, x, y, fx, fy;
    private boolean multi;

    ZoomImage(Context context) {
        super(context);
        setScaleType(ScaleType.MATRIX);
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            public boolean onScaleBegin(ScaleGestureDetector d) {
                fx = d.getFocusX();
                fy = d.getFocusY();
                return fit > 0;
            }
            public boolean onScale(ScaleGestureDetector d) {
                zoom(scale * d.getScaleFactor(), fx, fy, d.getFocusX(), d.getFocusY());
                fx = d.getFocusX();
                fy = d.getFocusY();
                return true;
            }
        });
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onDoubleTap(MotionEvent e) {
                zoom(scale > fit * 1.05f ? fit : fit * 2.5f, e.getX(), e.getY(), e.getX(), e.getY());
                return true;
            }
            public boolean onSingleTapConfirmed(MotionEvent e) {
                return !multi && performClick();
            }
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (!multi && scale > fit) { x -= dx; y -= dy; apply(); }
                return true;
            }
        });
    }

    public void setImageDrawable(Drawable d) {
        super.setImageDrawable(d);
        resetFit();
    }

    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        resetFit();
    }

    private void resetFit() {
        Drawable d = getDrawable();
        fit = 0;
        if (d == null || d.getIntrinsicWidth() <= 0 || d.getIntrinsicHeight() <= 0
                || getWidth() <= 0 || getHeight() <= 0) return;
        fit = scale = Math.min((float)getWidth()/d.getIntrinsicWidth(), (float)getHeight()/d.getIntrinsicHeight());
        x = y = 0;
        apply();
    }

    private void zoom(float next, float oldX, float oldY, float newX, float newY) {
        if (fit <= 0 || !(next > 0)) return;
        next = Math.max(fit, Math.min(6 * fit, next));
        x = newX - (oldX - x) * next / scale;
        y = newY - (oldY - y) * next / scale;
        scale = next;
        apply();
    }

    private static float bound(float offset, float gap) {
        return gap >= 0 ? gap / 2 : Math.max(gap, Math.min(0, offset));
    }

    private void apply() {
        x = bound(x, getWidth() - getDrawable().getIntrinsicWidth() * scale);
        y = bound(y, getHeight() - getDrawable().getIntrinsicHeight() * scale);
        transform.setScale(scale,scale);
        transform.postTranslate(x,y);
        setImageMatrix(transform);
    }

    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) multi = false;
        if (e.getPointerCount() > 1) multi = true;
        pinch.onTouchEvent(e);
        taps.onTouchEvent(e);
        return true;
    }
}
