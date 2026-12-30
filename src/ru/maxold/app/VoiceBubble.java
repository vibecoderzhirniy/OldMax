package ru.maxold.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Плашка голосового: кнопка, волна с прогрессом и время. */
final class VoiceBubble extends View {
    private final MainActivity ui;
    private final String url;
    private final long ms;
    private final byte[] wave;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle = new Path();
    private Shader shader;

    VoiceBubble(MainActivity ui, String url, long ms, byte[] wave) {
        super(ui);
        this.ui = ui;
        this.url = url;
        this.ms = ms;
        this.wave = wave;
        setContentDescription("Голосовое сообщение, " + time(ms));
        setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                VoicePlay.toggle(VoiceBubble.this.ui, VoiceBubble.this.url);
                invalidate();
            }
        });
    }

    private int dp(int v) { return Skin.dp(getContext(), v); }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(dp(Skin.modern ? 202 : 170), w), dp(46));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        int r = dp(17), cy = h / 2;
        shader = new LinearGradient(0, cy - r, 0, cy + r, 0xffb4e88a, 0xff4a9f2b, Shader.TileMode.CLAMP);
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight(), r = dp(17), cx = dp(20), cy = h / 2;
        float frac = VoicePlay.progress(url);
        boolean playing = VoicePlay.isPlaying(url), loading = VoicePlay.isLoading(url);
        boolean busy = VoicePlay.isCurrent(url);

        p.setStyle(Paint.Style.FILL);
        p.setShader((Skin.material || Skin.metro || Skin.modern) ? null : shader);
        if ((Skin.material || Skin.metro || Skin.modern)) p.setColor(Skin.accent);
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        if (!(Skin.material || Skin.metro || Skin.modern)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1);
            p.setColor(0xff3f8a2a);
            c.drawCircle(cx, cy, r, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xffffffff);
        if (loading) {
            for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * dp(5), cy, dp(2), p);
        } else if (playing) {
            c.drawRect(cx - dp(5), cy - dp(6), cx - dp(1), cy + dp(6), p);
            c.drawRect(cx + dp(1), cy - dp(6), cx + dp(5), cy + dp(6), p);
        } else {
            triangle.reset();
            triangle.moveTo(cx - dp(4), cy - dp(7));
            triangle.lineTo(cx + dp(7), cy);
            triangle.lineTo(cx - dp(4), cy + dp(7));
            triangle.close();
            c.drawPath(triangle, p);
        }

        int left = cx + r + dp(10), right = w - dp(4), pitch = dp(4), bw = dp(2);
        int bars = Math.max(1, (right - left) / pitch), mid = cy - dp(6);
        for (int i = 0; i < bars; i++) {
            float amp = .25f;
            if (wave != null && wave.length > 0) {
                amp = Math.min(1f, Math.max(.08f, (wave[Math.min(wave.length - 1, i * wave.length / bars)] & 255) / 127f));
            }
            float half = Math.max(dp(1), amp * h * 0.22f);
            p.setColor((Skin.material || Skin.metro || Skin.modern) ? (i < frac * bars ? Skin.accent : Skin.mix(Skin.accent,Skin.BG,60))
                    : (i < frac * bars ? 0xff2a8a2a : 0xffa8c3a8));
            if (Skin.modern && !Flat.holo()) {
                c.drawRoundRect(new RectF(left + i * pitch, mid - half, left + i * pitch + bw, mid + half), dp(1), dp(1), p);
            } else c.drawRect(left + i * pitch, mid - half, left + i * pitch + bw, mid + half, p);
        }
        p.setColor(Skin.muted());
        p.setTextSize(dp(11));
        c.drawText(time(busy ? (long) (frac * ms) : ms) + (busy ? " / " + time(ms) : ""),
                left, h - dp(5), p);
        if (busy) postInvalidateDelayed(100);
    }
}
