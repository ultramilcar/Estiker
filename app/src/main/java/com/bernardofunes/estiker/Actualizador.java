package com.bernardofunes.estiker;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Busca y descarga la versión publicada en GitHub. Es lo único de la app que usa internet. */
final class Actualizador {
    private static final String BASE = "https://github.com/ultramilcar/Estiker/releases/latest/download/";

    static final class Nueva {
        int codigo;
        String nombre, notas, sha256;
    }

    interface Avance {
        void van(int porcentaje);
    }

    static PackageInfo instalada(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** null si ya se tiene la última. */
    static Nueva buscar(Context c) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        bajar("version.json", o, 64 * 1024, null);
        try {
            JSONObject j = new JSONObject(new String(o.toByteArray(), StandardCharsets.UTF_8));
            Nueva n = new Nueva();
            n.codigo = j.getInt("codigo");
            n.nombre = j.getString("version");
            n.notas = j.optString("notas", "");
            n.sha256 = j.getString("sha256");
            return n.codigo > instalada(c).getLongVersionCode() ? n : null;
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
    }

    static void descargar(Context c, Nueva n, Avance a) throws IOException {
        File f = ProveedorApk.archivo(c);
        try (FileOutputStream o = new FileOutputStream(f)) {
            String sha = bajar("Estiker.apk", o, 200 * 1024 * 1024, a);
            if (!sha.equalsIgnoreCase(n.sha256)) throw new IOException("La descarga llegó incompleta");
        } catch (IOException e) {
            f.delete();
            throw e;
        }
    }

    static Intent instalar() {
        return new Intent(Intent.ACTION_VIEW)
                .setDataAndType(ProveedorApk.URI, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static String bajar(String archivo, OutputStream o, long max, Avance a) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + archivo).openConnection();
        h.setConnectTimeout(12000);
        h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "Estiker");
        h.setUseCaches(false);
        try (InputStream i = h.getInputStream()) {
            if (h.getResponseCode() != 200) throw new IOException("Respuesta " + h.getResponseCode());
            long total = h.getContentLengthLong(), van = 0;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] b = new byte[32768];
            int n, ultimo = -1;
            while ((n = i.read(b)) > 0) {
                van += n;
                if (van > max) throw new IOException("Archivo demasiado grande");
                md.update(b, 0, n);
                o.write(b, 0, n);
                if (a != null && total > 0 && (int) (van * 100 / total) != ultimo) {
                    ultimo = (int) (van * 100 / total);
                    a.van(ultimo);
                }
            }
            StringBuilder s = new StringBuilder();
            for (byte x : md.digest()) s.append(String.format("%02x", x));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            h.disconnect();
        }
    }

    private Actualizador() {
    }
}
