package com.bernardofunes.estiker;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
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

/** Piezas de la interfaz: panel oscuro, verdes oficiales y letra Jost. */
final class Ui {
    static final int PANEL = 0xFF262626;
    static final int PANEL_ALTO = 0xFF303030;
    static final int VERDE = 0xFF014948, VERDE_MEDIO = 0xFF003535, VERDE_HONDO = 0xFF002223;
    static final int BLANCO = 0xFFFFFFFF, TENUE = 0xFFB9BDBC, LINEA = 0x33FFFFFF;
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
        t.setTypeface(c.getResources().getFont(R.font.jost_regular));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.12f);
        return t;
    }

    static TextView negrita(Context c, String s, float sp) {
        TextView t = texto(c, s, sp, BLANCO);
        t.setTypeface(c.getResources().getFont(R.font.jost_negrita));
        return t;
    }

    static Typeface medio(Context c) {
        return c.getResources().getFont(R.font.jost_medio);
    }

    static ImageView icono(Context c, int res, int color) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        i.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return i;
    }

    /** Botón principal (verde) o secundario (solo borde), con icono opcional. */
    static LinearLayout boton(Context c, int icono, String s, boolean principal, Runnable r) {
        LinearLayout b = new LinearLayout(c);
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(dp(c, 52));
        b.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        float radio = dp(c, 14);
        GradientDrawable g = caja(principal ? VERDE : 0x00000000, radio);
        g.setStroke(dp(c, 1), principal ? 0x40FFFFFF : 0x59FFFFFF);
        b.setBackground(tocable(g, radio));
        if (icono != 0) {
            ImageView i = icono(c, icono, BLANCO);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, 22), dp(c, 22));
            p.rightMargin = dp(c, 10);
            b.addView(i, p);
        }
        TextView t = texto(c, s, 16, BLANCO);
        t.setTypeface(medio(c));
        t.setGravity(Gravity.CENTER);
        b.addView(t, new LinearLayout.LayoutParams(W, W));
        b.setContentDescription(s);
        b.setFocusable(true);
        b.setOnClickListener(v -> r.run());
        return b;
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

    /** Opción elegible: verde con borde blanco cuando está activa. */
    static Drawable opcion(Context c, boolean activa, float radio) {
        GradientDrawable g = caja(activa ? VERDE : 0xFF333333, radio);
        g.setStroke(dp(c, activa ? 1.6f : 1), activa ? BLANCO : 0x1FFFFFFF);
        return tocable(g, radio);
    }

    static TextView ficha(Context c, String s, boolean activa, Runnable r) {
        TextView t = texto(c, s, 15, BLANCO);
        t.setTypeface(medio(c));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        t.setBackground(opcion(c, activa, dp(c, 12)));
        t.setSelected(activa);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    /** El renglón de la referencia: barrita verde a la izquierda y textos a la derecha. */
    static LinearLayout conBarra(Context c, View contenido) {
        LinearLayout f = new LinearLayout(c);
        View barra = new View(c);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF02605E, VERDE});
        g.setCornerRadius(dp(c, 1.5f));
        barra.setBackground(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, 5), M);
        p.rightMargin = dp(c, 14);
        f.addView(barra, p);
        f.addView(contenido, new LinearLayout.LayoutParams(0, W, 1));
        return f;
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
        e.setTypeface(c.getResources().getFont(R.font.jost_regular));
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        GradientDrawable g = caja(0xFF1E1E1E, dp(c, 12));
        g.setStroke(dp(c, 1), 0x33FFFFFF);
        e.setBackground(g);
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
        g.setColor(PANEL_ALTO);
        float r = dp(c, 26);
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

    static Drawable franja(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{VERDE, VERDE_MEDIO, VERDE_HONDO});
        GradientDrawable filo = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x66000000, 0x00000000});
        LayerDrawable l = new LayerDrawable(new Drawable[]{g, filo});
        l.setLayerWidth(1, dp(c, 10));
        l.setLayerGravity(1, Gravity.LEFT);
        return l;
    }

    static String tiempo(long ms) {
        return String.format(java.util.Locale.ROOT, "%d:%04.1f", ms / 60000, (ms % 60000) / 1000f);
    }

    private Ui() {
    }
}
