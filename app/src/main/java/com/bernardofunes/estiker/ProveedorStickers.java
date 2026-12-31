package com.bernardofunes.estiker;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Collections;
import java.util.List;

/**
 * Lo que WhatsApp consulta. Los nombres de columnas y rutas los fija su especificación oficial
 * (github.com/WhatsApp/stickers) y no se pueden cambiar.
 */
public class ProveedorStickers extends ContentProvider {
    static final String AUTORIDAD = "com.bernardofunes.estiker.stickers";
    private static final String AUTOR = "Estiker";

    static Uri uri(String... partes) {
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTORIDAD);
        for (String p : partes) b.appendPath(p);
        return b.build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String orden) {
        List<String> s = uri.getPathSegments();
        String ruta = s.isEmpty() ? "" : s.get(0);
        Almacen al = Almacen.de(getContext());
        MatrixCursor c;
        if (ruta.equals("metadata") && s.size() <= 2) {
            List<Paquete> ps;
            if (s.size() == 1) {
                ps = al.todos();
                ps.removeIf(p -> !p.completo());
            } else {
                Paquete p = al.buscar(s.get(1));
                ps = p == null ? Collections.emptyList() : Collections.singletonList(p);
            }
            c = new MatrixCursor(new String[]{
                    "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher",
                    "sticker_pack_icon", "android_play_store_link", "ios_app_download_link",
                    "sticker_pack_publisher_email", "sticker_pack_publisher_website",
                    "sticker_pack_privacy_policy_website", "sticker_pack_license_agreement_website",
                    "image_data_version", "whatsapp_will_not_cache_stickers", "animated_sticker_pack"});
            for (Paquete p : ps) {
                c.addRow(new Object[]{p.id, p.nombre, AUTOR, Almacen.ICONO, "", "", "", "", "", "",
                        String.valueOf(p.version), 0, p.animado ? 1 : 0});
            }
        } else if (ruta.equals("stickers") && s.size() == 2) {
            c = new MatrixCursor(new String[]{"sticker_file_name", "sticker_emoji",
                    "sticker_accessibility_text", "sticker_sound_file_name"});
            Paquete p = al.buscar(s.get(1));
            if (p != null) {
                synchronized (al) {
                    for (Paquete.Sticker k : p.stickers) {
                        c.addRow(new Object[]{k.archivo, "\uD83D\uDE00", "", k.sonido});
                    }
                }
            }
        } else {
            throw new IllegalArgumentException("Ruta desconocida: " + uri);
        }
        c.setNotificationUri(getContext().getContentResolver(), uri);
        return c;
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String modo) throws FileNotFoundException {
        List<String> s = uri.getPathSegments();
        if (!"r".equals(modo) || s.size() != 3 || !s.get(0).equals("stickers_asset")) return null;
        Almacen al = Almacen.de(getContext());
        Paquete p = al.buscar(s.get(1));
        String nombre = s.get(2);
        if (p == null || !pertenece(al, p, nombre)) return null;
        File f = al.archivo(p.id, nombre);
        return new AssetFileDescriptor(
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY), 0, f.length());
    }

    private static boolean pertenece(Almacen al, Paquete p, String nombre) {
        if (nombre.equals(Almacen.ICONO)) return true;
        synchronized (al) {
            for (Paquete.Sticker k : p.stickers) {
                if (nombre.equals(k.archivo) || nombre.equals(k.sonido)) return true;
            }
        }
        return false;
    }

    @Override
    public String getType(Uri uri) {
        List<String> s = uri.getPathSegments();
        String ruta = s.isEmpty() ? "" : s.get(0);
        switch (ruta) {
            case "metadata":
                return "vnd.android.cursor." + (s.size() == 1 ? "dir" : "item") + "/vnd." + AUTORIDAD + ".metadata";
            case "stickers":
                return "vnd.android.cursor.dir/vnd." + AUTORIDAD + ".stickers";
            case "stickers_asset":
                String n = uri.getLastPathSegment();
                return n.endsWith(".png") ? "image/png" : n.endsWith(".opus") ? "audio/ogg" : "image/webp";
            default:
                throw new IllegalArgumentException("Ruta desconocida: " + uri);
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        throw new UnsupportedOperationException();
    }
}
