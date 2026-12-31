package com.bernardofunes.estiker;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AtomicFile;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Guarda los paquetes en la memoria privada de la app, una carpeta por paquete. */
final class Almacen {
    /** WhatsApp admite hasta 10 paquetes por aplicación. */
    static final int MAX_PAQUETES = 10;
    static final String ICONO = "icono.png";

    private static Almacen unico;
    private final Context ctx;
    private final File raiz;
    private final List<Paquete> paquetes = new ArrayList<>();

    static synchronized Almacen de(Context c) {
        if (unico == null) unico = new Almacen(c.getApplicationContext() != null ? c.getApplicationContext() : c);
        return unico;
    }

    private Almacen(Context c) {
        ctx = c;
        raiz = new File(c.getFilesDir(), "paquetes");
        raiz.mkdirs();
        File[] dirs = raiz.listFiles(File::isDirectory);
        if (dirs == null) return;
        for (File d : dirs) {
            try {
                byte[] b = new AtomicFile(new File(d, "paquete.json")).readFully();
                paquetes.add(Paquete.deJson(new JSONObject(new String(b, StandardCharsets.UTF_8))));
            } catch (Exception e) {
                android.util.Log.w("Estiker", "Paquete ilegible: " + d.getName(), e);
            }
        }
        paquetes.sort((a, b) -> b.id.compareTo(a.id));
    }

    synchronized List<Paquete> todos() {
        return new ArrayList<>(paquetes);
    }

    synchronized Paquete buscar(String id) {
        for (Paquete p : paquetes) if (p.id.equals(id)) return p;
        return null;
    }

    synchronized List<Paquete> conEspacio(boolean animado) {
        List<Paquete> r = new ArrayList<>();
        for (Paquete p : paquetes) if (p.animado == animado && !p.lleno()) r.add(p);
        return r;
    }

    synchronized boolean cabeOtroPaquete() {
        return paquetes.size() < MAX_PAQUETES;
    }

    synchronized Paquete crear(String nombre, boolean animado) throws IOException {
        if (!cabeOtroPaquete()) throw new IOException("Límite de paquetes");
        Paquete p = new Paquete();
        p.id = "estiker_" + System.currentTimeMillis();
        p.nombre = nombre;
        p.animado = animado;
        if (!carpeta(p.id).mkdirs()) throw new IOException("No se pudo crear la carpeta");
        escribir(p);
        paquetes.add(0, p);
        return p;
    }

    synchronized void renombrar(Paquete p, String nombre) throws IOException {
        p.nombre = nombre;
        cambiado(p);
    }

    /** El nombre del archivo es interno y lo genera la app. */
    synchronized void agregar(Paquete p, byte[] webp, File sonido) throws IOException {
        if (p.lleno()) throw new IOException("El paquete está lleno");
        String base = "s" + System.currentTimeMillis();
        File f = new File(carpeta(p.id), base + ".webp");
        String nombreSonido = null;
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(webp);
            o.getFD().sync();
        }
        if (sonido != null) {
            nombreSonido = base + ".opus";
            java.nio.file.Files.copy(sonido.toPath(), new File(carpeta(p.id), nombreSonido).toPath());
        }
        p.stickers.add(new Paquete.Sticker(f.getName(), nombreSonido));
        if (p.stickers.size() == 1) icono(p);
        cambiado(p);
    }

    synchronized void quitar(Paquete p, Paquete.Sticker s) throws IOException {
        boolean eraPrimero = p.stickers.indexOf(s) == 0;
        if (!p.stickers.remove(s)) return;
        if (eraPrimero && !p.stickers.isEmpty()) icono(p);
        cambiado(p);
        new File(carpeta(p.id), s.archivo).delete();
        if (s.sonido != null) new File(carpeta(p.id), s.sonido).delete();
    }

    synchronized void borrar(Paquete p) {
        paquetes.remove(p);
        File[] fs = carpeta(p.id).listFiles();
        if (fs != null) for (File f : fs) f.delete();
        carpeta(p.id).delete();
        avisar(p);
    }

    synchronized void marcarEnviado(Paquete p, int version) {
        p.enviada = version;
        try {
            escribir(p);
        } catch (IOException e) {
            android.util.Log.w("Estiker", "No se guardó el estado", e);
        }
    }

    File archivo(String id, String nombre) {
        return new File(carpeta(id), nombre);
    }

    private File carpeta(String id) {
        return new File(raiz, id);
    }

    private void cambiado(Paquete p) throws IOException {
        p.version++;
        escribir(p);
        avisar(p);
    }

    private void avisar(Paquete p) {
        ctx.getContentResolver().notifyChange(ProveedorStickers.uri("metadata"), null);
        ctx.getContentResolver().notifyChange(ProveedorStickers.uri("metadata", p.id), null);
        ctx.getContentResolver().notifyChange(ProveedorStickers.uri("stickers", p.id), null);
    }

    private void escribir(Paquete p) throws IOException {
        AtomicFile a = new AtomicFile(new File(carpeta(p.id), "paquete.json"));
        FileOutputStream o = a.startWrite();
        try {
            o.write(p.aJson().toString().getBytes(StandardCharsets.UTF_8));
            a.finishWrite(o);
        } catch (Exception e) {
            a.failWrite(o);
            throw new IOException(e);
        }
    }

    /** El icono del paquete en WhatsApp: 96 x 96, tomado del primer sticker. */
    private void icono(Paquete p) throws IOException {
        Bitmap b = ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(archivo(p.id, p.stickers.get(0).archivo)),
                (d, i, s) -> d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
        Bitmap t = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        b.setHasMipMap(true);
        new Canvas(t).drawBitmap(b, null, new Rect(0, 0, 96, 96), new Paint(Paint.FILTER_BITMAP_FLAG));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        t.compress(Bitmap.CompressFormat.PNG, 100, o);
        java.nio.file.Files.write(archivo(p.id, ICONO).toPath(), o.toByteArray());
    }
}
