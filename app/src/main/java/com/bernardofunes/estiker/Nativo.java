package com.bernardofunes.estiker;

import android.graphics.Bitmap;

/** Puente con el núcleo nativo (WebP, Opus y recorte de la figura). */
final class Nativo {
    static {
        System.loadLibrary("estiker");
    }

    interface Progreso {
        /** 0..100; devuelve false para cancelar. */
        boolean avance(int porcentaje);
    }

    static native byte[] fijo(Bitmap b, int maxBytes);

    static native byte[] animado(String rutaCuadros, int lado, int n, int duracionMs, int maxBytes, Progreso p);

    static native boolean opus(short[] pcm, int n, String ruta, int maxBytes);

    static native int[] recortar(Bitmap origen, Bitmap destino, String param, byte[] pesos);

    private Nativo() {
    }
}
