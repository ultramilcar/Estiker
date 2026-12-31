package com.bernardofunes.estiker;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/** Conversación con WhatsApp: qué versión hay y si ya tiene un paquete. */
final class WhatsApp {
    static final String NORMAL = "com.whatsapp";
    static final String NEGOCIOS = "com.whatsapp.w4b";

    static List<String> instalados(Context c) {
        List<String> r = new ArrayList<>();
        for (String p : new String[]{NORMAL, NEGOCIOS}) {
            try {
                if (c.getPackageManager().getApplicationInfo(p, 0).enabled) r.add(p);
            } catch (PackageManager.NameNotFoundException e) {
                // no está
            }
        }
        return r;
    }

    /** true/false según WhatsApp; null si no se pudo saber. */
    static Boolean tiene(Context c, String app, String id) {
        String aut = app + ".provider.sticker_whitelist_check";
        ProviderInfo i = c.getPackageManager().resolveContentProvider(aut, PackageManager.GET_META_DATA);
        if (i == null) return null;
        Uri u = new Uri.Builder().scheme("content").authority(aut).appendPath("is_whitelisted")
                .appendQueryParameter("authority", ProveedorStickers.AUTORIDAD)
                .appendQueryParameter("identifier", id).build();
        try (Cursor q = c.getContentResolver().query(u, null, null, null, null)) {
            if (q == null || !q.moveToFirst()) return null;
            return q.getInt(q.getColumnIndexOrThrow("result")) == 1;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean loTieneAlguno(Context c, String id) {
        for (String a : instalados(c)) if (Boolean.TRUE.equals(tiene(c, a, id))) return true;
        return false;
    }

    static Intent agregar(String app, Paquete p) {
        return new Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
                .setPackage(app)
                .putExtra("sticker_pack_id", p.id)
                .putExtra("sticker_pack_authority", ProveedorStickers.AUTORIDAD)
                .putExtra("sticker_pack_name", p.nombre);
    }

    private WhatsApp() {
    }
}
