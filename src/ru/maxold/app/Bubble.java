package ru.maxold.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** Облачко сообщения с хвостиком: зелёное для своих, серое для чужих. */
final class Bubble extends Drawable {
    private final boolean mine;
    private final Context ctx;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF body = new RectF();
    private final Path tail = new Path();
    private final Path edge = new Path();

    Bubble(Context ctx, boolean mine) {
        this.ctx = ctx;
        this.mine = mine;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1);
        line.setColor(mine ? 0xff4f9a2f : 0xff9a9fa8);
        if (Skin.custom) line.setColor(Skin.mix(mine ? Skin.primary : Skin.secondary, 0, 24));
        if (Skin.dark) line.setColor(Skin.LINE);
    }

    /** Ширина хвостика: именно столько внутреннего отступа нужно с этой стороны. */
    static int tailWidth(Context c) { return Skin.dp(c, 7); }

    @Override
    protected void onBoundsChange(Rect b) {
        int top = mine ? 0xffbdee94 : 0xfffafafa;
        int bottom = mine ? 0xff7ccb4b : 0xffdadde2;
        if (Skin.custom) {
            int base = mine ? Skin.primary : Skin.secondary;
            top = Skin.mix(base, -1, 85);
            bottom = Skin.mix(base, -1, mine ? 55 : 68);
        }
        if (Skin.dark) {
            int base = mine ? (Skin.custom ? Skin.primary : 0xff5ab033) : (Skin.custom ? Skin.secondary : 0xff5b6b80);
            top = Skin.mix(base, 0, 55);
            bottom = Skin.mix(base, 0, 68);
        }
        fill.setShader(new LinearGradient(0, b.top, 0, b.bottom, top, bottom, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        int t = tailWidth(ctx), r = Skin.dp(ctx, AppearanceProfiles.radius(ctx,0));
        body.set(b.left + (mine ? 0 : t), b.top, b.right - (mine ? t : 0), b.bottom - 1);
        float baseY = body.bottom;
        float x0 = mine ? body.right : body.left;      // край тела со стороны хвоста
        float dir = mine ? 1 : -1;                      // куда смотрит хвост
        tail.reset();
        tail.moveTo(x0 - dir * r, baseY - Skin.dp(ctx, 9));
        tail.lineTo(x0 + dir * t, baseY);
        tail.lineTo(x0 - dir * Skin.dp(ctx, 12), baseY);
        tail.close();
        edge.reset();
        edge.moveTo(x0 - dir * 1, baseY - Skin.dp(ctx, 9));
        edge.lineTo(x0 + dir * t, baseY);
        edge.lineTo(x0 - dir * Skin.dp(ctx, 12), baseY);

        c.drawRoundRect(body, r, r, fill);
        c.drawRoundRect(body, r, r, line);
        c.drawPath(tail, fill);       // закрашивает линию тела в основании хвоста
        c.drawPath(edge, line);
    }

    @Override public void setAlpha(int a) { fill.setAlpha(a); }

    @Override public void setColorFilter(ColorFilter f) { fill.setColorFilter(f); }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Фон переписки: голубая «льняная» полоска. */
    static Drawable stripes() {
        if (Skin.modern || Skin.dark) return new android.graphics.drawable.ColorDrawable(Skin.CHAT);
        Bitmap bmp = Bitmap.createBitmap(6, 1, Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 6; i++) bmp.setPixel(i, 0, Skin.custom ?
                Skin.mix(Skin.secondary, -1, i < 3 ? 87 : 92) : (i < 3 ? 0xffd8e0ec : 0xffe1e8f2));
        BitmapDrawable d = new BitmapDrawable(bmp);
        d.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.CLAMP);
        return d;
    }
}
