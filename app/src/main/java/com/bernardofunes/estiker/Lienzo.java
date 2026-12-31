package com.bernardofunes.estiker;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/** El cuadrado del editor: lo que se ve aquí es exactamente lo que queda en el sticker. */
final class Lienzo extends FrameLayout {
    interface Superficie {
        void lista(Surface s);

        void perdida();
    }

    Composicion comp;
    Bitmap imagen;
    boolean gestos = true;
    private TextureView video;
    private FrameLayout ventana;
    private final View capa;
    private final Paint cuadricula = new Paint();
    private final Paint guia = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean guiaH, guiaV, grados;
    private boolean iman, imanGiro;
    private final Runnable sinGuias = () -> {
        guiaH = guiaV = grados = false;
        refrescar();
    };
    /** Se llama al terminar cada gesto, para que el panel muestre el estado. */
    Runnable alSoltar = () -> { };
    private int nDedos;
    private float ux, uy, ud, ua;

    Lienzo(Context c) {
        super(c);
        setWillNotDraw(false);
        int q = Ui.dp(c, 9);
        Bitmap b = Bitmap.createBitmap(q * 2, q * 2, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < q * 2; y++)
            for (int x = 0; x < q * 2; x++)
                b.setPixel(x, y, (x < q) == (y < q) ? 0xFF303444 : 0xFF262939);
        cuadricula.setShader(new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        capa = new View(c) {
            @Override
            protected void onDraw(Canvas cv) {
                if (comp == null) return;
                float e = getWidth() / (float) Composicion.L;
                cv.scale(e, e);
                if (video == null && imagen != null) comp.dibujar(cv, imagen);
                else comp.dibujarTexto(cv);
                dibujarGuias(cv);
            }
        };
        addView(capa, new LayoutParams(Ui.M, Ui.M));
        setContentDescription("Vista del sticker. Arrastre para mover y use dos dedos para acercar o girar.");
    }

    private void dibujarGuias(Canvas c) {
        float l = Composicion.L, m = l / 2;
        guia.setStyle(Paint.Style.STROKE);
        guia.setStrokeWidth(3);
        guia.setColor(Ui.AZUL);
        if (guiaH) c.drawLine(m, 0, m, l, guia);
        if (guiaV) c.drawLine(0, m, l, m, guia);
        if (!grados) return;
        String t = Math.round(comp.giro) + "°";
        guia.setStyle(Paint.Style.FILL);
        guia.setColor(comp.inclinado() ? 0xE60F1118 : Ui.AZUL);
        c.drawRoundRect(m - 52, 20, m + 52, 72, 26, 26, guia);
        guia.setColor(Ui.BLANCO);
        guia.setTextAlign(Paint.Align.CENTER);
        guia.setTypeface(Ui.medio(getContext()));
        guia.setTextSize(30);
        c.drawText(t, m + 4, 57, guia);
    }

    /** Muestra un momento las guías, al usar un botón. */
    void destello(boolean h, boolean v, boolean g) {
        removeCallbacks(sinGuias);
        guiaH = h;
        guiaV = v;
        grados = g;
        refrescar();
        postDelayed(sinGuias, 900);
    }

    @Override
    protected void onMeasure(int w, int h) {
        int l = MeasureSpec.getSize(w);
        if (MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED) l = Math.min(l, MeasureSpec.getSize(h));
        int s = MeasureSpec.makeMeasureSpec(l, MeasureSpec.EXACTLY);
        super.onMeasure(s, s);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawRect(0, 0, getWidth(), getHeight(), cuadricula);
    }

    void prepararVideo(Superficie s) {
        ventana = new FrameLayout(getContext());
        ventana.setClipToOutline(true);
        ventana.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                int w = v.getWidth();
                if (comp == null || comp.forma == Composicion.CUADRADO) o.setRect(0, 0, w, w);
                else if (comp.forma == Composicion.CIRCULO) o.setOval(0, 0, w, w);
                else o.setRoundRect(0, 0, w, w, 84f * w / Composicion.L);
            }
        });
        video = new TextureView(getContext());
        video.setOpaque(false);
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            Surface sup;

            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
                sup = new Surface(t);
                s.lista(sup);
                refrescar();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
                refrescar();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
                s.perdida();
                if (sup != null) sup.release();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture t) {
            }
        });
        ventana.addView(video, new LayoutParams(Ui.M, Ui.M));
        addView(ventana, 0, new LayoutParams(Ui.M, Ui.M));
    }

    void refrescar() {
        if (video != null && comp != null && video.getWidth() > 0) {
            float v = video.getWidth();
            Matrix m = new Matrix();
            m.setScale(comp.ancho / v, comp.alto / v);
            m.postConcat(comp.matriz());
            m.postScale(v / Composicion.L, v / Composicion.L);
            video.setTransform(m);
            video.invalidate();
            ventana.invalidateOutline();
        }
        capa.invalidate();
    }

    @Override
    protected void onLayout(boolean ch, int l, int t, int r, int b) {
        super.onLayout(ch, l, t, r, b);
        if (ch) post(this::refrescar);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!gestos || comp == null) return false;
        getParent().requestDisallowInterceptTouchEvent(true);
        int accion = e.getActionMasked();
        int omitir = accion == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        int n = 0;
        float[] xs = new float[2], ys = new float[2];
        for (int i = 0; i < e.getPointerCount() && n < 2; i++) {
            if (i == omitir) continue;
            xs[n] = e.getX(i);
            ys[n++] = e.getY(i);
        }
        float x = n == 2 ? (xs[0] + xs[1]) / 2 : xs[0], y = n == 2 ? (ys[0] + ys[1]) / 2 : ys[0];
        float d = n == 2 ? (float) Math.hypot(xs[1] - xs[0], ys[1] - ys[0]) : 0;
        if (accion == MotionEvent.ACTION_DOWN) {
            removeCallbacks(sinGuias);
            comp.empezarGesto();
            iman = imanGiro = true;  // no vibrar por donde ya estaba
        }
        float a = n == 2 ? (float) Math.toDegrees(Math.atan2(ys[1] - ys[0], xs[1] - xs[0])) : 0;
        if (accion == MotionEvent.ACTION_MOVE && n == nDedos) {
            float k = Composicion.L / (float) getWidth();
            float zoom = 1, giro = 0;
            if (n == 2 && ud > 10 && d > 10) {
                zoom = d / ud;
                giro = a - ua;
                if (giro > 180) giro -= 360;
                if (giro < -180) giro += 360;
            }
            comp.mover((x - ux) * k, (y - uy) * k, zoom, giro, ux * k, uy * k);
            guiaH = comp.enCentroH;
            guiaV = comp.enCentroV;
            grados = comp.girando();
            boolean im = guiaH || guiaV, ig = grados && !comp.inclinado();
            if (im && !iman || ig && !imanGiro) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            iman = im;
            imanGiro = ig || !grados;
            refrescar();
        }
        nDedos = accion == MotionEvent.ACTION_UP ? 0 : n;
        ux = x;
        uy = y;
        ud = d;
        ua = a;
        if (accion == MotionEvent.ACTION_UP || accion == MotionEvent.ACTION_CANCEL) {
            nDedos = 0;
            postDelayed(sinGuias, 350);
            alSoltar.run();
        }
        if (accion == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
