package com.bernardofunes.estiker;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Saca los cuadros de un tramo de video, ya enderezados. */
final class Cuadros {
    interface Destino {
        /** Devuelve false para detener. */
        boolean cuadro(int i, Bitmap b) throws IOException;
    }

    static final class Cancelado extends IOException {
    }

    /** Entrega n cuadros repartidos en [inicioMs, inicioMs + durMs). */
    static void extraer(Context c, Uri u, long inicioMs, long durMs, int n, int ladoMax, Destino d) throws IOException {
        int[] hechos = {0};
        Destino cuenta = (i, b) -> {
            boolean r = d.cuadro(i, b);
            hechos[0] = i + 1;
            return r;
        };
        try {
            rapido(c, u, inicioMs, durMs, n, ladoMax, cuenta);
        } catch (Cancelado e) {
            throw e;
        } catch (Exception | OutOfMemoryError e) {
            Log.w("Estiker", "Lectura rápida falló en el cuadro " + hechos[0] + "; se usa la alterna", e);
            lento(c, u, inicioMs, durMs, n, hechos[0], ladoMax, d);
        }
    }

    // ---- Vía principal: decodificador del teléfono + OpenGL ----

    private static void rapido(Context c, Uri u, long inicioMs, long durMs, int n, int ladoMax, Destino d)
            throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        Lente lente = null;
        try {
            ex.setDataSource(c, u, null);
            int pista = pista(ex, "video/");
            if (pista < 0) throw new IOException("Sin video");
            ex.selectTrack(pista);
            MediaFormat f = ex.getTrackFormat(pista);
            int giro = f.containsKey(MediaFormat.KEY_ROTATION) ? f.getInteger(MediaFormat.KEY_ROTATION) : 0;
            f.setInteger(MediaFormat.KEY_ROTATION, 0);  // se endereza aquí, igual en todos los teléfonos
            int w = f.getInteger(MediaFormat.KEY_WIDTH), h = f.getInteger(MediaFormat.KEY_HEIGHT);
            if (f.containsKey("crop-right") && f.containsKey("crop-left")) {
                w = f.getInteger("crop-right") - f.getInteger("crop-left") + 1;
                h = f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1;
            }
            if (f.containsKey("sar-width") && f.containsKey("sar-height") && f.getInteger("sar-height") > 0) {
                w = Math.round(w * f.getInteger("sar-width") / (float) f.getInteger("sar-height"));
            }
            if (Build.VERSION.SDK_INT >= 31) {
                f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
            }
            int vw = giro % 180 == 0 ? w : h, vh = giro % 180 == 0 ? h : w;
            float e = Math.min(1f, ladoMax / (float) Math.max(vw, vh));
            vw = Math.max(2, Math.round(vw * e));
            vh = Math.max(2, Math.round(vh * e));

            lente = new Lente(vw, vh, giro);
            dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            dec.configure(f, lente.superficie, null, 0);
            dec.start();
            long ini = inicioMs * 1000, paso = durMs * 1000 / n;
            long tol = Math.min(paso / 2, 17000);
            ex.seekTo(ini, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean finEntrada = false, finSalida = false;
            int k = 0;
            long limite = System.nanoTime() + 6_000_000_000L;
            boolean hayImagen = false;
            while (k < n && !finSalida) {
                if (Thread.interrupted()) throw new Cancelado();
                if (!finEntrada) {
                    int in = dec.dequeueInputBuffer(4000);
                    if (in >= 0) {
                        ByteBuffer b = dec.getInputBuffer(in);
                        int t = ex.readSampleData(b, 0);
                        if (t < 0) {
                            dec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            finEntrada = true;
                        } else {
                            dec.queueInputBuffer(in, 0, t, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int out = dec.dequeueOutputBuffer(info, 4000);
                if (out < 0) {
                    if (System.nanoTime() > limite) throw new IOException("El decodificador no responde");
                    continue;
                }
                limite = System.nanoTime() + 6_000_000_000L;
                finSalida = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                long meta = ini + k * paso;
                boolean sirve = info.size > 0 && info.presentationTimeUs >= meta - tol;
                dec.releaseOutputBuffer(out, sirve);
                if (!sirve) continue;
                lente.esperar();
                Bitmap b = lente.leer();
                hayImagen = true;
                do {
                    if (!d.cuadro(k, b)) throw new Cancelado();
                    k++;
                } while (k < n && ini + k * paso <= info.presentationTimeUs + tol);
            }
            if (!hayImagen) throw new IOException("No se obtuvo ningún cuadro");
            // El video terminó un poco antes: se sostiene el último cuadro.
            for (; k < n; k++) if (!d.cuadro(k, lente.ultima)) throw new Cancelado();
        } finally {
            if (dec != null) {
                try {
                    dec.stop();
                } catch (Exception e) {
                    // ya estaba detenido
                }
                dec.release();
            }
            if (lente != null) lente.cerrar();
            ex.release();
        }
    }

    static int pista(MediaExtractor ex, String prefijo) {
        for (int i = 0; i < ex.getTrackCount(); i++) {
            String m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith(prefijo)) return i;
        }
        return -1;
    }

    /** Recibe los cuadros del decodificador y los dibuja derechos, en RGBA. */
    private static final class Lente implements SurfaceTexture.OnFrameAvailableListener {
        private static final String VS = "uniform mat4 m;attribute vec2 p;attribute vec2 t;varying vec2 v;"
                + "void main(){gl_Position=vec4(p,0.,1.);v=(m*vec4(t,0.,1.)).xy;}";
        private static final String FS = "#extension GL_OES_EGL_image_external : require\n"
                + "precision mediump float;varying vec2 v;uniform samplerExternalOES s;"
                + "void main(){gl_FragColor=vec4(texture2D(s,v).rgb,1.);}";
        final Surface superficie;
        Bitmap ultima;
        private final int w, h, prog;
        private final SurfaceTexture st;
        private final Semaphore listo = new Semaphore(0);
        private final HandlerThread hilo = new HandlerThread("cuadros");
        private final EGLDisplay dpy;
        private final EGLContext ctx;
        private final EGLSurface sup;
        private final FloatBuffer pos, tex;
        private final ByteBuffer px;
        private final float[] m = new float[16];

        Lente(int w, int h, int giro) throws IOException {
            this.w = w;
            this.h = h;
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (!EGL14.eglInitialize(dpy, v, 0, v, 1)) throw new IOException("EGL");
            EGLConfig[] cf = new EGLConfig[1];
            int[] nc = new int[1];
            EGL14.eglChooseConfig(dpy, new int[]{EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE}, 0, cf, 0, 1, nc, 0);
            if (nc[0] < 1) throw new IOException("EGL config");
            ctx = EGL14.eglCreateContext(dpy, cf[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            sup = EGL14.eglCreatePbufferSurface(dpy, cf[0],
                    new int[]{EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(dpy, sup, sup, ctx)) throw new IOException("EGL contexto");
            prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, sombra(GLES20.GL_VERTEX_SHADER, VS));
            GLES20.glAttachShader(prog, sombra(GLES20.GL_FRAGMENT_SHADER, FS));
            GLES20.glLinkProgram(prog);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new IOException("GL: " + GLES20.glGetProgramInfoLog(prog));
            int[] id = new int[1];
            GLES20.glGenTextures(1, id, 0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id[0]);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            st = new SurfaceTexture(id[0]);
            hilo.start();
            st.setOnFrameAvailableListener(this, new Handler(hilo.getLooper()));
            superficie = new Surface(st);
            // glReadPixels entrega de abajo hacia arriba: se dibuja ya volteado.
            pos = buf(new float[]{-1, 1, 1, 1, -1, -1, 1, -1});
            // Esquinas de la imagen final (sup-izq, sup-der, inf-izq, inf-der) vistas en el
            // cuadro sin girar; en estas coordenadas la v crece hacia abajo antes de voltear.
            float[][] e = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};  // sentido horario desde sup-izq
            int g = ((giro % 360) + 360) % 360 / 90;
            float[] si = e[(4 - g) % 4], sd = e[(5 - g) % 4], id2 = e[(6 - g) % 4], ii = e[(7 - g) % 4];
            tex = buf(new float[]{ii[0], 1 - ii[1], id2[0], 1 - id2[1], si[0], 1 - si[1], sd[0], 1 - sd[1]});
            px = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            ultima = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }

        private static FloatBuffer buf(float[] a) {
            FloatBuffer b = ByteBuffer.allocateDirect(a.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            b.put(a).position(0);
            return b;
        }

        private static int sombra(int tipo, String s) throws IOException {
            int i = GLES20.glCreateShader(tipo);
            GLES20.glShaderSource(i, s);
            GLES20.glCompileShader(i);
            int[] ok = new int[1];
            GLES20.glGetShaderiv(i, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IOException("GL: " + GLES20.glGetShaderInfoLog(i));
            return i;
        }

        @Override
        public void onFrameAvailable(SurfaceTexture s) {
            listo.release();
        }

        void esperar() throws IOException, InterruptedException {
            if (!listo.tryAcquire(3, TimeUnit.SECONDS)) throw new IOException("El cuadro no llegó");
            st.updateTexImage();
            st.getTransformMatrix(m);
        }

        Bitmap leer() throws IOException {
            GLES20.glViewport(0, 0, w, h);
            GLES20.glUseProgram(prog);
            int p = GLES20.glGetAttribLocation(prog, "p"), t = GLES20.glGetAttribLocation(prog, "t");
            GLES20.glEnableVertexAttribArray(p);
            GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, pos);
            GLES20.glEnableVertexAttribArray(t);
            GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 0, tex);
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "m"), 1, false, m, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            px.position(0);
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px);
            int err = GLES20.glGetError();
            if (err != 0) throw new IOException("GL " + err);
            px.position(0);
            ultima.copyPixelsFromBuffer(px);
            return ultima;
        }

        void cerrar() {
            superficie.release();
            st.release();
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(dpy, sup);
            EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglReleaseThread();
            hilo.quitSafely();
        }
    }

    // ---- Vía alterna: más lenta, pero admite casi cualquier video ----

    private static void lento(Context c, Uri u, long inicioMs, long durMs, int n, int desde, int ladoMax, Destino d)
            throws IOException {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, u);
            Bitmap ultimo = null;
            for (int i = desde; i < n; i++) {
                Bitmap b = r.getScaledFrameAtTime((inicioMs + i * durMs / n) * 1000,
                        MediaMetadataRetriever.OPTION_CLOSEST, ladoMax, ladoMax);
                if (b == null) b = ultimo;
                if (b == null) throw new IOException("No se pudo leer el video");
                if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
                if (!d.cuadro(i, b)) throw new Cancelado();
                ultimo = b;
            }
        } catch (RuntimeException e) {
            throw new IOException("No se pudo leer el video", e);
        } finally {
            r.release();
        }
    }

    private Cuadros() {
    }
}
