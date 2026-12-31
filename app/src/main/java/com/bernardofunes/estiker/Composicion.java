package com.bernardofunes.estiker;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Todo lo que se puede hacer con un sticker, siempre dentro del cuadrado de 512 x 512. */
final class Composicion {
    static final int L = 512;

    static final int CUADRADO = 0, REDONDEADO = 1, CIRCULO = 2;
    static final int ARRIBA = 0, CENTRO = 1, ABAJO = 2;

    /** Fondos que no son un color. */
    static final int ORIGINAL = 1, TRANSPARENTE = 2;
    /** Únicos colores de fondo permitidos. */
    static final int[] PALETA = {0xFF0B0B0B, 0xFF1A1A1A, 0xFF333333, 0xFF6B6B6B, 0xFFD9D9D9, 0xFFFFFFFF};
    static final int[] COLORES_TEXTO = {0xFFFFFFFF, 0xFF0B0B0B, 0xFFD9D9D9, 0xFF014948, 0xFFFFD43B, 0xFFE5383B};
    static final String[] LETRAS = {"Estiker", "Cartel", "Cómic", "Cursiva", "Marcador"};

    int ancho, alto;  // de la imagen o el video
    /** Zona útil: la figura recortada, o toda la imagen. */
    final RectF util = new RectF();

    float escala, giro, x, y;
    int forma = CUADRADO;
    int fondo = ORIGINAL;
    String texto = "";
    int letra = 0, colorTexto = COLORES_TEXTO[0], posicion = ABAJO;
    boolean contorno = true;

    private static final Typeface[] tipos = new Typeface[LETRAS.length];
    private final Path mascara = new Path();
    private final Paint pinta = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint borra = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tinta = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Context ctx;

    Composicion(Context c, int ancho, int alto) {
        ctx = c.getApplicationContext();
        this.ancho = ancho;
        this.alto = alto;
        util.set(0, 0, ancho, alto);
        borra.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        llenar();
    }

    static synchronized Typeface tipo(Context c, int i) {
        if (tipos[i] == null) tipos[i] = Typeface.createFromAsset(c.getAssets(), "letras/" + (i + 1) + ".ttf");
        return tipos[i];
    }

    boolean conFigura() {
        return fondo != ORIGINAL;
    }

    /** El contenido cubre todo el cuadrado. */
    void llenar() {
        colocar(Math.max(L / util.width(), L / util.height()));
    }

    /** El contenido se ve completo. */
    void ajustar() {
        float margen = conFigura() ? 0.94f : 1f;
        colocar(Math.min(L / util.width(), L / util.height()) * margen);
    }

    private void colocar(float e) {
        giro = 0;
        escala = e;
        x = (ancho / 2f - util.centerX()) * e;
        y = (alto / 2f - util.centerY()) * e;
    }

    void girar90() {
        float[] c = centro();
        giro = normal((float) (Math.floor(giro / 90 + 1.001) * 90));
        llevar(c[0], c[1]);
    }

    /** Quita la inclinación sin cambiar el tamaño ni el lugar. Si ya está recto, vuelve a 0 grados. */
    void enderezar() {
        float[] c = centro();
        float recto = Math.round(giro / 90) * 90f;
        giro = Math.abs(giro - recto) < 0.05f ? 0 : normal(recto);
        llevar(c[0], c[1]);
    }

    void centrarHorizontal() {
        x += L / 2f - centro()[0];
    }

    void centrarVertical() {
        y += L / 2f - centro()[1];
    }

    boolean inclinado() {
        return Math.abs(giro - Math.round(giro / 90) * 90f) > 0.05f;
    }

    static float normal(float g) {
        g %= 360;
        return g > 180 ? g - 360 : g <= -180 ? g + 360 : g;
    }

    /** Centro de lo que se ve (la figura, si está recortada), en el lienzo. */
    float[] centro() {
        float[] p = {util.centerX(), util.centerY()};
        matriz().mapPoints(p);
        return p;
    }

    private void llevar(float cx, float cy) {
        float[] c = centro();
        x += cx - c[0];
        y += cy - c[1];
    }

    // ---- Gestos, con imán ----

    private float libreGiro, libreX, libreY, giroPedido;
    private boolean girando;
    boolean enCentroH, enCentroV;

    void empezarGesto() {
        libreGiro = giro;
        libreX = x;
        libreY = y;
        giroPedido = 0;
        girando = false;
        enCentroH = enCentroV = false;
    }

    boolean girando() {
        return girando;
    }

    /** Zoom y giro alrededor de (fx, fy), y desplazamiento; en unidades del lienzo. */
    void mover(float dx, float dy, float zoom, float grados, float fx, float fy) {
        // Al ampliar, los dedos siempre giran un poco: solo cuenta un giro claro.
        if (!girando) {
            giroPedido += grados;
            if (Math.abs(giroPedido) < 12) grados = 0;
            else {
                girando = true;
                grados = giroPedido - Math.signum(giroPedido) * 12;
            }
        }
        float base = Math.min(L / (float) ancho, L / (float) alto);
        float nueva = Math.max(base * 0.25f, Math.min(base * 14f, escala * zoom));
        zoom = nueva / escala;
        float px = libreX + L / 2f - fx, py = libreY + L / 2f - fy;
        double r = Math.toRadians(grados);
        float cx = (float) (px * Math.cos(r) - py * Math.sin(r)) * zoom;
        float cy = (float) (px * Math.sin(r) + py * Math.cos(r)) * zoom;
        escala = nueva;
        libreX = limitar(cx + fx - L / 2f + dx);
        libreY = limitar(cy + fy - L / 2f + dy);
        libreGiro = normal(libreGiro + grados);
        float recto = Math.round(libreGiro / 90) * 90f;
        giro = girando && Math.abs(libreGiro - recto) < 4 ? normal(recto) : libreGiro;
        x = libreX;
        y = libreY;
        float[] c = centro();
        enCentroH = Math.abs(c[0] - L / 2f) < 9;
        enCentroV = Math.abs(c[1] - L / 2f) < 9;
        if (enCentroH) x += L / 2f - c[0];
        if (enCentroV) y += L / 2f - c[1];
    }

    private float limitar(float v) {
        float m = L / 2f + Math.max(ancho, alto) * escala / 2f - 40;
        return Math.max(-m, Math.min(m, v));
    }

    Matrix matriz() {
        Matrix m = new Matrix();
        m.setTranslate(-ancho / 2f, -alto / 2f);
        m.postScale(escala, escala);
        m.postRotate(giro);
        m.postTranslate(L / 2f + x, L / 2f + y);
        return m;
    }

    Path silueta() {
        Path p = new Path();
        if (forma == CIRCULO) p.addOval(0, 0, L, L, Path.Direction.CW);
        else if (forma == REDONDEADO) p.addRoundRect(0, 0, L, L, 84, 84, Path.Direction.CW);
        else p.addRect(0, 0, L, L, Path.Direction.CW);
        return p;
    }

    /** Dibuja el sticker en un lienzo de 512 x 512. */
    void dibujar(Canvas c, Bitmap b) {
        dibujar(c, b, 1, 1);
    }

    void dibujar(Canvas c, Bitmap b, float ex, float ey) {
        int capa = c.saveLayer(0, 0, L, L, null);
        if (conFigura() && fondo != TRANSPARENTE) c.drawColor(fondo);
        Matrix m = matriz();
        m.preScale(ex, ey);
        c.drawBitmap(b, m, pinta);
        if (forma != CUADRADO) {
            mascara.set(silueta());
            mascara.setFillType(Path.FillType.INVERSE_WINDING);
            c.drawPath(mascara, borra);
        }
        c.restoreToCount(capa);
        dibujarTexto(c);
    }

    void dibujarTexto(Canvas c) {
        String t = texto.trim();
        if (t.isEmpty()) return;
        tinta.setTypeface(tipo(ctx, letra));
        tinta.setTextSize(100);
        Rect r = new Rect();
        tinta.getTextBounds(t, 0, t.length(), r);
        float ancho = Math.max(1, Math.max(r.width(), tinta.measureText(t)));
        float tam = Math.max(26, Math.min(104, 100 * 456f / ancho));
        tinta.setTextSize(tam);
        tinta.getTextBounds(t, 0, t.length(), r);
        // Una línea de referencia común, para que el texto no salte al escribir.
        Rect alto = new Rect();
        tinta.getTextBounds("ÁHg", 0, 3, alto);
        float margen = 26;
        float base = posicion == ARRIBA ? margen - alto.top
                : posicion == ABAJO ? L - margen - Math.max(alto.bottom * 0.7f, r.bottom)
                : L / 2f - (alto.top + alto.bottom) / 2f;
        float ini = L / 2f - r.exactCenterX();
        if (contorno) {
            tinta.setStyle(Paint.Style.STROKE);
            tinta.setStrokeJoin(Paint.Join.ROUND);
            tinta.setStrokeWidth(Math.max(7, tam * 0.17f));
            tinta.setColor(luz(colorTexto) > 0.45f ? 0xFF0B0B0B : 0xFFFFFFFF);
            c.drawText(t, ini, base, tinta);
        }
        tinta.setStyle(Paint.Style.FILL);
        tinta.setColor(colorTexto);
        c.drawText(t, ini, base, tinta);
    }

    static float luz(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
    }

    Bitmap componer(Bitmap b, Bitmap destino) {
        if (destino == null) destino = Bitmap.createBitmap(L, L, Bitmap.Config.ARGB_8888);
        destino.eraseColor(Color.TRANSPARENT);
        dibujar(new Canvas(destino), b);
        return destino;
    }
}
