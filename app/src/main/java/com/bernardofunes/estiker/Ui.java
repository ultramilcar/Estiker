package com.bernardofunes.estiker;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Piezas de la interfaz: diseño plano, fondo azul noche, un solo azul de acento y letra Manrope. */
final class Ui {
    static final int FONDO = 0xFF0F1118, TARJETA = 0xFF1A1C28, PIEZA = 0xFF262939;
    static final int AZUL = 0xFF4169F7;
    static final int BLANCO = 0xFFFFFFFF, TENUE = 0xFFA1A5B4;
    static final int M = ViewGroup.LayoutParams.MATCH_PARENT, W = ViewGroup.LayoutParams.WRAP_CONTENT;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable caja(int color, float radio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radio);
        return g;
    }

    static Drawable tocable(Drawable fondo, float radio) {
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), fondo, caja(Color.WHITE, radio));
    }

    static TextView texto(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(c.getResources().getFont(R.font.manrope_regular));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.08f);
        return t;
    }

    static TextView negrita(Context c, String s, float sp) {
        TextView t = texto(c, s, sp, BLANCO);
        t.setTypeface(c.getResources().getFont(R.font.manrope_negrita));
        return t;
    }

    static Typeface medio(Context c) {
        return c.getResources().getFont(R.font.manrope_medio);
    }

    static ImageView icono(Context c, int res, int color) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        i.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return i;
    }

    /** Botón principal (azul) o secundario (neutro), con icono opcional. */
    static LinearLayout boton(Context c, int icono, String s, boolean principal, Runnable r) {
        LinearLayout b = new LinearLayout(c);
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(dp(c, 54));
        b.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        float radio = dp(c, 18);
        b.setBackground(tocable(caja(principal ? AZUL : PIEZA, radio), radio));
        if (icono != 0) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, 22), dp(c, 22));
            p.rightMargin = dp(c, 10);
            b.addView(icono(c, icono, BLANCO), p);
        }
        TextView t = texto(c, s, 16, BLANCO);
        t.setTypeface(medio(c));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 1), 0, dp(c, 2), 0);  // la última letra no se corta
        b.addView(t, new LinearLayout.LayoutParams(W, W));
        b.setContentDescription(s);
        b.setFocusable(true);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    /** Pastilla azul pequeña, para la acción de la cabecera. */
    static LinearLayout pastilla(Context c, int icono, String s, Runnable r) {
        LinearLayout b = boton(c, icono, s, true, r);
        b.setMinimumHeight(dp(c, 42));
        b.setPadding(dp(c, icono == 0 ? 18 : 12), dp(c, 4), dp(c, 18), dp(c, 4));
        b.setBackground(tocable(caja(AZUL, dp(c, 21)), dp(c, 21)));
        ((TextView) b.getChildAt(b.getChildCount() - 1)).setTextSize(15);
        if (icono != 0) ((LinearLayout.LayoutParams) b.getChildAt(0).getLayoutParams()).rightMargin = dp(c, 5);
        return b;
    }

    /** Etiqueta de borde fino. */
    static TextView etiqueta(Context c, String s) {
        TextView t = texto(c, s, 12.5f, TENUE);
        t.setPadding(dp(c, 10), dp(c, 5), dp(c, 10), dp(c, 5));
        GradientDrawable g = caja(0, dp(c, 9));
        g.setStroke(dp(c, 1), 0xFF353949);
        t.setBackground(g);
        return t;
    }

    /** Icono arriba y nombre abajo: la pieza con que se arman todas las herramientas. */
    static LinearLayout pieza(Context c, int icono, String s, boolean activa, Runnable r) {
        LinearLayout l = columna(c);
        l.setGravity(Gravity.CENTER);
        l.setPadding(dp(c, 4), dp(c, 11), dp(c, 4), dp(c, 10));
        l.setBackground(opcion(c, activa, dp(c, 16)));
        l.addView(icono(c, icono, BLANCO), new LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)));
        TextView t = texto(c, s, 12.5f, activa ? BLANCO : 0xFFD5D8E2);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        l.addView(t, lp(M, W, dp(c, 6)));
        l.setContentDescription(s.replace('\n', ' '));
        l.setSelected(activa);
        l.setOnClickListener(v -> r.run());
        return l;
    }

    static ImageView botonIcono(Context c, int icono, String desc, Runnable r) {
        ImageView i = icono(c, icono, BLANCO);
        int p = dp(c, 11);
        i.setPadding(p, p, p, p);
        i.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null, caja(Color.WHITE, dp(c, 23))));
        i.setContentDescription(desc);
        i.setOnClickListener(v -> r.run());
        return i;
    }

    /** Opción elegible: azul cuando está activa. */
    static Drawable opcion(Context c, boolean activa, float radio) {
        return tocable(caja(activa ? AZUL : PIEZA, radio), radio);
    }

    static TextView ficha(Context c, String s, boolean activa, Runnable r) {
        TextView t = texto(c, s, 15, BLANCO);
        t.setTypeface(medio(c));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 46));
        t.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        t.setBackground(opcion(c, activa, dp(c, 14)));
        t.setSelected(activa);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    static LinearLayout columna(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h, int arriba) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = arriba;
        return p;
    }

    static EditText campo(Context c, String pista, int max) {
        EditText e = new EditText(c);
        e.setHint(pista);
        e.setHintTextColor(0x80FFFFFF);
        e.setTextColor(BLANCO);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setTypeface(c.getResources().getFont(R.font.manrope_regular));
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setPadding(dp(c, 16), dp(c, 15), dp(c, 16), dp(c, 15));
        e.setBackground(caja(FONDO, dp(c, 16)));
        return e;
    }

    /** Hoja que sube desde abajo, para preguntas y opciones. */
    static Dialog hoja(Context c, View contenido) {
        Dialog d = new Dialog(c, R.style.Hoja);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout marco = new FrameLayout(c);
        LinearLayout caja = columna(c);
        int p = dp(c, 24);
        caja.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setColor(TARJETA);
        float r = dp(c, 28);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        caja.setBackground(g);
        caja.setClickable(true);
        caja.addView(contenido, new LinearLayout.LayoutParams(M, W));
        marco.addView(caja, new FrameLayout.LayoutParams(M, W, Gravity.BOTTOM));
        marco.setOnClickListener(v -> d.cancel());
        marco.setOnApplyWindowInsetsListener((v, i) -> {
            marco.setPadding(0, i.getSystemWindowInsetTop(), 0, 0);
            caja.setPadding(p, p, p, p + i.getSystemWindowInsetBottom());
            return i.consumeSystemWindowInsets();
        });
        d.setContentView(marco);
        Window w = d.getWindow();
        w.setLayout(M, M);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.setNavigationBarColor(0);
        w.setStatusBarColor(0);
        bordeABorde(w);
        return d;
    }

    @SuppressWarnings("deprecation")
    static void bordeABorde(Window w) {
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if (android.os.Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
    }

    /** Aviso o pregunta con uno o dos botones. */
    static Dialog aviso(Context c, String titulo, String mensaje, String si, Runnable alSi, String no) {
        LinearLayout l = columna(c);
        l.addView(negrita(c, titulo, 22));
        if (mensaje != null) l.addView(texto(c, mensaje, 16, TENUE), lp(M, W, dp(c, 10)));
        Dialog d = hoja(c, l);
        l.addView(boton(c, 0, si, true, () -> {
            d.dismiss();
            if (alSi != null) alSi.run();
        }), lp(M, W, dp(c, 22)));
        if (no != null) l.addView(boton(c, 0, no, false, d::dismiss), lp(M, W, dp(c, 10)));
        d.show();
        return d;
    }

    static String tiempo(long ms) {
        return String.format(java.util.Locale.ROOT, "%d:%04.1f", ms / 60000, (ms % 60000) / 1000f);
    }

    private Ui() {
    }
}
