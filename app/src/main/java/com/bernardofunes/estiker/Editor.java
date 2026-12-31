package com.bernardofunes.estiker;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/** Crear un sticker: la imagen arriba, el tramo del video debajo y las herramientas al pie. */
final class Editor extends Principal.Pantalla {
    private static final int ENCUADRE = 0, FORMA = 1, FONDO = 2, TEXTO = 3, SONIDO = 4;
    private static final int S_ORIGINAL = 0, S_NINGUNO = 1, S_VOZ = 2, S_ARCHIVO = 3;
    private static final int KB = 1024;

    private final Principal a;
    private final Uri uri;
    private final boolean animado;
    private final Paquete destino;
    private final Composicion comp;
    private final Bitmap original;
    private Bitmap figura;
    private android.graphics.RectF zonaFigura;

    private int panel = ENCUADRE;
    private Lienzo lienzo;
    private LinearLayout opciones;
    private Barra menu;
    private LinearLayout enderezar;
    private TextView tIni, tDur, tFin;
    private ImageView tocar;
    private boolean detenido;

    // Video
    private final long total;
    private final boolean conAudio;
    private long ini, fin;
    private Banda banda;
    private final Bitmap[] vistas = new Bitmap[8];
    private boolean vistasPedidas;
    private MediaPlayer mp;
    private Surface superficie;
    private boolean mpListo;

    // Sonido
    private int sonido;
    private Uri voz, archivo;
    private long durVoz, durArchivo, iniArchivo;
    private String nombreArchivo = "";
    private MediaPlayer aparte;
    private final Sonido.Grabadora grabadora = new Sonido.Grabadora();
    private boolean pausado;

    Editor(Principal a, Uri u, Bitmap b, long total, boolean conAudio, Paquete destino) {
        this.a = a;
        uri = u;
        original = b;
        animado = total > 0;
        this.total = total;
        this.conAudio = conAudio;
        this.destino = destino;
        fin = Math.min(total, Sonido.MAX_MS);
        sonido = conAudio ? S_ORIGINAL : S_NINGUNO;
        comp = new Composicion(a, b.getWidth(), b.getHeight());
    }

    // ---- Pantalla ----

    @Override
    View crear() {
        LinearLayout l = Ui.columna(a);
        l.addView(a.cabecera("Crear sticker", Ui.pastilla(a, 0, "Guardar", this::guardar)));

        lienzo = new Lienzo(a);
        lienzo.comp = comp;
        lienzo.imagen = fuente();
        lienzo.alSoltar = this::marcarInclinado;
        if (animado) lienzo.prepararVideo(new Lienzo.Superficie() {
            @Override
            public void lista(Surface s) {
                superficie = s;
                abrirVideo();
            }

            @Override
            public void perdida() {
                soltarVideo();
                superficie = null;
            }
        });
        // El cuadrado se ve entero: el marco redondeado queda por fuera.
        int m = Ui.dp(a, 20), borde = Ui.dp(a, 10);
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int lado = Math.min(dm.widthPixels - 2 * m, Math.round(dm.heightPixels * (animado ? 0.40f : 0.46f)));
        LinearLayout marco = new LinearLayout(a);
        marco.setGravity(Gravity.CENTER);
        marco.setBackground(Ui.caja(Ui.TARJETA, Ui.dp(a, 24)));
        marco.setPadding(borde, borde, borde, borde);
        marco.addView(lienzo, new LinearLayout.LayoutParams(lado - 2 * borde, lado - 2 * borde));
        LinearLayout.LayoutParams mp = Ui.lp(Ui.M, Ui.W, Ui.dp(a, 4));
        mp.leftMargin = mp.rightMargin = m;
        l.addView(marco, mp);
        if (animado) l.addView(tiempos(), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 12)));

        ScrollView s = new ScrollView(a);
        s.setVerticalScrollBarEnabled(false);
        opciones = Ui.columna(a);
        opciones.setPadding(m, Ui.dp(a, animado ? 10 : 20), m, Ui.dp(a, 34));
        s.addView(opciones);
        l.addView(s, new LinearLayout.LayoutParams(Ui.M, 0, 1));
        dibujarPanel();
        return l;
    }

    private int[] herramientas() {
        return animado ? new int[]{ENCUADRE, FORMA, TEXTO, SONIDO} : new int[]{ENCUADRE, FORMA, FONDO, TEXTO};
    }

    @Override
    Barra barra() {
        if (menu == null) {
            int[] h = herramientas(), ic = new int[h.length];
            String[] n = new String[h.length];
            int[] iconos = {R.drawable.ic_encuadre, R.drawable.ic_forma, R.drawable.ic_fondo, R.drawable.ic_texto, R.drawable.ic_sonido};
            String[] nombres = {"Encuadre", "Forma", "Fondo", "Texto", "Sonido"};
            for (int i = 0; i < h.length; i++) {
                ic[i] = iconos[h[i]];
                n[i] = nombres[h[i]];
            }
            menu = new Barra(a, ic, n, 0, i -> {
                if (grabadora.grabando()) return;
                menu.activar(i);
                panel = h[i];
                dibujarPanel();
            });
        }
        return menu;
    }

    private void dibujarPanel() {
        opciones.removeAllViews();
        enderezar = null;
        nivelVoz = null;
        switch (panel) {
            case ENCUADRE:
                enderezar = Ui.pieza(a, R.drawable.ic_enderezar, "Enderezar", comp.inclinado(), () -> {
                    comp.enderezar();
                    lienzo.destello(false, false, true);
                    marcarInclinado();
                });
                opciones.addView(fila(enderezar,
                        Ui.pieza(a, R.drawable.ic_centrar_h, "Centrar\nhorizontal", false, () -> {
                            comp.centrarHorizontal();
                            lienzo.destello(true, false, false);
                        }),
                        Ui.pieza(a, R.drawable.ic_centrar_v, "Centrar\nvertical", false, () -> {
                            comp.centrarVertical();
                            lienzo.destello(false, true, false);
                        })));
                opciones.addView(fila(
                        Ui.pieza(a, R.drawable.ic_girar, "Girar 90°", false, () -> hacer(comp::girar90)),
                        Ui.pieza(a, R.drawable.ic_llenar, "Llenar", false, () -> hacer(comp::llenar)),
                        Ui.pieza(a, R.drawable.ic_completo, "Ver completo", false, () -> hacer(comp::ajustar))), arriba(10));
                break;
            case FORMA:
                opciones.addView(fila(forma("Cuadrado", Composicion.CUADRADO), forma("Suave", Composicion.REDONDEADO),
                        forma("Círculo", Composicion.CIRCULO)));
                break;
            case FONDO:
                panelFondo();
                break;
            case TEXTO:
                panelTexto();
                break;
            default:
                panelSonido();
        }
    }

    /** El botón se enciende mientras haya algo que enderezar. */
    private void marcarInclinado() {
        if (enderezar != null) enderezar.setBackground(Ui.opcion(a, comp.inclinado(), Ui.dp(a, 16)));
    }

    private void hacer(Runnable r) {
        r.run();
        lienzo.refrescar();
        marcarInclinado();
    }

    private TextView guia(String s) {
        return Ui.texto(a, s, 15, Ui.TENUE);
    }

    private LinearLayout.LayoutParams arriba(int dp) {
        return Ui.lp(Ui.M, Ui.W, Ui.dp(a, dp));
    }

    private LinearLayout fila(View... vs) {
        LinearLayout f = new LinearLayout(a);
        f.setBaselineAligned(false);
        for (int i = 0; i < vs.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.M, 1);
            if (i > 0) p.leftMargin = Ui.dp(a, 10);
            f.addView(vs[i], p);
        }
        return f;
    }

    private View forma(String s, int f) {
        LinearLayout c = Ui.columna(a);
        c.setGravity(Gravity.CENTER);
        int p = Ui.dp(a, 11);
        c.setPadding(Ui.dp(a, 4), p, Ui.dp(a, 4), p);
        View v = new View(a);
        GradientDrawable g = Ui.caja(0, f == Composicion.CIRCULO ? Ui.dp(a, 16) : f == Composicion.REDONDEADO ? Ui.dp(a, 7) : 0);
        g.setStroke(Ui.dp(a, 2), Ui.BLANCO);
        v.setBackground(g);
        c.addView(v, new LinearLayout.LayoutParams(Ui.dp(a, 31), Ui.dp(a, 31)));
        TextView t = Ui.texto(a, s, 13.5f, Ui.BLANCO);
        t.setGravity(Gravity.CENTER);
        c.addView(t, arriba(8));
        c.setBackground(Ui.opcion(a, comp.forma == f, Ui.dp(a, 16)));
        c.setContentDescription(s);
        c.setOnClickListener(x -> {
            comp.forma = f;
            lienzo.refrescar();
            dibujarPanel();
        });
        return c;
    }

    /** Colores en círculos; el elegido lleva una marca. */
    private View colores(int[] cs, int elegido, java.util.function.IntConsumer r) {
        LinearLayout f = new LinearLayout(a);
        for (int c : cs) {
            android.widget.FrameLayout n = new android.widget.FrameLayout(a);
            boolean si = c == elegido;
            GradientDrawable g = Ui.caja(c, Ui.dp(a, 19));
            g.setStroke(Ui.dp(a, si ? 3 : 1), si ? Ui.AZUL : 0xFF4A4F63);
            View v = new View(a);
            v.setBackground(g);
            n.addView(v, new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36), Gravity.CENTER));
            if (si) {
                ImageView i = Ui.icono(a, R.drawable.ic_listo, Composicion.luz(c) > .5f ? 0xFF0B0B0B : Ui.BLANCO);
                n.addView(i, new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 20), Ui.dp(a, 20), Gravity.CENTER));
            }
            n.setContentDescription(String.format("Color #%06X", c & 0xFFFFFF));
            n.setSelected(si);
            n.setOnClickListener(x -> r.accept(c));
            f.addView(n, new LinearLayout.LayoutParams(0, Ui.dp(a, 46), 1));
        }
        return f;
    }

    // ---- Fondo (solo imágenes) ----

    private void panelFondo() {
        opciones.addView(fila(
                Ui.ficha(a, "Original", comp.fondo == Composicion.ORIGINAL, () -> ponerFondo(Composicion.ORIGINAL)),
                Ui.ficha(a, "Transparente", comp.fondo == Composicion.TRANSPARENTE, () -> ponerFondo(Composicion.TRANSPARENTE))));
        opciones.addView(colores(Composicion.PALETA, comp.fondo, this::ponerFondo), arriba(12));
        opciones.addView(guia("Con transparente o un color, la figura se recorta sola."), arriba(10));
    }

    private void ponerFondo(int f) {
        if (f != Composicion.ORIGINAL && figura == null) {
            recortar(f);
            return;
        }
        comp.fondo = f;
        if (f == Composicion.ORIGINAL) comp.util.set(0, 0, comp.ancho, comp.alto);
        else comp.util.set(zonaFigura);
        lienzo.imagen = fuente();
        lienzo.refrescar();
        if (panel == FONDO) dibujarPanel();
    }

    private Bitmap fuente() {
        return comp.conFigura() && figura != null ? figura : original;
    }

    private void recortar(int f) {
        a.esperar("Recortando la figura…", false);
        App.TRABAJO.execute(() -> {
            Bitmap r = null;
            int[] z = null;
            try {
                r = Bitmap.createBitmap(original.getWidth(), original.getHeight(), Bitmap.Config.ARGB_8888);
                z = Nativo.recortar(original, r, new String(asset("modelo/figura.param"), StandardCharsets.US_ASCII),
                        asset("modelo/figura.bin"));
                r.setHasMipMap(true);
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.w("Estiker", "Recorte", e);
            }
            Bitmap listo = r;
            int[] zona = z;
            App.UI.post(() -> {
                if (!a.viva()) return;
                a.listoEspera();
                if (zona == null) {
                    Ui.aviso(a, "No se distinguió la figura", "Pruebe con una foto donde la persona o el objeto resalte del fondo.",
                            "Entendido", null, null);
                    return;
                }
                figura = listo;
                zonaFigura = new android.graphics.RectF(zona[0], zona[1], zona[2], zona[3]);
                ponerFondo(f);
            });
        });
    }

    private byte[] asset(String n) throws IOException {
        try (InputStream i = a.getAssets().open(n)) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int l;
            while ((l = i.read(b)) > 0) o.write(b, 0, l);
            return o.toByteArray();
        }
    }

    // ---- Tramo y reproducción (solo videos) ----

    private View tiempos() {
        LinearLayout l = Ui.columna(a);
        int m = Ui.dp(a, 20);
        l.setPadding(m, 0, m, 0);
        banda = new Banda(a, total, Sonido.MAX_MS, ini, fin, (i, f, soltado) -> {
            boolean cambioIni = i != ini;
            ini = i;
            fin = f;
            ponerTiempos();
            if (!mpListo) return;
            if (soltado) {
                if (detenido) mp.seekTo(ini, MediaPlayer.SEEK_CLOSEST);
                else reiniciar();
            } else {
                if (mp.isPlaying()) mp.pause();
                soltarAparte();
                mp.seekTo(cambioIni ? ini : fin, MediaPlayer.SEEK_CLOSEST);
            }
        });
        for (int i = 0; i < vistas.length; i++) if (vistas[i] != null) banda.vista(i, vistas[i]);
        l.addView(banda);

        android.widget.FrameLayout f = new android.widget.FrameLayout(a);
        tIni = Ui.texto(a, "", 13.5f, Ui.TENUE);
        tFin = Ui.texto(a, "", 13.5f, Ui.TENUE);
        tDur = Ui.texto(a, "", 13.5f, Ui.BLANCO);
        tDur.setTypeface(Ui.medio(a));
        tocar = Ui.icono(a, R.drawable.ic_pausa, Ui.BLANCO);
        int p = Ui.dp(a, 11);
        tocar.setPadding(p, p, p, p);
        tocar.setBackground(Ui.tocable(Ui.caja(Ui.AZUL, Ui.dp(a, 23)), Ui.dp(a, 23)));
        tocar.setOnClickListener(v -> alternar());
        f.addView(tIni, new android.widget.FrameLayout.LayoutParams(Ui.W, Ui.W, Gravity.LEFT | Gravity.TOP));
        f.addView(tFin, new android.widget.FrameLayout.LayoutParams(Ui.W, Ui.W, Gravity.RIGHT | Gravity.TOP));
        f.addView(tocar, new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 46), Ui.dp(a, 46), Gravity.CENTER));
        android.widget.FrameLayout.LayoutParams q = new android.widget.FrameLayout.LayoutParams(Ui.W, Ui.W, Gravity.RIGHT | Gravity.BOTTOM);
        f.addView(tDur, q);
        LinearLayout.LayoutParams fp = Ui.lp(Ui.M, Ui.dp(a, 46), Ui.dp(a, 8));
        fp.leftMargin = fp.rightMargin = Ui.dp(a, 4);
        l.addView(f, fp);
        ponerTiempos();
        ponerTocar();
        pedirVistas();
        return l;
    }

    private void ponerTiempos() {
        tIni.setText(Ui.tiempo(ini));
        tFin.setText(Ui.tiempo(fin));
        tDur.setText(String.format(java.util.Locale.ROOT, "Dura %.1f s", (fin - ini) / 1000f));
    }

    private void ponerTocar() {
        if (tocar == null) return;
        tocar.setImageResource(detenido ? R.drawable.ic_reproducir : R.drawable.ic_pausa);
        tocar.setContentDescription(detenido ? "Reproducir" : "Pausar");
    }

    private void alternar() {
        if (!mpListo || grabadora.grabando()) return;
        detenido = !detenido;
        ponerTocar();
        if (detenido) {
            App.UI.removeCallbacks(vigilar);
            if (mp.isPlaying()) mp.pause();
            soltarAparte();
        } else reiniciar();
    }

    private void pedirVistas() {
        if (vistasPedidas) return;
        vistasPedidas = true;
        App.LIGERO.execute(() -> {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(a, uri);
                for (int i = 0; i < vistas.length && a.viva(); i++) {
                    Bitmap b = r.getScaledFrameAtTime((long) ((i + .5) * total * 1000 / vistas.length),
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160);
                    if (b == null) continue;
                    int k = i;
                    App.UI.post(() -> {
                        vistas[k] = b;
                        if (banda != null) banda.vista(k, b);
                    });
                }
            } catch (Exception e) {
                android.util.Log.w("Estiker", "Vistas", e);
            } finally {
                try {
                    r.release();
                } catch (Exception e) {
                    // nada que hacer
                }
            }
        });
    }

    // ---- Texto ----

    private void panelTexto() {
        boolean hay = !comp.texto.trim().isEmpty();
        TextView c = Ui.texto(a, hay ? comp.texto : "Toque para escribir", 18, hay ? Ui.BLANCO : 0x99FFFFFF);
        c.setSingleLine(true);
        c.setPadding(Ui.dp(a, 14), Ui.dp(a, 13), Ui.dp(a, 14), Ui.dp(a, 13));
        c.setBackground(Ui.tocable(Ui.caja(Ui.TARJETA, Ui.dp(a, 16)), Ui.dp(a, 16)));
        c.setContentDescription("Texto del sticker");
        c.setOnClickListener(v -> escribir());
        opciones.addView(c);
        if (!hay) return;

        HorizontalScrollView s = new HorizontalScrollView(a);
        s.setHorizontalScrollBarEnabled(false);
        LinearLayout f = new LinearLayout(a);
        f.setBaselineAligned(false);
        for (int i = 0; i < Composicion.LETRAS.length; i++) {
            int k = i;
            TextView t = Ui.ficha(a, Composicion.LETRAS[i], comp.letra == i, () -> {
                comp.letra = k;
                int x = s.getScrollX();
                cambioTexto();
                ((View) opciones.getChildAt(1)).post(() -> opciones.getChildAt(1).scrollTo(x, 0));
            });
            t.setTypeface(Composicion.tipo(a, i));
            t.setIncludeFontPadding(true);
            t.setTextSize(17);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.W, Ui.dp(a, 46));
            p.rightMargin = Ui.dp(a, 8);
            f.addView(t, p);
        }
        s.addView(f);
        opciones.addView(s, arriba(12));
        opciones.addView(colores(Composicion.COLORES_TEXTO, comp.colorTexto, x -> {
            comp.colorTexto = x;
            cambioTexto();
        }), arriba(10));
        opciones.addView(fila(lugar("Arriba", Composicion.ARRIBA), lugar("Centro", Composicion.CENTRO),
                lugar("Abajo", Composicion.ABAJO)), arriba(10));
        opciones.addView(fila(contorno("Con contorno", true), contorno("Sin contorno", false)), arriba(10));
    }

    private View contorno(String s, boolean si) {
        return Ui.ficha(a, s, comp.contorno == si, () -> {
            comp.contorno = si;
            cambioTexto();
        });
    }

    private View lugar(String s, int p) {
        TextView t = Ui.ficha(a, s, comp.posicion == p, () -> {
            comp.posicion = p;
            cambioTexto();
        });
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 6), Ui.dp(a, 4), Ui.dp(a, 6));
        return t;
    }

    private void cambioTexto() {
        lienzo.refrescar();
        dibujarPanel();
    }

    private void escribir() {
        LinearLayout l = Ui.columna(a);
        EditText e = Ui.campo(a, "Una línea de texto", 40);
        e.setText(comp.texto);
        e.setSelection(e.length());
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        l.addView(e);
        Dialog d = Ui.hoja(a, l);
        d.getWindow().setDimAmount(0);  // el sticker queda a la vista mientras se escribe
        l.addView(Ui.boton(a, 0, "Listo", true, d::dismiss), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 12)));
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int i, int c, int n) {
            }

            @Override
            public void onTextChanged(CharSequence s, int i, int c, int n) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                comp.texto = s.toString();
                lienzo.refrescar();
            }
        });
        e.setOnEditorActionListener((v, i, k) -> {
            d.dismiss();
            return true;
        });
        d.setOnDismissListener(x -> dibujarPanel());
        e.requestFocus();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.show();
    }

    // ---- Sonido (solo videos) ----

    private TextView nivelVoz;

    private void panelSonido() {
        boolean graba = grabadora.grabando();
        View suyo = sonidoPieza(S_ORIGINAL, R.drawable.ic_video, "El del video");
        if (!conAudio) {
            suyo.setAlpha(0.4f);
            suyo.setOnClickListener(v -> a.nota("Este video no trae sonido"));
        }
        opciones.addView(fila(suyo, sonidoPieza(S_NINGUNO, R.drawable.ic_silencio, "Sin sonido"),
                graba ? Ui.pieza(a, R.drawable.ic_detener, "Detener", true, grabadora::parar)
                        : sonidoPieza(S_VOZ, R.drawable.ic_microfono, "Mi voz"),
                sonidoPieza(S_ARCHIVO, R.drawable.ic_nota, "Un audio")));
        String s = graba ? "Grabando…"
                : sonido == S_VOZ ? "Su voz, " + String.format(java.util.Locale.ROOT, "%.1f s", durVoz / 1000f) + ". Toque Mi voz para grabar otra vez."
                : sonido == S_ARCHIVO ? nombreArchivo + ". Toque Un audio para cambiarlo."
                : sonido == S_NINGUNO ? "El sticker no tendrá sonido." : "Se usa el sonido del tramo elegido.";
        nivelVoz = guia(s);
        opciones.addView(nivelVoz, arriba(12));
        if (sonido == S_ARCHIVO && durArchivo > Sonido.MAX_MS) {
            TextView t = guia("Empieza en " + Ui.tiempo(iniArchivo));
            opciones.addView(t, arriba(12));
            SeekBar b = new SeekBar(a);
            b.setMax((int) (durArchivo - Sonido.MAX_MS));
            b.setProgress((int) iniArchivo);
            b.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.AZUL));
            b.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.AZUL));
            b.setContentDescription("Dónde empieza el audio");
            b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int v, boolean u) {
                    iniArchivo = v;
                    t.setText("Empieza en " + Ui.tiempo(v));
                }

                @Override
                public void onStartTrackingTouch(SeekBar s) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                    reiniciar();
                }
            });
            opciones.addView(b, Ui.lp(Ui.M, Ui.dp(a, 40), Ui.dp(a, 4)));
        }
    }

    private View sonidoPieza(int cual, int icono, String s) {
        return Ui.pieza(a, icono, s, sonido == cual && !grabadora.grabando(), () -> elegirSonido(cual));
    }

    private void elegirSonido(int cual) {
        if (grabadora.grabando()) {
            if (cual == S_VOZ) grabadora.parar();
            return;
        }
        if (cual == S_VOZ && (voz == null || sonido == S_VOZ)) {
            if (a.pedirMicrofono()) grabar();
            return;
        }
        if (cual == S_ARCHIVO && (archivo == null || sonido == S_ARCHIVO)) {
            a.pedirArchivo("audio/*", Principal.PIDE_AUDIO);
            return;
        }
        sonido = cual;
        detenido = false;
        ponerTocar();
        dibujarPanel();
        reiniciar();
    }

    void grabar() {
        soltarAparte();
        if (mpListo && mp.isPlaying()) mp.pause();
        File f = new File(a.getCacheDir(), "voz_" + System.currentTimeMillis() + ".wav");
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        grabadora.empezar(f, new Sonido.Grabadora.Aviso() {
            @Override
            public void nivel(int ms, float v) {
                if (nivelVoz == null) return;
                StringBuilder s = new StringBuilder();
                for (int i = 0; i < Math.round(Math.sqrt(v) * 9); i++) s.append('|');
                nivelVoz.setText(String.format(java.util.Locale.ROOT, "Grabando %.1f de 9.9 s  %s", ms / 1000f, s));
            }

            @Override
            public void fin(File wav, int ms) {
                a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (!a.viva()) return;
                if (wav != null) {
                    detenido = false;
                    ponerTocar();
                    voz = Uri.fromFile(wav);
                    durVoz = ms;
                    sonido = S_VOZ;
                } else {
                    a.nota("No se grabó nada. Vuelva a intentarlo");
                }
                if (panel == SONIDO) dibujarPanel();
                reiniciar();
            }
        });
        if (panel == SONIDO) dibujarPanel();
    }

    void audioElegido(Uri u) {
        App.LIGERO.execute(() -> {
            long d = 0;
            String n = "Audio elegido";
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(a, u);
                String s = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (s != null && Sonido.tiene(a, u)) d = Long.parseLong(s);
                try (android.database.Cursor c = a.getContentResolver().query(u,
                        new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst() && c.getString(0) != null) n = c.getString(0);
                }
            } catch (Exception e) {
                android.util.Log.w("Estiker", "Audio", e);
            } finally {
                try {
                    r.release();
                } catch (Exception e) {
                    // nada que hacer
                }
            }
            long dur = d;
            String nombre = n;
            App.UI.post(() -> {
                if (!a.viva()) return;
                if (dur < 200) {
                    Ui.aviso(a, "No se pudo usar ese audio", "Pruebe con otro archivo.", "Entendido", null, null);
                    return;
                }
                archivo = u;
                durArchivo = dur;
                iniArchivo = 0;
                nombreArchivo = nombre;
                sonido = S_ARCHIVO;
                detenido = false;
                ponerTocar();
                if (panel == SONIDO) dibujarPanel();
                reiniciar();
            });
        });
    }

    // ---- Reproducción de la vista previa ----

    private final Runnable vigilar = new Runnable() {
        @Override
        public void run() {
            if (!mpListo || pausado || detenido) return;
            try {
                int p = mp.getCurrentPosition();
                if (banda != null) {
                    banda.cabezal = mp.isPlaying() ? p : -1;
                    banda.invalidate();
                }
                if (mp.isPlaying() && p >= fin - 15) reiniciar();
            } catch (IllegalStateException e) {
                return;
            }
            App.UI.postDelayed(this, 30);
        }
    };

    private void abrirVideo() {
        soltarVideo();
        if (superficie == null) return;
        mp = new MediaPlayer();
        try {
            mp.setDataSource(a, uri);
            mp.setSurface(superficie);
            mp.setOnPreparedListener(m -> {
                if (m != mp) return;
                mpListo = true;
                if (m.getVideoWidth() > 0 && m.getVideoHeight() > 0) {
                    // Mismas proporciones que usará el sticker, medidas por el reproductor.
                    float r = m.getVideoWidth() / (float) m.getVideoHeight(), s = comp.ancho / (float) comp.alto;
                    if (Math.abs(r - s) > 0.02f * s) {
                        comp.ancho = Math.round(comp.alto * r);
                        comp.util.set(0, 0, comp.ancho, comp.alto);
                        comp.llenar();
                    }
                }
                lienzo.refrescar();
                reiniciar();
            });
            mp.setOnCompletionListener(m -> {
                if (m == mp) reiniciar();
            });
            mp.setOnErrorListener((m, w, e) -> {
                if (m == mp) mpListo = false;
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            android.util.Log.w("Estiker", "Vista previa", e);
            soltarVideo();
        }
    }

    /** Vuelve al inicio del tramo, con el sonido elegido. */
    private void reiniciar() {
        if (!mpListo || pausado || grabadora.grabando()) return;
        App.UI.removeCallbacks(vigilar);
        if (detenido) {
            mp.seekTo(ini, MediaPlayer.SEEK_CLOSEST);
            return;
        }
        try {
            float v = sonido == S_ORIGINAL ? 1 : 0;
            mp.setVolume(v, v);
            mp.seekTo(ini, MediaPlayer.SEEK_CLOSEST);
            mp.start();
        } catch (IllegalStateException e) {
            return;
        }
        Uri u = sonido == S_VOZ ? voz : sonido == S_ARCHIVO ? archivo : null;
        soltarAparte();
        if (u != null) {
            aparte = MediaPlayer.create(a, u);
            if (aparte != null) {
                if (sonido == S_ARCHIVO && iniArchivo > 0) aparte.seekTo(iniArchivo, MediaPlayer.SEEK_CLOSEST);
                aparte.start();
            }
        }
        App.UI.postDelayed(vigilar, 250);
    }

    private void soltarAparte() {
        if (aparte != null) aparte.release();
        aparte = null;
    }

    private void soltarVideo() {
        App.UI.removeCallbacks(vigilar);
        mpListo = false;
        if (mp != null) mp.release();
        mp = null;
        soltarAparte();
    }

    @Override
    void pausar() {
        pausado = true;
        App.UI.removeCallbacks(vigilar);
        if (mpListo && mp.isPlaying()) mp.pause();
        soltarAparte();
        grabadora.parar();
    }

    @Override
    void reanudar() {
        pausado = false;
        reiniciar();
    }

    @Override
    void cerrar() {
        grabadora.parar();
        soltarVideo();
    }

    @Override
    boolean volver() {
        Ui.aviso(a, "¿Descartar este sticker?", "Aún no lo ha guardado.", "Descartar", a::atras, "Seguir editando");
        return true;
    }

    // ---- Guardar ----

    private void guardar() {
        if (grabadora.grabando()) {
            grabadora.parar();
            return;
        }
        if (destino != null && !destino.lleno()) guardarEn(destino);
        else a.elegirPaquete(animado, this::guardarEn);
    }

    private void guardarEn(Paquete p) {
        pausar();
        a.esperar(animado ? "Preparando su sticker…\nUn video puede tardar un poco" : "Preparando su sticker…", animado);
        App.TRABAJO.execute(() -> {
            String error = null;
            File opus = null, cuadros = new File(a.getCacheDir(), "cuadros.rgba");
            try {
                byte[] webp;
                if (animado) {
                    webp = animar(cuadros);
                    opus = sonar();
                } else {
                    webp = Nativo.fijo(comp.componer(fuente(), null), 99 * KB);
                }
                if (a.fueCancelado()) throw new Cuadros.Cancelado();
                if (webp == null) throw new IOException("No se pudo convertir");
                a.almacen.agregar(p, webp, opus);
            } catch (Cuadros.Cancelado e) {
                error = "";
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.w("Estiker", "Guardar", e);
                error = animado ? "No se pudo convertir este video. Pruebe con un tramo más corto o con otro video."
                        : "No se pudo guardar este sticker. Revise que el teléfono tenga espacio.";
            } finally {
                cuadros.delete();
                if (opus != null) opus.delete();
            }
            String mal = a.fueCancelado() && error != null ? "" : error;
            App.UI.post(() -> {
                if (!a.viva()) return;
                a.listoEspera();
                if (mal == null) {
                    a.abrirPaquete(p);
                    a.nota("Sticker guardado en " + p.nombre);
                } else {
                    reanudar();
                    if (!mal.isEmpty()) Ui.aviso(a, "No se pudo guardar", mal, "Entendido", null, null);
                }
            });
        });
    }

    private byte[] animar(File f) throws IOException {
        int dur = (int) (fin - ini);
        int cps = dur <= 3000 ? 18 : dur <= 5000 ? 15 : dur <= 7000 ? 12 : 10;
        int n = Math.max(2, Math.round(dur * cps / 1000f));
        Bitmap lienzo = Bitmap.createBitmap(Composicion.L, Composicion.L, Bitmap.Config.ARGB_8888);
        ByteBuffer b = ByteBuffer.allocateDirect(lienzo.getByteCount());
        try (FileOutputStream o = new FileOutputStream(f); FileChannel c = o.getChannel()) {
            Cuadros.extraer(a, uri, ini, dur, n, 1024, (i, img) -> {
                // El cuadro leído puede tener otro tamaño que la vista previa: misma composición, a escala.
                componer(img, lienzo);
                b.clear();
                lienzo.copyPixelsToBuffer(b);
                b.flip();
                while (b.hasRemaining()) c.write(b);
                return a.avance((i + 1) * 35 / n);
            });
        }
        byte[] r = Nativo.animado(f.getPath(), Composicion.L, n, dur, 498 * KB, p -> a.avance(35 + p * 60 / 100));
        if (r == null && a.fueCancelado()) throw new Cuadros.Cancelado();
        return r;
    }

    private void componer(Bitmap img, Bitmap destino) {
        if (img.getWidth() == comp.ancho && img.getHeight() == comp.alto) {
            comp.componer(img, destino);
            return;
        }
        destino.eraseColor(0);
        android.graphics.Canvas c = new android.graphics.Canvas(destino);
        comp.dibujar(c, img, (float) comp.ancho / img.getWidth(), (float) comp.alto / img.getHeight());
    }

    private File sonar() throws IOException {
        Uri u = sonido == S_ORIGINAL ? uri : sonido == S_VOZ ? voz : sonido == S_ARCHIVO ? archivo : null;
        if (u == null) return null;
        long i = sonido == S_ORIGINAL ? ini : sonido == S_ARCHIVO ? iniArchivo : 0;
        long d = sonido == S_ORIGINAL ? fin - ini : sonido == S_VOZ ? durVoz : durArchivo - iniArchivo;
        File f = new File(a.getCacheDir(), "sonido.opus");
        if (!Sonido.convertir(a, u, i, d, f)) {
            // El tramo puede no traer sonido aunque el video lo tenga en otra parte.
            if (sonido == S_ORIGINAL) return null;
            throw new IOException("Audio");
        }
        return f;
    }
}
