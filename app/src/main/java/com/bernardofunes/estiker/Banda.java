package com.bernardofunes.estiker;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Banda de tiempo para elegir el tramo del video: máximo 10 segundos. */
final class Banda extends View {
    interface Cambio {
        void tramo(long ini, long fin, boolean soltado);
    }

    static final long MIN = 500;
    final long total, max;
    long ini, fin;
    long cabezal = -1;
    private final Bitmap[] vistas = new Bitmap[8];
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Cambio cambio;
    private final float margen, asa;
    private int agarre;  // 1 inicio, 2 fin, 3 todo
    private float toqueX;
    private long toqueIni, toqueFin;

    Banda(Context c, long total, long max, long ini, long fin, Cambio cambio) {
        super(c);
        this.total = Math.max(1, total);
        this.max = max;
        this.ini = ini;
        this.fin = fin;
        this.cambio = cambio;
        margen = Ui.dp(c, 14);
        asa = Ui.dp(c, 14);
        setContentDescription("Tramo del video");
    }

    void vista(int i, Bitmap b) {
        vistas[i] = b;
        invalidate();
    }

    int cuantas() {
        return vistas.length;
    }

    private float aX(long t) {
        return margen + (getWidth() - 2 * margen) * t / (float) total;
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 60));
    }

    @Override
    protected void onDraw(Canvas c) {
        float al = getHeight(), an = getWidth(), r = Ui.dp(getContext(), 8);
        int s = c.save();
        Path k = new Path();
        k.addRoundRect(margen, 0, an - margen, al, r, r, Path.Direction.CW);
        c.clipPath(k);
        c.drawColor(0xFF1E1E1E);
        float w = (an - 2 * margen) / vistas.length;
        for (int i = 0; i < vistas.length; i++) {
            if (vistas[i] == null) continue;
            Bitmap b = vistas[i];
            float e = Math.max(w / b.getWidth(), al / b.getHeight());
            int sw = Math.round(w / e), sh = Math.round(al / e);
            int sx = (b.getWidth() - sw) / 2, sy = (b.getHeight() - sh) / 2;
            c.drawBitmap(b, new Rect(sx, sy, sx + sw, sy + sh),
                    new RectF(margen + i * w, 0, margen + (i + 1) * w + 1, al), p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xB0181818);
        float a = aX(ini), b = aX(fin);
        c.drawRect(margen, 0, a, al, p);
        c.drawRect(b, 0, an - margen, al, p);
        c.restoreToCount(s);
        float g = Ui.dp(getContext(), 2.5f);
        if (cabezal >= ini && cabezal <= fin) {
            p.setColor(0xCCFFFFFF);
            float x = aX(cabezal);
            c.drawRect(x - g / 3, g, x + g / 3, al - g, p);
        }
        p.setColor(0xFFFFFFFF);
        c.drawRect(a, 0, b, g, p);
        c.drawRect(a, al - g, b, al, p);
        c.drawRoundRect(a - asa, 0, a, al, r / 1.6f, r / 1.6f, p);
        c.drawRoundRect(b, 0, b + asa, al, r / 1.6f, r / 1.6f, p);
        p.setColor(Ui.VERDE);
        float m = al * 0.28f;
        c.drawRoundRect(a - asa / 2 - g / 2, m, a - asa / 2 + g / 2, al - m, g, g, p);
        c.drawRoundRect(b + asa / 2 - g / 2, m, b + asa / 2 + g / 2, al - m, g, g, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                float a = aX(ini) - asa / 2, b = aX(fin) + asa / 2, zona = Ui.dp(getContext(), 26);
                float da = Math.abs(x - a), db = Math.abs(x - b);
                agarre = da < zona && da <= db ? 1 : db < zona ? 2 : 3;
                toqueX = x;
                toqueIni = ini;
                toqueFin = fin;
                if (agarre == 3 && (x < aX(ini) || x > aX(fin))) {  // tocar fuera lleva el tramo ahí
                    long l = fin - ini, t = (long) ((x - margen) / (getWidth() - 2 * margen) * total) - l / 2;
                    ini = Math.max(0, Math.min(total - l, t));
                    fin = ini + l;
                    toqueIni = ini;
                    toqueFin = fin;
                    avisar(false);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                long d = (long) ((x - toqueX) / (getWidth() - 2 * margen) * total);
                long minimo = Math.min(MIN, total);
                if (agarre == 1) {
                    ini = Math.max(0, Math.min(fin - minimo, toqueIni + d));
                    if (fin - ini > max) fin = ini + max;
                } else if (agarre == 2) {
                    fin = Math.min(total, Math.max(ini + minimo, toqueFin + d));
                    if (fin - ini > max) ini = fin - max;
                } else {
                    long l = toqueFin - toqueIni;
                    ini = Math.max(0, Math.min(total - l, toqueIni + d));
                    fin = ini + l;
                }
                avisar(false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                avisar(true);
                return true;
            default:
                return true;
        }
    }

    private void avisar(boolean soltado) {
        invalidate();
        cambio.tramo(ini, fin, soltado);
    }
}
