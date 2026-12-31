package com.bernardofunes.estiker;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Un paquete de stickers. Solo el paquete lleva nombre; el de cada sticker es interno. */
final class Paquete {
    static final int MIN = 3;
    static final int MAX = 30;

    static final class Sticker {
        String archivo;
        String sonido;  // null si no tiene

        Sticker(String archivo, String sonido) {
            this.archivo = archivo;
            this.sonido = sonido;
        }
    }

    String id;
    String nombre;
    boolean animado;
    /** Cambia con cada modificación: así WhatsApp sabe que hay contenido nuevo. */
    int version = 1;
    /** Última versión que se envió a WhatsApp; 0 si nunca. */
    int enviada = 0;
    final List<Sticker> stickers = new ArrayList<>();

    boolean lleno() {
        return stickers.size() >= MAX;
    }

    boolean completo() {
        return stickers.size() >= MIN;
    }

    boolean pendiente() {
        return enviada > 0 && enviada != version;
    }

    String tipo() {
        return animado ? "Animados con sonido" : "Imágenes estáticas";
    }

    JSONObject aJson() throws JSONException {
        JSONArray a = new JSONArray();
        for (Sticker s : stickers) {
            JSONObject o = new JSONObject().put("archivo", s.archivo);
            if (s.sonido != null) o.put("sonido", s.sonido);
            a.put(o);
        }
        return new JSONObject().put("id", id).put("nombre", nombre).put("animado", animado)
                .put("version", version).put("enviada", enviada).put("stickers", a);
    }

    static Paquete deJson(JSONObject o) throws JSONException {
        Paquete p = new Paquete();
        p.id = o.getString("id");
        p.nombre = o.getString("nombre");
        p.animado = o.getBoolean("animado");
        p.version = o.getInt("version");
        p.enviada = o.optInt("enviada", 0);
        JSONArray a = o.getJSONArray("stickers");
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.getJSONObject(i);
            p.stickers.add(new Sticker(s.getString("archivo"), s.has("sonido") ? s.getString("sonido") : null));
        }
        return p;
    }
}
