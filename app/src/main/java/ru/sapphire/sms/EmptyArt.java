package ru.sapphire.sms;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Decorative illustration for the empty schedule and history. */
final class EmptyArt extends View {
    private static final int WIDTH = 184, HEIGHT = 156;
    private final Paint brush = new Paint();
    private final boolean dark;
    private Bitmap art;

    EmptyArt(Context context, boolean dark) {
        super(context);
        this.dark = dark;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    // Rasterize only the illustration, not the entire width of the row.
    // A bitmap canvas also supports soft path shadows on Android 8.
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w == 0 || h == 0) return;
        float s = Math.min(w / (float) WIDTH, h / (float) HEIGHT);
        int bw = Math.round(s * WIDTH), bh = Math.round(s * HEIGHT);
        if (bw == 0 || bh == 0) return;
        if (art != null && art.getWidth() == bw && art.getHeight() == bh) return;
        art = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        art.setDensity(Bitmap.DENSITY_NONE);
        Canvas c = new Canvas(art);
        c.scale(s, s);
        bubble(c);
        clock(c);
        sparkle(c, 153, 32, 6);
        sparkle(c, 165, 44, 2.8f);
        sparkle(c, 21, 112, 4.5f);
    }

    @Override protected void onDraw(Canvas c) {
        if (art != null) c.drawBitmap(art, (getWidth() - art.getWidth()) / 2,
                (getHeight() - art.getHeight()) / 2, null);
    }

    private Paint fill(int color) {
        brush.reset();
        brush.setAntiAlias(true);
        brush.setColor(color);
        return brush;
    }

    private Paint linear(float x, float y, float x2, float y2, int... colors) {
        Paint p = fill(0xFFFFFFFF);
        p.setShader(new LinearGradient(x, y, x2, y2, colors, null, Shader.TileMode.CLAMP));
        return p;
    }

    private Paint light(float x, float y, float r, int inner, int outer) {
        Paint p = fill(0xFFFFFFFF);
        p.setShader(new RadialGradient(x, y, r, inner, outer, Shader.TileMode.CLAMP));
        return p;
    }

    private Paint stroke(Paint p, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(width);
        return p;
    }

    private void bubble(Canvas c) {
        c.save();
        c.rotate(-10, 80, 63);
        Path b = new Path();
        b.moveTo(52, 21);
        b.lineTo(106, 19);
        b.cubicTo(131, 18, 140, 29, 140, 51);
        b.lineTo(140, 69);
        b.cubicTo(140, 92, 130, 102, 106, 101);
        b.lineTo(71, 100);
        b.cubicTo(66, 100, 65, 102, 61, 105);
        b.cubicTo(53, 112, 45, 115, 36, 116);
        b.cubicTo(33, 116, 32, 114, 34, 111);
        b.cubicTo(38, 105, 40, 100, 40, 97);
        b.cubicTo(26, 93, 21, 83, 21, 68);
        b.lineTo(21, 53);
        b.cubicTo(21, 32, 30, 22, 52, 21);
        b.close();

        c.save();
        c.translate(.3f, 4);
        Paint base = linear(21, 57, 134, 87, 0xE272D5FF, 0xED1956DA,
                0xEB4BB8FF, 0xF01742C7, 0xEF7773FF);
        base.setShadowLayer(7, 0, 5, dark ? 0x9900093C : 0x512A54B1);
        c.drawPath(b, base);
        base.clearShadowLayer();
        c.translate(-.15f, -2);
        c.drawPath(b, base);
        c.restore();
        c.drawPath(b, linear(58, 18, 91, 105, 0xE765DFFF, 0xF120ABFF,
                0xF31C72FF, 0xF74248E6));
        c.drawPath(b, light(30, 84, 52, 0xBF24E5FF, 0x0024E5FF));
        c.drawPath(b, light(134, 24, 45, 0xACABA4FF, 0x00ABA4FF));
        c.drawPath(b, light(92, 63, 45, 0x3A1032DD, 0x001032DD));

        Path gleam = new Path();
        gleam.moveTo(26, 60);
        gleam.cubicTo(24, 38, 30, 26, 52, 25);
        gleam.lineTo(106, 23);
        gleam.cubicTo(122, 22, 131, 27, 134, 39);
        gleam.cubicTo(100, 35, 75, 67, 26, 60);
        gleam.close();
        c.drawPath(gleam, linear(64, 21, 71, 61, 0x9FFFFFFF, 0x15F4FFFF, 0x04EDFFFF));
        c.drawPath(b, stroke(linear(65, 18, 92, 105, 0xF4FFFFFF,
                0x6CB7F4FF, 0x373464F8, 0xAA7DDEFF), 1.6f));
        Path rim = new Path();
        rim.moveTo(25, 50);
        rim.cubicTo(26, 31, 35, 26, 52, 25);
        rim.lineTo(91, 23.5f);
        c.drawPath(rim, stroke(linear(25, 47, 86, 20, 0x12FFFFFF,
                0xF8FFFFFF, 0x70FFFFFF, 0x00FFFFFF), 2.1f));
        rim.rewind();
        rim.moveTo(107, 22);
        rim.cubicTo(131, 22, 136, 34, 137, 51);
        c.drawPath(rim, stroke(linear(108, 24, 137, 49, 0x00FFFFFF,
                0xD6FFFFFF, 0x00FFFFFF), 1.7f));
        rim.rewind();
        rim.moveTo(27, 78);
        rim.cubicTo(31, 96, 45, 93, 46, 97);
        rim.cubicTo(47, 100, 44, 106, 41, 110);
        c.drawPath(rim, stroke(linear(33, 78, 40, 110, 0x00CBFFFF,
                0x84E2FFFF, 0x00ECFFFF), 2));
        dot(c, 56);
        dot(c, 80);
        dot(c, 104);
        c.restore();
    }

    private void dot(Canvas c, float x) {
        Paint base = fill(0xFFA8D6FF);
        base.setShadowLayer(3, 0, 2, 0x772139B0);
        c.drawCircle(x, 61, 7.7f, base);
        c.drawCircle(x, 59.6f, 7.6f, light(x - 2, 56, 12, 0xFFFFFFFF, 0xFFD8EAFF));
        c.drawCircle(x, 59.6f, 7.4f, stroke(fill(0xC6FFFFFF), .8f));
        c.drawOval(x - 4, 54, x + 2, 57, fill(0xE6FFFFFF));
    }

    private void clock(Canvas c) {
        c.save();
        c.translate(128, 103);
        c.drawCircle(-2, 0, 44, light(-2, 0, 44, 0xD9142C83, 0x00142C83));
        Paint edge = linear(-32, -20, 31, 24, 0xFFB5E4FF, 0xFF5C95E7,
                0xFFD5F7FF, 0xFF567AD4, 0xFFA6BCFF);
        edge.setShadowLayer(7, 1, 4, dark ? 0xAA000939 : 0x69223D94);
        c.drawCircle(0, 2.5f, 37, edge);
        c.drawCircle(0, 0, 37.5f, linear(-16, -35, 20, 35, 0xFFFFFFFF,
                0xFFC7F0FF, 0xFF86B6FC, 0xFFEDFFFF, 0xFFB3CCFF));
        c.drawCircle(0, 0, 36.6f, stroke(fill(0xDAFFFFFF), 1.3f));
        c.drawCircle(0, 0, 33.8f, linear(-10, -33, 13, 30,
                0xFF658BDA, 0xFFB8D7FD, 0xFFFFFFFF));
        c.drawCircle(0, 0, 32.5f, light(-7, -7, 43, 0xFFFFFFFF, 0xFFCEE4FF));
        c.drawCircle(0, 0, 32.5f, linear(-2, -32, 0, -23, 0x3497C1F2, 0x0097C1F2));
        c.drawArc(-35, -35, 35, 35, 199, 73, false, stroke(fill(0xECFFFFFF), 2));
        c.drawArc(-35, -35, 35, 35, 15, 31, false, stroke(fill(0xBEFFFFFF), 1.5f));

        Path glass = new Path();
        glass.moveTo(-31, 1);
        glass.cubicTo(-32, -31, 9, -44, 26, -17);
        glass.cubicTo(5, -17, -10, 0, -31, 1);
        c.drawPath(glass, linear(0, -31, 0, 0, 0x35FFFFFF, 0xCFFFFFFF));
        Paint ticks = stroke(fill(0xFF7593BB), .65f);
        c.save();
        for (int i = 0; i < 60; i++) {
            boolean hour = i % 5 == 0;
            ticks.setStrokeWidth(hour ? 1.8f : .65f);
            ticks.setColor(hour ? 0xFF2D5186 : 0xFF92AACC);
            c.drawLine(0, -28, 0, hour ? -24.4f : -26.8f, ticks);
            c.rotate(6);
        }
        c.restore();
        Paint hand = stroke(fill(0xFF132D57), 4.3f);
        hand.setShadowLayer(1.5f, 0, 1, 0x5830598D);
        c.drawLine(0, 0, -12.8f, -8.6f, hand);
        hand.setStrokeWidth(3.2f);
        c.drawLine(0, 0, 15.5f, -14, hand);
        c.drawCircle(0, 0, 3.6f, fill(0xFF132D57));
        c.drawCircle(0, 0, 1.65f, fill(0xFF74CFFF));
        c.restore();
    }

    private void sparkle(Canvas c, float x, float y, float r) {
        c.save();
        c.translate(x, y);
        Path star = new Path();
        float u = .15f * r, v = .25f * r;
        star.moveTo(0, -r);
        star.cubicTo(u, -v, v, -u, r, 0);
        star.cubicTo(v, u, u, v, 0, r);
        star.cubicTo(-u, v, -v, u, -r, 0);
        star.cubicTo(-v, -u, -u, -v, 0, -r);
        star.close();
        Paint shine = dark ? fill(0xFFE6F9FF)
                : linear(0, -r, 0, r, 0xFF73D6FF, 0xFF3179FB);
        shine.setShadowLayer(2, 0, 0, dark ? 0x998DEEFF : 0x444A87FF);
        c.drawPath(star, shine);
        c.restore();
    }
}
