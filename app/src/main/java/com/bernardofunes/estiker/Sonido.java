package com.bernardofunes.estiker;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Lee cualquier audio como mono de 48 kHz y graba la voz. */
final class Sonido {
    static final int HZ = 48000;
    /** WhatsApp admite 10 segundos; se deja un pequeño margen. */
    static final int MAX_MS = 9900;

    static boolean tiene(Context c, Uri u) {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(c, u, null);
            return Cuadros.pista(ex, "audio/") >= 0;
        } catch (Exception e) {
            return false;
        } finally {
            ex.release();
        }
    }

    /** Convierte el tramo indicado a un .opus listo para WhatsApp. */
    static boolean convertir(Context c, Uri u, long inicioMs, long durMs, File destino) throws IOException {
        short[] pcm = leer(c, u, inicioMs, Math.min(durMs, MAX_MS));
        return pcm.length >= HZ / 10 && Nativo.opus(pcm, pcm.length, destino.getPath(), 256 * 1024);
    }

    static short[] leer(Context c, Uri u, long inicioMs, long durMs) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(c, u, null);
            int pista = Cuadros.pista(ex, "audio/");
            if (pista < 0) throw new IOException("Sin audio");
            ex.selectTrack(pista);
            MediaFormat f = ex.getTrackFormat(pista);
            dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            dec.configure(f, null, null, 0);
            dec.start();
            ex.seekTo(inicioMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            Mezcla m = new Mezcla(inicioMs * 1000, (int) (durMs * HZ / 1000));
            m.formato(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                    AudioFormat.ENCODING_PCM_16BIT);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean finEntrada = false, fin = false;
            long limite = System.nanoTime() + 6_000_000_000L;
            while (!fin && !m.lleno()) {
                if (Thread.interrupted()) throw new Cuadros.Cancelado();
                if (!finEntrada) {
                    int in = dec.dequeueInputBuffer(4000);
                    if (in >= 0) {
                        int t = ex.readSampleData(dec.getInputBuffer(in), 0);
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
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat o = dec.getOutputFormat();
                    m.formato(o.getInteger(MediaFormat.KEY_SAMPLE_RATE), o.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                            o.containsKey(MediaFormat.KEY_PCM_ENCODING) ? o.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                    : AudioFormat.ENCODING_PCM_16BIT);
                }
                if (out < 0) {
                    if (System.nanoTime() > limite) throw new IOException("El audio no responde");
                    continue;
                }
                limite = System.nanoTime() + 6_000_000_000L;
                if (info.size > 0) {
                    ByteBuffer b = dec.getOutputBuffer(out);
                    b.position(info.offset).limit(info.offset + info.size);
                    m.poner(b.slice().order(ByteOrder.nativeOrder()), info.presentationTimeUs);
                }
                fin = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                dec.releaseOutputBuffer(out, false);
            }
            return m.resultado();
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("No se pudo leer el audio", e);
        } finally {
            if (dec != null) dec.release();
            ex.release();
        }
    }

    /** Une canales y lleva la frecuencia a 48 kHz, sin perder la continuidad entre bloques. */
    private static final class Mezcla {
        private final long iniUs;
        private final short[] sal;
        private int n, hz, canales, tipo;
        private double fase;
        private float previa;
        private boolean hayPrevia;

        Mezcla(long iniUs, int cap) {
            this.iniUs = iniUs;
            sal = new short[cap];
        }

        void formato(int hz, int canales, int tipo) {
            this.hz = hz;
            this.canales = Math.max(1, canales);
            this.tipo = tipo;
        }

        boolean lleno() {
            return n >= sal.length;
        }

        void poner(ByteBuffer b, long ptsUs) {
            int bytes = tipo == AudioFormat.ENCODING_PCM_FLOAT ? 4 : tipo == AudioFormat.ENCODING_PCM_8BIT ? 1 : 2;
            int cuadros = b.remaining() / (bytes * canales);
            int i = 0;
            if (ptsUs < iniUs && !hayPrevia) i = (int) Math.min(cuadros, (iniUs - ptsUs) * hz / 1_000_000);
            double paso = hz / (double) HZ;
            for (; i < cuadros && !lleno(); i++) {
                float s = 0;
                for (int k = 0; k < canales; k++) {
                    int p = (i * canales + k) * bytes;
                    s += bytes == 4 ? b.getFloat(p) * 32767f : bytes == 1 ? ((b.get(p) & 255) - 128) * 256f : b.getShort(p);
                }
                s /= canales;
                if (!hayPrevia) {
                    previa = s;
                    hayPrevia = true;
                }
                while (fase <= 1 && !lleno()) {
                    float v = (float) (previa + (s - previa) * fase);
                    sal[n++] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
                    fase += paso;
                }
                fase -= 1;
                previa = s;
            }
        }

        short[] resultado() {
            return Arrays.copyOf(sal, n);
        }
    }

    // ---- Voz ----

    static final class Grabadora {
        interface Aviso {
            void nivel(int ms, float volumen);

            void fin(File wav, int ms);
        }

        private volatile boolean activa;

        @SuppressLint("MissingPermission")
        void empezar(File destino, Aviso a) {
            activa = true;
            new Thread(() -> {
                short[] pcm = new short[MAX_MS * (HZ / 1000)];
                int n = 0;
                AudioRecord r = null;
                try {
                    int min = AudioRecord.getMinBufferSize(HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    r = new AudioRecord(MediaRecorder.AudioSource.MIC, HZ, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, HZ / 5));
                    if (r.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Micrófono ocupado");
                    r.startRecording();
                    while (activa && n < pcm.length) {
                        int l = r.read(pcm, n, Math.min(HZ / 25, pcm.length - n));
                        if (l <= 0) break;
                        double s = 0;
                        for (int i = n; i < n + l; i++) s += pcm[i] * (double) pcm[i];
                        n += l;
                        int ms = n / (HZ / 1000);
                        float v = (float) Math.min(1, Math.sqrt(s / l) / 6000);
                        App.UI.post(() -> a.nivel(ms, v));
                    }
                    r.stop();
                    wav(destino, pcm, n);
                    int ms = n / (HZ / 1000);
                    App.UI.post(() -> a.fin(ms < 300 ? null : destino, ms));
                } catch (Exception e) {
                    android.util.Log.w("Estiker", "Grabación", e);
                    App.UI.post(() -> a.fin(null, 0));
                } finally {
                    activa = false;
                    if (r != null) r.release();
                }
            }, "voz").start();
        }

        boolean grabando() {
            return activa;
        }

        void parar() {
            activa = false;
        }
    }

    private static void wav(File f, short[] pcm, int n) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + n * 2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1)
                .putShort((short) 1).putInt(HZ).putInt(HZ * 2).putShort((short) 2).putShort((short) 16)
                .put("data".getBytes()).putInt(n * 2);
        for (int i = 0; i < n; i++) b.putShort(pcm[i]);
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(b.array());
        }
    }

    private Sonido() {
    }
}
