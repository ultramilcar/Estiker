package com.bernardofunes.estiker;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import java.util.function.IntConsumer;

/** Menú inferior: la opción activa sube en un círculo y la barra se curva a su alrededor. */
final class Barra extends FrameLayout {
    static final int CUERPO = 66, BULTO = 24;

    private final String[] nombres;
    private final Drawable[] iconos;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path forma = new Path();
    private final IntConsumer alTocar;
    private int activa;
    private int aviso = -1;
    private float pos;
    private int margenAbajo;
    private ValueAnimator anim;

    Barra(Context c, int[] ics, String[] nombres, int activa, IntConsumer alTocar) {
        super(c);
        setWillNotDraw(false);
        this.nombres = nombres;
        this.alTocar = alTocar;
        this.activa = activa;
        pos = activa;
        iconos = new Drawable[ics.length];
        t.setTypeface(Ui.medio(c));
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(12 * c.getResources().getDisplayMetrics().scaledDensity);
        for (int i = 0; i < ics.length; i++) {
            iconos[i] = c.getDrawable(ics[i]).mutate();
            int k = i;
            View v = new View(c);
            v.setContentDescription(nombres[i]);
            v.setOnClickListener(x -> {
                x.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                alTocar.accept(k);
            });
            addView(v);
        }
    }

    void margen(int abajo) {
        margenAbajo = abajo;
        requestLayout();
    }

    /** Punto de aviso sobre una opción, o -1 para ninguno. */
    void avisar(int i) {
        aviso = i;
        invalidate();
    }

    void activar(int i) {
        if (i == activa) return;
        activa = i;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(pos, i);
        anim.setDuration(320);
        anim.setInterpolator(new PathInterpolator(0.3f, 0, 0.1f, 1));
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private float lado() {
        return Ui.dp(getContext(), 10);
    }

    private float centro(float i) {
        float w = (getWidth() - 2 * lado()) / nombres.length;
        return lado() + w * (i + .5f);
    }

    @Override
    protected void onMeasure(int w, int h) {
        int an = MeasureSpec.getSize(w), al = Ui.dp(getContext(), CUERPO + BULTO) + margenAbajo;
        int c = MeasureSpec.makeMeasureSpec((int) ((an - 2 * lado()) / nombres.length), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(c, MeasureSpec.makeMeasureSpec(Ui.dp(getContext(), CUERPO), MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(an, al);
    }

    @Override
    protected void onLayout(boolean ch, int l, int ar, int r, int b) {
        int y = Ui.dp(getContext(), BULTO);
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            int x = Math.round(centro(i) - v.getMeasuredWidth() / 2f);
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
            v.setSelected(i == activa);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float top = BULTO * d, cx = centro(pos), m = 50 * d;
        forma.rewind();
        forma.moveTo(0, top);
        forma.lineTo(cx - m, top);
        forma.cubicTo(cx - 28 * d, top, cx - 29 * d, 0, cx, 0);
        forma.cubicTo(cx + 29 * d, 0, cx + 28 * d, top, cx + m, top);
        forma.lineTo(getWidth(), top);
        forma.lineTo(getWidth(), getHeight());
        forma.lineTo(0, getHeight());
        forma.close();
        p.setColor(Ui.TARJETA);
        c.drawPath(forma, p);
        p.setColor(Ui.AZUL);
        float cy = top + 9 * d;
        c.drawCircle(cx, cy, 24 * d, p);
        for (int i = 0; i < iconos.length; i++) {
            float f = Math.max(0, 1 - Math.abs(pos - i) * 1.6f);
            float x = centro(i), y = top + 23 * d + (cy - top - 23 * d) * f;
            float r = 12 * d;
            int color = mezcla(Ui.TENUE, Ui.BLANCO, f);
            iconos[i].setTint(color);
            iconos[i].setBounds((int) (x - r), (int) (y - r), (int) (x + r), (int) (y + r));
            iconos[i].draw(c);
            t.setColor(color);
            c.drawText(nombres[i], x, top + 53 * d, t);
            if (i == aviso) {
                p.setColor(i == activa ? Ui.BLANCO : Ui.AZUL);
                c.drawCircle(x + 13 * d, y - 10 * d, 4.5f * d, p);
            }
        }
    }

    private static int mezcla(int a, int b, float f) {
        int r = 0xFF;
        for (int s = 16; s >= 0; s -= 8) {
            int x = a >> s & 255, y = b >> s & 255;
            r = r << 8 | Math.round(x + (y - x) * f);
        }
        return r;
    }
}
