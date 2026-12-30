package ru.maxold.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Галочки доставки: одна серая (отправлено) или две синие (прочитано), без шрифтовых символов. */
final class TickView extends View {
    private final boolean read;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    TickView(Context c, boolean read) {
        super(c);
        this.read = read;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1.5f, c.getResources().getDisplayMetrics().density * 1.6f));
        p.setColor(Aero.active()?(read?0xffffffff:0xffb5d5ef):Flat.holo()?(read?Skin.accent:Skin.FADED):Skin.metro?Metro.onAccent():Skin.material ? (read ? Skin.accent : Skin.muted()) : (read ? 0xff2a8ae0 : 0xff8a9a8a));
    }

    private void check(Canvas c, float x, float w, float h) {
        path.reset();
        path.moveTo(x + w * 0.04f, h * 0.55f);
        path.lineTo(x + w * 0.22f, h * 0.9f);
        path.lineTo(x + w * 0.60f, h * 0.1f);
        c.drawPath(path, p);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (read) {
            check(c, 0, w, h);
            check(c, w * 0.34f, w, h);
        } else {
            check(c, w * 0.17f, w, h);
        }
    }
}
