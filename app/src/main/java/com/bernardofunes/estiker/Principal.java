package com.bernardofunes.estiker;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.LruCache;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

public class Principal extends Activity {
    static final int PIDE_IMAGEN = 1, PIDE_VIDEO = 2, PIDE_AUDIO = 3, PIDE_WHATSAPP = 4, PIDE_INSTALAR = 5;
    static final int PERMISO_MICROFONO = 10;

    /** Una pantalla del panel; la franja de la derecha cambia con ella. */
    abstract static class Pantalla {
        abstract View crear();

        abstract void franja(LinearLayout f);

        /** true si atendió el gesto de volver. */
        boolean volver() {
            return false;
        }

        void cerrar() {
        }

        void pausar() {
        }

        void reanudar() {
        }
    }

    Almacen almacen;
    private FrameLayout marco, contenido;
    private LinearLayout franja;
    private final Deque<Pantalla> pila = new ArrayDeque<>();
    private final LruCache<String, Bitmap> vistas = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };
    private Paquete destino;           // paquete desde el que se pidió crear el sticker
    private Paquete enviando;
    private int versionEnviada;
    private Actualizador.Nueva nueva;
    private View espera;
    private TextView esperaTexto;
    private ProgressBar esperaBarra;
    private volatile boolean cancelado;

    // ---- Ciclo de vida ----

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        almacen = Almacen.de(this);
        Ui.bordeABorde(getWindow());
        marco = new FrameLayout(this);
        LinearLayout base = new LinearLayout(this);
        base.setBackgroundColor(Ui.PANEL);
        contenido = new FrameLayout(this);
        franja = Ui.columna(this);
        franja.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        franja.setBackground(Ui.franja(this));
        base.addView(contenido, new LinearLayout.LayoutParams(0, Ui.M, 1));
        base.addView(franja, new LinearLayout.LayoutParams(Ui.dp(this, 78), Ui.M));
        marco.addView(base, new FrameLayout.LayoutParams(Ui.M, Ui.M));
        marco.setOnApplyWindowInsetsListener((v, i) -> {
            int ar = i.getSystemWindowInsetTop(), ab = i.getSystemWindowInsetBottom();
            contenido.setPadding(i.getSystemWindowInsetLeft(), ar, 0, ab);
            franja.setPadding(0, ar, 0, ab);
            return i;
        });
        setContentView(marco);
        abrir(new Inicio());
        buscarEnSilencio();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!pila.isEmpty()) pila.peek().pausar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!pila.isEmpty()) pila.peek().reanudar();
    }

    @Override
    protected void onDestroy() {
        cancelado = true;
        while (!pila.isEmpty()) pila.pop().cerrar();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (espera != null) return;
        if (pila.peek().volver()) return;
        if (pila.size() > 1) atras();
        else super.onBackPressed();
    }

    // ---- Navegación ----

    void abrir(Pantalla p) {
        if (!pila.isEmpty()) pila.peek().pausar();
        pila.push(p);
        mostrar();
    }

    void atras() {
        pila.pop().cerrar();
        mostrar();
    }

    void aInicio() {
        while (pila.size() > 1) pila.pop().cerrar();
        mostrar();
    }

    /** Vuelve a dibujar la pantalla actual. */
    void mostrar() {
        View v = pila.peek().crear();
        contenido.removeAllViews();
        contenido.addView(v, new FrameLayout.LayoutParams(Ui.M, Ui.M));
        v.setAlpha(0);
        v.setTranslationY(Ui.dp(this, 10));
        v.animate().alpha(1).translationY(0).setDuration(200).start();
        dibujarFranja();
    }

    void dibujarFranja() {
        franja.removeAllViews();
        pila.peek().franja(franja);
    }

    void enFranja(LinearLayout f, int icono, String s, boolean activo, Runnable r) {
        LinearLayout b = Ui.columna(this);
        b.setGravity(Gravity.CENTER);
        ImageView i = Ui.icono(this, icono, Ui.BLANCO);
        FrameLayout nido = new FrameLayout(this);
        nido.setBackground(Ui.caja(activo ? 0x33FFFFFF : 0, Ui.dp(this, 15)));
        nido.addView(i, new FrameLayout.LayoutParams(Ui.dp(this, 25), Ui.dp(this, 25), Gravity.CENTER));
        if (icono == R.drawable.ic_actualizar && nueva != null) {
            View punto = new View(this);
            punto.setBackground(Ui.caja(0xFFFFFFFF, Ui.dp(this, 5)));
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9), Gravity.TOP | Gravity.RIGHT);
            p.setMargins(0, Ui.dp(this, 3), Ui.dp(this, 9), 0);
            nido.addView(punto, p);
        }
        b.addView(nido, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 36)));
        TextView t = Ui.texto(this, s, 11.5f, activo ? Ui.BLANCO : 0xD9FFFFFF);
        if (activo) t.setTypeface(Ui.medio(this));
        t.setGravity(Gravity.CENTER);
        b.addView(t, Ui.lp(Ui.M, Ui.W, Ui.dp(this, 4)));
        b.setPadding(Ui.dp(this, 3), Ui.dp(this, 9), Ui.dp(this, 3), Ui.dp(this, 9));
        b.setBackground(Ui.tocable(null, Ui.dp(this, 14)));
        b.setContentDescription(s.replace('\n', ' '));
        b.setSelected(activo);
        b.setOnClickListener(v -> {
            if (espera == null) r.run();
        });
        f.addView(b, new LinearLayout.LayoutParams(Ui.M, Ui.W));
    }

    private void franjaGeneral(LinearLayout f, boolean enPaquetes) {
        enFranja(f, R.drawable.ic_paquetes, "Paquetes", enPaquetes, this::aInicio);
        enFranja(f, R.drawable.ic_sticker, "Crear\nsticker", false, () -> crearSticker(null));
        enFranja(f, R.drawable.ic_nuevo_paquete, "Crear\npaquete", false,
                () -> crearPaquete(null, p -> abrirPaquete(p)));
        enFranja(f, R.drawable.ic_actualizar, "Actualizar", false, this::actualizar);
    }

    void abrirPaquete(Paquete p) {
        while (pila.size() > 1) pila.pop().cerrar();
        abrir(new Detalle(p));
    }

    void nota(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // ---- Espera ----

    void esperar(String s, boolean cancelable) {
        listoEspera();
        cancelado = false;
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFA1C1C1C);
        f.setClickable(true);
        LinearLayout l = Ui.columna(this);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        l.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 190), Ui.dp(this, 76)));
        esperaTexto = Ui.texto(this, s, 18, Ui.BLANCO);
        esperaTexto.setGravity(Gravity.CENTER);
        l.addView(esperaTexto, Ui.lp(Ui.dp(this, 260), Ui.W, Ui.dp(this, 26)));
        esperaBarra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        esperaBarra.setIndeterminate(true);
        esperaBarra.setMax(100);
        esperaBarra.setProgressTintList(ColorStateList.valueOf(Ui.BLANCO));
        esperaBarra.setIndeterminateTintList(ColorStateList.valueOf(Ui.BLANCO));
        l.addView(esperaBarra, Ui.lp(Ui.dp(this, 200), Ui.dp(this, 20), Ui.dp(this, 14)));
        if (cancelable) {
            l.addView(Ui.boton(this, 0, "Cancelar", false, () -> {
                cancelado = true;
                esperaTexto.setText("Cancelando…");
            }), Ui.lp(Ui.dp(this, 160), Ui.W, Ui.dp(this, 22)));
        }
        f.addView(l, new FrameLayout.LayoutParams(Ui.W, Ui.W, Gravity.CENTER));
        marco.addView(f, new FrameLayout.LayoutParams(Ui.M, Ui.M));
        espera = f;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Desde cualquier hilo; devuelve false si se pidió cancelar. */
    boolean avance(int porcentaje) {
        App.UI.post(() -> {
            if (esperaBarra == null || espera == null) return;
            esperaBarra.setIndeterminate(false);
            esperaBarra.setProgress(porcentaje, true);
        });
        return !cancelado;
    }

    boolean fueCancelado() {
        return cancelado;
    }

    void listoEspera() {
        if (espera != null) marco.removeView(espera);
        espera = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    boolean viva() {
        return !isDestroyed() && !isFinishing();
    }

    // ---- Crear paquete ----

    void crearPaquete(Boolean tipoFijo, Consumer<Paquete> alCrear) {
        if (!almacen.cabeOtroPaquete()) {
            Ui.aviso(this, "Llegó al máximo de paquetes",
                    "WhatsApp admite hasta " + Almacen.MAX_PAQUETES + " paquetes por aplicación. Elimine alguno para crear otro.",
                    "Entendido", null, null);
            return;
        }
        LinearLayout l = Ui.columna(this);
        l.addView(Ui.negrita(this, "Crear paquete", 22));
        EditText nombre = Ui.campo(this, "Nombre del paquete", 60);
        nombre.setImeOptions(EditorInfo.IME_ACTION_DONE);
        l.addView(nombre, Ui.lp(Ui.M, Ui.W, Ui.dp(this, 18)));
        boolean[] animado = {tipoFijo != null && tipoFijo};
        if (tipoFijo == null) {
            l.addView(Ui.texto(this, "Contenido", 15, Ui.TENUE), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 18)));
            LinearLayout op = new LinearLayout(this);
            View[] cs = new View[2];
            for (int i = 0; i < 2; i++) {
                boolean an = i == 1;
                cs[i] = tarjeta(an ? R.drawable.ic_video : R.drawable.ic_imagen,
                        an ? "Animados" : "Imágenes", an ? "Videos con sonido" : "Estáticas");
                cs[i].setBackground(Ui.opcion(this, animado[0] == an, Ui.dp(this, 14)));
                cs[i].setOnClickListener(v -> {
                    animado[0] = an;
                    cs[0].setBackground(Ui.opcion(this, !an, Ui.dp(this, 14)));
                    cs[1].setBackground(Ui.opcion(this, an, Ui.dp(this, 14)));
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.W, 1);
                if (i == 1) p.leftMargin = Ui.dp(this, 10);
                op.addView(cs[i], p);
            }
            l.addView(op, Ui.lp(Ui.M, Ui.W, Ui.dp(this, 10)));
            l.addView(Ui.texto(this, "Un paquete no puede combinar ambos. Lleva de 3 a 30 stickers.", 14, Ui.TENUE),
                    Ui.lp(Ui.M, Ui.W, Ui.dp(this, 12)));
        } else {
            l.addView(Ui.texto(this, tipoFijo ? "Será de stickers animados con sonido." : "Será de imágenes estáticas.",
                    15, Ui.TENUE), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 12)));
        }
        Dialog d = Ui.hoja(this, l);
        Runnable crear = () -> {
            String s = nombre.getText().toString().trim();
            if (s.isEmpty()) {
                nombre.setError("Escriba un nombre");
                nombre.requestFocus();
                return;
            }
            try {
                Paquete p = almacen.crear(s, animado[0]);
                d.dismiss();
                alCrear.accept(p);
            } catch (Exception e) {
                nota("No se pudo crear el paquete");
            }
        };
        nombre.setOnEditorActionListener((v, a, e) -> {
            crear.run();
            return true;
        });
        l.addView(Ui.boton(this, 0, "Crear", true, crear), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 20)));
        nombre.requestFocus();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.show();
    }

    private View tarjeta(int icono, String titulo, String sub) {
        LinearLayout t = Ui.columna(this);
        int p = Ui.dp(this, 14);
        t.setPadding(p, p, p, p);
        t.addView(Ui.icono(this, icono, Ui.BLANCO), new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)));
        TextView a = Ui.texto(this, titulo, 17, Ui.BLANCO);
        a.setTypeface(Ui.medio(this));
        t.addView(a, Ui.lp(Ui.W, Ui.W, Ui.dp(this, 10)));
        t.addView(Ui.texto(this, sub, 13, Ui.TENUE), Ui.lp(Ui.W, Ui.W, Ui.dp(this, 2)));
        t.setContentDescription(titulo + ", " + sub);
        return t;
    }

    // ---- Crear sticker ----

    void crearSticker(Paquete en) {
        destino = en;
        if (en != null) {
            if (en.lleno()) {
                Ui.aviso(this, "Este paquete está lleno", "Ya tiene 30 stickers, el máximo de WhatsApp.",
                        "Crear otro paquete", () -> crearPaquete(en.animado, this::abrirPaquete), "Cerrar");
                return;
            }
            pedir(en.animado);
            return;
        }
        LinearLayout l = Ui.columna(this);
        l.addView(Ui.negrita(this, "Crear sticker", 22));
        l.addView(Ui.texto(this, "¿Con qué lo va a hacer?", 16, Ui.TENUE), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 6)));
        Dialog d = Ui.hoja(this, l);
        LinearLayout op = new LinearLayout(this);
        for (int i = 0; i < 2; i++) {
            boolean an = i == 1;
            View c = tarjeta(an ? R.drawable.ic_video : R.drawable.ic_imagen, an ? "Un video" : "Una imagen",
                    an ? "Animado, con sonido" : "Estático");
            c.setBackground(Ui.opcion(this, false, Ui.dp(this, 14)));
            c.setOnClickListener(v -> {
                d.dismiss();
                pedir(an);
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.W, 1);
            if (i == 1) p.leftMargin = Ui.dp(this, 10);
            op.addView(c, p);
        }
        l.addView(op, Ui.lp(Ui.M, Ui.W, Ui.dp(this, 18)));
        d.show();
    }

    private void pedir(boolean video) {
        String tipo = video ? "video/*" : "image/*";
        int cod = video ? PIDE_VIDEO : PIDE_IMAGEN;
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType(tipo), cod);
                return;
            } catch (ActivityNotFoundException e) {
                // sigue con el selector general
            }
        }
        pedirArchivo(tipo, cod);
    }

    void pedirArchivo(String tipo, int cod) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType(tipo)
                    .addCategory(Intent.CATEGORY_OPENABLE), cod);
        } catch (ActivityNotFoundException e) {
            nota("No hay una aplicación para elegir archivos");
        }
    }

    @Override
    protected void onActivityResult(int cod, int res, Intent datos) {
        super.onActivityResult(cod, res, datos);
        Uri u = datos == null ? null : datos.getData();
        switch (cod) {
            case PIDE_IMAGEN:
            case PIDE_VIDEO:
                if (res == RESULT_OK && u != null) preparar(u, cod == PIDE_VIDEO);
                break;
            case PIDE_AUDIO:
                if (res == RESULT_OK && u != null && pila.peek() instanceof Editor) ((Editor) pila.peek()).audioElegido(u);
                break;
            case PIDE_WHATSAPP:
                respuestaWhatsApp(res, datos);
                break;
            case PIDE_INSTALAR:
                if (getPackageManager().canRequestPackageInstalls()) instalar();
                break;
            default:
        }
    }

    void preparar(Uri u, boolean video) {
        esperar("Abriendo…", false);
        App.TRABAJO.execute(() -> {
            Editor e = null;
            String error = null;
            try {
                if (video) {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try {
                        r.setDataSource(this, u);
                        long dur = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                        Bitmap b = r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1024, 1024);
                        if (b == null) throw new IllegalArgumentException("sin imagen");
                        if (dur < 300) error = "El video es demasiado corto.";
                        else e = new Editor(this, u, b, dur, Sonido.tiene(this, u), destino);
                    } finally {
                        r.release();
                    }
                } else {
                    Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), u), (d, i, s) -> {
                        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        int m = Math.max(i.getSize().getWidth(), i.getSize().getHeight());
                        if (m > 1280) {
                            d.setTargetSize(Math.max(1, i.getSize().getWidth() * 1280 / m),
                                    Math.max(1, i.getSize().getHeight() * 1280 / m));
                        }
                    });
                    if (b.getConfig() != Bitmap.Config.ARGB_8888) b = b.copy(Bitmap.Config.ARGB_8888, false);
                    b.setHasMipMap(true);
                    e = new Editor(this, u, b, 0, false, destino);
                }
            } catch (Exception | OutOfMemoryError x) {
                android.util.Log.w("Estiker", "No se abrió " + u, x);
                error = video ? "No se pudo abrir ese video. Pruebe con otro." : "No se pudo abrir esa imagen. Pruebe con otra.";
            }
            Editor listo = e;
            String mal = error;
            App.UI.post(() -> {
                if (!viva()) return;
                listoEspera();
                if (listo != null) abrir(listo);
                else Ui.aviso(this, "No se pudo abrir", mal, "Entendido", null, null);
            });
        });
    }

    boolean pedirMicrofono() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true;
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISO_MICROFONO);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int cod, String[] p, int[] r) {
        if (cod != PERMISO_MICROFONO || !(pila.peek() instanceof Editor)) return;
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) ((Editor) pila.peek()).grabar();
        else nota("Para grabar su voz, permita el micrófono");
    }

    /** Elegir dónde guardar: solo paquetes compatibles y con espacio, o uno nuevo. */
    void elegirPaquete(boolean animado, Consumer<Paquete> r) {
        List<Paquete> ps = almacen.conEspacio(animado);
        if (ps.isEmpty()) {
            boolean hay = false;
            for (Paquete p : almacen.todos()) hay |= p.animado == animado;
            Ui.aviso(this, hay ? "Sus paquetes están llenos" : "Aún no hay un paquete",
                    (hay ? "Todos los paquetes " : "No hay paquetes ") + (animado ? "de animados" : "de imágenes")
                            + (hay ? " tienen 30 stickers. " : " todavía. ") + "Cree uno y el sticker se guardará ahí.",
                    "Crear paquete", () -> crearPaquete(animado, r), "Volver");
            return;
        }
        LinearLayout l = Ui.columna(this);
        l.addView(Ui.negrita(this, "¿En qué paquete lo guardo?", 22));
        Dialog d = Ui.hoja(this, l);
        LinearLayout lista = Ui.columna(this);
        for (Paquete p : ps) {
            LinearLayout f = Ui.columna(this);
            TextView n = Ui.texto(this, p.nombre, 18, Ui.BLANCO);
            n.setTypeface(Ui.medio(this));
            f.addView(n);
            f.addView(Ui.texto(this, p.stickers.size() + " de 30", 14, Ui.TENUE));
            f.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 14), Ui.dp(this, 11));
            f.setBackground(Ui.opcion(this, false, Ui.dp(this, 12)));
            f.setOnClickListener(v -> {
                d.dismiss();
                r.accept(p);
            });
            lista.addView(f, Ui.lp(Ui.M, Ui.W, Ui.dp(this, 8)));
        }
        ScrollView s = new ScrollView(this) {
            @Override
            protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(Ui.dp(getContext(), 300), MeasureSpec.AT_MOST));
            }
        };
        s.addView(lista);
        l.addView(s, Ui.lp(Ui.M, Ui.W, Ui.dp(this, 10)));
        l.addView(Ui.boton(this, R.drawable.ic_nuevo_paquete, "Crear paquete", false, () -> {
            d.dismiss();
            crearPaquete(animado, r);
        }), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 14)));
        d.show();
    }

    // ---- Pantalla: paquetes ----

    final class Inicio extends Pantalla {
        @Override
        View crear() {
            Principal a = Principal.this;
            ScrollView s = new ScrollView(a);
            s.setFillViewport(true);
            s.setVerticalScrollBarEnabled(false);
            LinearLayout l = Ui.columna(a);
            l.setPadding(Ui.dp(a, 22), Ui.dp(a, 26), Ui.dp(a, 18), Ui.dp(a, 20));
            ImageView logo = new ImageView(a);
            logo.setImageResource(R.drawable.logo);
            logo.setContentDescription("Estiker");
            l.addView(logo, new LinearLayout.LayoutParams(Ui.dp(a, 150), Ui.dp(a, 60)));
            List<Paquete> ps = almacen.todos();
            if (ps.isEmpty()) {
                LinearLayout v = Ui.columna(a);
                v.addView(Ui.texto(a, "Mis paquetes", 15, Ui.TENUE));
                v.addView(Ui.negrita(a, "Aún no hay ninguno", 25), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 4)));
                v.addView(Ui.texto(a, "Cree un paquete, llénelo con al menos 3 stickers y agréguelo a WhatsApp.",
                        16, Ui.TENUE), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 8)));
                l.addView(Ui.conBarra(a, v), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 64)));
                l.addView(Ui.boton(a, R.drawable.ic_nuevo_paquete, "Crear paquete", true,
                        () -> crearPaquete(null, p -> abrirPaquete(p))), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 30)));
            } else {
                boolean primero = true;
                for (Paquete p : ps) {
                    l.addView(renglon(p), Ui.lp(Ui.M, Ui.W, Ui.dp(a, primero ? 40 : 18)));
                    primero = false;
                }
            }
            l.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
            l.addView(Ui.texto(a, "Versión " + Actualizador.instalada(a).versionName, 13, 0x99FFFFFF),
                    Ui.lp(Ui.W, Ui.W, Ui.dp(a, 40)));
            s.addView(l);
            return s;
        }

        private View renglon(Paquete p) {
            Principal a = Principal.this;
            LinearLayout v = Ui.columna(a);
            v.addView(Ui.texto(a, p.tipo(), 15, Ui.TENUE));
            v.addView(Ui.negrita(a, p.nombre, 25), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 3)));
            String e = p.stickers.size() + " de 30 stickers";
            if (p.pendiente()) e += "\nCambios sin actualizar en WhatsApp";
            else if (!p.completo()) e += "\n" + faltan(p);
            v.addView(Ui.texto(a, e, 15, Ui.TENUE), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 5)));
            if (!p.stickers.isEmpty()) {
                LinearLayout f = new LinearLayout(a);
                for (int i = 0; i < Math.min(4, p.stickers.size()); i++) {
                    LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(Ui.dp(a, 46), Ui.dp(a, 46));
                    q.rightMargin = Ui.dp(a, 8);
                    f.addView(miniatura(p, p.stickers.get(i), 46), q);
                }
                v.addView(f, Ui.lp(Ui.M, Ui.W, Ui.dp(a, 12)));
            }
            LinearLayout r = Ui.conBarra(a, v);
            r.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
            r.setBackground(Ui.tocable(null, Ui.dp(a, 12)));
            r.setContentDescription("Paquete " + p.nombre + ", " + p.tipo() + ", " + p.stickers.size() + " de 30");
            r.setOnClickListener(x -> abrirPaquete(p));
            return r;
        }

        @Override
        void franja(LinearLayout f) {
            franjaGeneral(f, true);
        }
    }

    static String faltan(Paquete p) {
        int n = Paquete.MIN - p.stickers.size();
        return n == 1 ? "Falta 1 para agregarlo a WhatsApp" : "Faltan " + n + " para agregarlo a WhatsApp";
    }

    ImageView miniatura(Paquete p, Paquete.Sticker s, int dp) {
        ImageView i = new ImageView(this);
        i.setScaleType(ImageView.ScaleType.FIT_CENTER);
        String k = p.id + "/" + s.archivo;
        Bitmap b = vistas.get(k);
        if (b != null) {
            i.setImageBitmap(b);
            return i;
        }
        File f = almacen.archivo(p.id, s.archivo);
        App.LIGERO.execute(() -> {
            try {
                Bitmap n = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, x, y) -> d.setTargetSize(220, 220));
                vistas.put(k, n);
                App.UI.post(() -> i.setImageBitmap(n));
            } catch (Exception e) {
                android.util.Log.w("Estiker", "Miniatura", e);
            }
        });
        return i;
    }

    // ---- Pantalla: un paquete ----

    final class Detalle extends Pantalla {
        final Paquete p;
        private LinearLayout pie;

        Detalle(Paquete p) {
            this.p = p;
        }

        @Override
        View crear() {
            Principal a = Principal.this;
            LinearLayout l = Ui.columna(a);
            LinearLayout cab = new LinearLayout(a);
            cab.setGravity(Gravity.CENTER_VERTICAL);
            cab.addView(Ui.botonIcono(a, R.drawable.ic_volver, "Volver", a::onBackPressed),
                    new LinearLayout.LayoutParams(Ui.dp(a, 46), Ui.dp(a, 46)));
            cab.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
            cab.addView(Ui.botonIcono(a, R.drawable.ic_menu, "Opciones del paquete", this::opciones),
                    new LinearLayout.LayoutParams(Ui.dp(a, 46), Ui.dp(a, 46)));
            cab.setPadding(Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8), 0);
            l.addView(cab);

            ScrollView s = new ScrollView(a);
            s.setVerticalScrollBarEnabled(false);
            LinearLayout c = Ui.columna(a);
            c.setPadding(Ui.dp(a, 22), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 18));
            LinearLayout t = Ui.columna(a);
            t.addView(Ui.texto(a, p.tipo(), 15, Ui.TENUE));
            t.addView(Ui.negrita(a, p.nombre, 27), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 3)));
            t.addView(Ui.texto(a, p.stickers.size() + " de 30 stickers", 15, Ui.TENUE), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 5)));
            c.addView(Ui.conBarra(a, t));

            GridLayout g = new GridLayout(a);
            g.setColumnCount(3);
            int hueco = Ui.dp(a, 8);
            int ancho = getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 78 + 40);
            int lado = (ancho - 2 * hueco) / 3;
            int k = 0;
            if (!p.lleno()) {
                ImageView mas = Ui.icono(a, R.drawable.ic_mas, Ui.BLANCO);
                int q = lado / 3;
                mas.setPadding(q, q, q, q);
                android.graphics.drawable.GradientDrawable fondo = Ui.caja(Ui.VERDE, Ui.dp(a, 14));
                fondo.setStroke(Ui.dp(a, 1), 0x40FFFFFF);
                mas.setBackground(Ui.tocable(fondo, Ui.dp(a, 14)));
                mas.setContentDescription("Crear sticker en este paquete");
                mas.setOnClickListener(v -> crearSticker(p));
                g.addView(mas, celda(k++, lado, hueco));
            }
            for (Paquete.Sticker st : p.stickers) {
                FrameLayout f = new FrameLayout(a);
                int m = Ui.dp(a, 5);
                f.setBackground(Ui.tocable(Ui.caja(0xFF303030, Ui.dp(a, 14)), Ui.dp(a, 14)));
                FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(Ui.M, Ui.M);
                q.setMargins(m, m, m, m);
                f.addView(miniatura(p, st, 90), q);
                if (st.sonido != null) {
                    ImageView so = Ui.icono(a, R.drawable.ic_sonido, Ui.BLANCO);
                    int r = Ui.dp(a, 4);
                    so.setPadding(r, r, r, r);
                    so.setBackground(Ui.caja(0xD9014948, Ui.dp(a, 12)));
                    q = new FrameLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24), Gravity.BOTTOM | Gravity.RIGHT);
                    q.setMargins(0, 0, m, m);
                    f.addView(so, q);
                }
                int num = p.stickers.indexOf(st) + 1;
                f.setContentDescription("Sticker " + num + (st.sonido != null ? ", con sonido" : ""));
                f.setOnClickListener(v -> ver(p, st));
                g.addView(f, celda(k++, lado, hueco));
            }
            c.addView(g, Ui.lp(Ui.M, Ui.W, Ui.dp(a, 24)));
            s.addView(c);
            l.addView(s, new LinearLayout.LayoutParams(Ui.M, 0, 1));
            pie = Ui.columna(a);
            pie.setPadding(Ui.dp(a, 22), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 16));
            l.addView(pie);
            dibujarPie(p.enviada > 0);
            comprobar();
            return l;
        }

        private GridLayout.LayoutParams celda(int k, int lado, int hueco) {
            GridLayout.LayoutParams q = new GridLayout.LayoutParams();
            q.width = lado;
            q.height = lado;
            q.rightMargin = k % 3 == 2 ? 0 : hueco;
            q.bottomMargin = hueco;
            return q;
        }

        private void dibujarPie(boolean loTiene) {
            Principal a = Principal.this;
            pie.removeAllViews();
            if (!p.completo()) {
                TextView t = Ui.texto(a, faltan(p), 15, Ui.TENUE);
                t.setGravity(Gravity.CENTER);
                pie.addView(t, new LinearLayout.LayoutParams(Ui.M, Ui.W));
                pie.addView(Ui.boton(a, R.drawable.ic_mas, "Crear sticker", true, () -> crearSticker(p)),
                        Ui.lp(Ui.M, Ui.W, Ui.dp(a, 10)));
            } else if (!loTiene) {
                pie.addView(Ui.boton(a, R.drawable.ic_chat, "Agregar a WhatsApp", true, () -> enviar(p)));
            } else if (p.enviada != p.version) {
                pie.addView(Ui.boton(a, R.drawable.ic_subir, "Actualizar en WhatsApp", true, () -> enviar(p)));
            } else {
                TextView t = Ui.texto(a, "Al día en WhatsApp", 15, Ui.TENUE);
                t.setGravity(Gravity.CENTER);
                pie.addView(t, new LinearLayout.LayoutParams(Ui.M, Ui.W));
                pie.addView(Ui.boton(a, R.drawable.ic_chat, "Enviar de nuevo", false, () -> enviar(p)),
                        Ui.lp(Ui.M, Ui.W, Ui.dp(a, 10)));
            }
        }

        private void comprobar() {
            App.LIGERO.execute(() -> {
                boolean t = WhatsApp.loTieneAlguno(Principal.this, p.id);
                App.UI.post(() -> {
                    if (viva() && pila.peek() == this) dibujarPie(t);
                });
            });
        }

        private void opciones() {
            Principal a = Principal.this;
            LinearLayout l = Ui.columna(a);
            l.addView(Ui.negrita(a, p.nombre, 22));
            Dialog d = Ui.hoja(a, l);
            l.addView(Ui.boton(a, R.drawable.ic_editar, "Cambiar nombre", false, () -> {
                d.dismiss();
                renombrar();
            }), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 18)));
            l.addView(Ui.boton(a, R.drawable.ic_borrar, "Eliminar paquete", false, () -> {
                d.dismiss();
                Ui.aviso(a, "¿Eliminar este paquete?", "Se borrarán sus " + p.stickers.size()
                                + " stickers de Estiker y no se podrán recuperar."
                                + (p.enviada > 0 ? " Si ya está en WhatsApp, quítelo también desde ahí." : ""),
                        "Eliminar", () -> {
                            almacen.borrar(p);
                            aInicio();
                        }, "Cancelar");
            }), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 10)));
            d.show();
        }

        private void renombrar() {
            Principal a = Principal.this;
            LinearLayout l = Ui.columna(a);
            l.addView(Ui.negrita(a, "Nombre del paquete", 22));
            EditText e = Ui.campo(a, "Nombre del paquete", 60);
            e.setText(p.nombre);
            e.setSelection(e.length());
            l.addView(e, Ui.lp(Ui.M, Ui.W, Ui.dp(a, 16)));
            Dialog d = Ui.hoja(a, l);
            l.addView(Ui.boton(a, 0, "Guardar", true, () -> {
                String s = e.getText().toString().trim();
                if (s.isEmpty()) return;
                try {
                    if (!s.equals(p.nombre)) almacen.renombrar(p, s);
                } catch (Exception x) {
                    nota("No se pudo guardar el nombre");
                }
                d.dismiss();
                mostrar();
            }), Ui.lp(Ui.M, Ui.W, Ui.dp(a, 18)));
            e.requestFocus();
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            d.show();
        }

        @Override
        void reanudar() {
            if (pie != null) comprobar();
        }

        @Override
        void franja(LinearLayout f) {
            franjaGeneral(f, true);
        }
    }

    /** Ver un sticker, oírlo o eliminarlo. */
    void ver(Paquete p, Paquete.Sticker s) {
        LinearLayout l = Ui.columna(this);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView i = new ImageView(this);
        i.setBackground(Ui.caja(0xFF3C3C3C, Ui.dp(this, 18)));
        int m = Ui.dp(this, 14);
        i.setPadding(m, m, m, m);
        l.addView(i, new LinearLayout.LayoutParams(Ui.dp(this, 250), Ui.dp(this, 250)));
        Dialog d = Ui.hoja(this, l);
        try {
            Drawable g = ImageDecoder.decodeDrawable(ImageDecoder.createSource(almacen.archivo(p.id, s.archivo)));
            i.setImageDrawable(g);
            if (g instanceof AnimatedImageDrawable) {
                ((AnimatedImageDrawable) g).setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                ((AnimatedImageDrawable) g).start();
            }
        } catch (Exception e) {
            android.util.Log.w("Estiker", "Vista", e);
        }
        MediaPlayer[] mp = {null};
        if (s.sonido != null) {
            Runnable oir = () -> {
                if (mp[0] != null) mp[0].release();
                mp[0] = MediaPlayer.create(this, Uri.fromFile(almacen.archivo(p.id, s.sonido)));
                if (mp[0] != null) mp[0].start();
            };
            l.addView(Ui.boton(this, R.drawable.ic_sonido, "Escuchar", true, oir), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 18)));
        }
        l.addView(Ui.boton(this, R.drawable.ic_borrar, "Eliminar sticker", false, () -> {
            d.dismiss();
            if (p.enviada > 0 && p.stickers.size() <= Paquete.MIN) {
                Ui.aviso(this, "Agregue otro antes",
                        "Este paquete ya está en WhatsApp y necesita al menos 3 stickers. Cree uno más y después elimine este.",
                        "Entendido", null, null);
                return;
            }
            Ui.aviso(this, "¿Eliminar este sticker?", p.enviada > 0
                    ? "Se quitará de WhatsApp cuando actualice el paquete." : "No se podrá recuperar.", "Eliminar", () -> {
                try {
                    almacen.quitar(p, s);
                } catch (Exception e) {
                    nota("No se pudo eliminar");
                }
                mostrar();
            }, "Cancelar");
        }), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 10)));
        d.setOnDismissListener(x -> {
            if (mp[0] != null) mp[0].release();
            mp[0] = null;
        });
        d.show();
    }

    // ---- WhatsApp ----

    void enviar(Paquete p) {
        List<String> apps = WhatsApp.instalados(this);
        if (apps.isEmpty()) {
            Ui.aviso(this, "WhatsApp no está instalado", "Instale WhatsApp en este teléfono para agregar el paquete.",
                    "Entendido", null, null);
        } else if (apps.size() == 1) {
            enviar(p, apps.get(0));
        } else {
            LinearLayout l = Ui.columna(this);
            l.addView(Ui.negrita(this, "¿En cuál WhatsApp?", 22));
            Dialog d = Ui.hoja(this, l);
            for (String s : apps) {
                l.addView(Ui.boton(this, R.drawable.ic_chat, s.equals(WhatsApp.NORMAL) ? "WhatsApp" : "WhatsApp Business",
                        s.equals(WhatsApp.NORMAL), () -> {
                            d.dismiss();
                            enviar(p, s);
                        }), Ui.lp(Ui.M, Ui.W, Ui.dp(this, 14)));
            }
            d.show();
        }
    }

    private void enviar(Paquete p, String app) {
        enviando = p;
        versionEnviada = p.version;
        try {
            startActivityForResult(WhatsApp.agregar(app, p), PIDE_WHATSAPP);
        } catch (ActivityNotFoundException | SecurityException e) {
            Ui.aviso(this, "WhatsApp no respondió", "Actualice WhatsApp desde Play Store y vuelva a intentarlo.",
                    "Entendido", null, null);
        }
    }

    private void respuestaWhatsApp(int res, Intent datos) {
        Paquete p = enviando;
        enviando = null;
        if (p == null) return;
        String error = datos == null ? null : datos.getStringExtra("validation_error");
        if (error != null) {
            Ui.aviso(this, "WhatsApp no aceptó el paquete", "Motivo que dio WhatsApp: " + error, "Entendido", null, null);
            return;
        }
        int v = versionEnviada;
        boolean antes = p.enviada > 0;
        App.LIGERO.execute(() -> {
            boolean esta = res == RESULT_OK || WhatsApp.loTieneAlguno(this, p.id);
            if (esta) almacen.marcarEnviado(p, v);
            App.UI.post(() -> {
                if (!viva() || !esta) return;
                nota(antes ? "Paquete actualizado. WhatsApp puede tardar un momento en mostrarlo"
                        : "Paquete agregado a WhatsApp");
                if (pila.peek() instanceof Detalle) mostrar();
            });
        });
    }

    // ---- Actualizaciones de la app ----

    private void buscarEnSilencio() {
        SharedPreferences pr = getSharedPreferences("ajustes", MODE_PRIVATE);
        if (System.currentTimeMillis() - pr.getLong("busqueda", 0) < 6 * 3600_000L) return;
        App.LIGERO.execute(() -> {
            try {
                Actualizador.Nueva n = Actualizador.buscar(this);
                pr.edit().putLong("busqueda", n == null ? System.currentTimeMillis() : 0).apply();
                App.UI.post(() -> {
                    if (!viva()) return;
                    nueva = n;
                    if (n != null) dibujarFranja();
                });
            } catch (Exception e) {
                // sin internet: se intentará la próxima vez
            }
        });
    }

    private void actualizar() {
        esperar("Buscando actualización…", false);
        App.LIGERO.execute(() -> {
            Actualizador.Nueva n = null;
            boolean mal = false;
            try {
                n = Actualizador.buscar(this);
            } catch (Exception e) {
                android.util.Log.w("Estiker", "Actualización", e);
                mal = true;
            }
            Actualizador.Nueva r = n;
            boolean error = mal;
            App.UI.post(() -> {
                if (!viva()) return;
                listoEspera();
                if (error) {
                    Ui.aviso(this, "No se pudo buscar", "Revise su conexión a internet y vuelva a intentarlo.", "Entendido", null, null);
                } else if (r == null) {
                    nueva = null;
                    dibujarFranja();
                    Ui.aviso(this, "Estiker está al día", "Tiene la versión " + Actualizador.instalada(this).versionName + ", la más reciente.",
                            "Entendido", null, null);
                } else {
                    nueva = r;
                    dibujarFranja();
                    Ui.aviso(this, "Hay una versión nueva: " + r.nombre, r.notas.isEmpty() ? null : r.notas,
                            "Descargar e instalar", this::descargar, "Ahora no");
                }
            });
        });
    }

    private void descargar() {
        Actualizador.Nueva n = nueva;
        if (n == null) return;
        esperar("Descargando la versión " + n.nombre + "…", false);
        App.TRABAJO.execute(() -> {
            boolean ok = true;
            try {
                Actualizador.descargar(this, n, this::avance);
            } catch (Exception e) {
                android.util.Log.w("Estiker", "Descarga", e);
                ok = false;
            }
            boolean bien = ok;
            App.UI.post(() -> {
                if (!viva()) return;
                listoEspera();
                if (!bien) {
                    Ui.aviso(this, "No se pudo descargar", "Revise su conexión y vuelva a intentarlo.", "Entendido", null, null);
                } else if (!getPackageManager().canRequestPackageInstalls()) {
                    Ui.aviso(this, "Falta un permiso", "Android pide autorizar a Estiker para instalar sus propias actualizaciones. Actívelo y regrese.",
                            "Abrir ajustes", () -> startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())), PIDE_INSTALAR), "Ahora no");
                } else {
                    instalar();
                }
            });
        });
    }

    private void instalar() {
        try {
            startActivity(Actualizador.instalar());
        } catch (ActivityNotFoundException e) {
            nota("No se pudo abrir el instalador");
        }
    }
}
