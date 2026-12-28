package io.github.alexandregaymard.mesbalises;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Logo d'une balise : sa couleur dit laquelle, sa forme dit où elle est. Même dessin que dans carte.html. */
class Logo extends Drawable {
    static final int NEUTRAL = 0, NEAR = 1, HOME = 2, AWAY = 3;
    /** Fond, abeille et contour, dans l'ordre d'Ui.COLORS. */
    private static final int[][] COLORS = {{0xFF2A45C8, 0xFFFFFFFF, 0xFFFFFFFF}, {0xFFFFFFFF, 0xFF2391C0, 0xFF8FA6CC},
            {0xFF1B1A1E, 0xFF5CC3EA, 0xFF7F8AA3}};
    private static final int GREEN = 0xFF1F9D6B, ORANGE = 0xFFE2703A;

    private final int[] colors;
    private final int state;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Canvas canvas;

    Logo(int color, int state) {
        colors = COLORS[color];
        this.state = state;
    }

    /** Le dessin tient dans un carré de 100, centré en 0. */
    @Override public void draw(Canvas c) {
        canvas = c;
        c.save();
        c.translate(getBounds().exactCenterX(), getBounds().exactCenterY());
        float scale = Math.min(getBounds().width(), getBounds().height()) / 100f;
        c.scale(scale, scale);
        if (state == HOME) home();
        else if (state == AWAY) away();
        else near();
        c.restore();
    }

    private void near() {
        if (state == NEUTRAL) canvas.scale(1.25f, 1.25f);
        canvas.drawCircle(0, 0, 31, fill(colors[0]));
        canvas.drawCircle(0, 0, 31, line(colors[2], 3));
        bee(1);
        if (state == NEUTRAL) return;
        line(GREEN, 4.5f);
        canvas.drawArc(-41, -41, 41, 41, 151, 58, false, paint);
        canvas.drawArc(-41, -41, 41, 41, -29, 58, false, paint);
    }

    private void home() {
        Path p = new Path();
        p.moveTo(0, -41);
        p.lineTo(38, -10);
        p.lineTo(38, 28);
        p.quadTo(38, 35, 31, 35);
        p.lineTo(-31, 35);
        p.quadTo(-38, 35, -38, 28);
        p.lineTo(-38, -10);
        p.close();
        canvas.drawPath(p, fill(colors[0]));
        canvas.drawPath(p, line(colors[2], 3));
        canvas.translate(0, 7);
        bee(1);
    }

    private void away() {
        Path p = new Path();
        p.moveTo(0, 45);
        p.cubicTo(-10, 30, -32, 16, -32, -8);
        p.arcTo(-32, -40, 32, 24, 180, 180, false);
        p.cubicTo(32, 16, 10, 30, 0, 45);
        p.close();
        canvas.drawPath(p, fill(colors[0]));
        line(ORANGE, 4).setPathEffect(new DashPathEffect(new float[]{7, 5}, 0));
        paint.setStrokeCap(Paint.Cap.BUTT);
        canvas.drawPath(p, paint);
        canvas.save();
        canvas.translate(0, -6);
        bee(.75f);
        canvas.restore();
        canvas.drawCircle(27, -31, 11, fill(ORANGE));
        canvas.drawLine(27, -37, 27, -30, line(0xFFFFFFFF, 3.5f));
        canvas.drawPoint(27, -25.2f, paint);
    }

    private void bee(float alpha) {
        int bee = fade(colors[1], alpha), wing = fade(colors[1], alpha * .6f);
        for (int side = -1; side <= 1; side += 2) {
            canvas.save();
            canvas.rotate(-28 * side, 13 * side, -6);
            canvas.drawOval(13 * side - 12, -13, 13 * side + 12, 1, fill(wing));
            canvas.restore();
            Path antenna = new Path();
            antenna.moveTo(3 * side, -19);
            antenna.quadTo(5 * side, -25, 10 * side, -25);
            canvas.drawPath(antenna, line(bee, 2));
        }
        canvas.drawCircle(0, -14, 6, fill(bee));
        Path body = new Path();
        body.moveTo(0, -9);
        body.cubicTo(10, -9, 11, 6, 0, 20);
        body.cubicTo(-11, 6, -10, -9, 0, -9);
        canvas.drawPath(body, fill(bee));
        line(colors[0], 3).setStrokeCap(Paint.Cap.BUTT);
        canvas.drawLine(-7.5f, -1, 7.5f, -1, paint);
        canvas.drawLine(-6.5f, 6, 6.5f, 6, paint);
        canvas.drawLine(-4, 12.5f, 4, 12.5f, paint);
    }

    private static int fade(int color, float alpha) { return color & 0xFFFFFF | Math.round(255 * alpha) << 24; }

    private Paint fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setPathEffect(null);
        paint.setColor(color);
        return paint;
    }

    private Paint line(int color, float width) {
        fill(color).setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        return paint;
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
