#include <android/bitmap.h>
#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <cstring>

#include "nucleo.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "Estiker", __VA_ARGS__)

namespace {

struct Pixeles {
  JNIEnv* e;
  jobject b;
  AndroidBitmapInfo i{};
  uint8_t* p = nullptr;
  Pixeles(JNIEnv* env, jobject bmp) : e(env), b(bmp) {
    if (AndroidBitmap_getInfo(e, b, &i) != 0 || i.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return;
    void* v = nullptr;
    if (AndroidBitmap_lockPixels(e, b, &v) == 0) p = (uint8_t*)v;
  }
  ~Pixeles() {
    if (p) AndroidBitmap_unlockPixels(e, b);
  }
};

std::string texto(JNIEnv* e, jstring s) {
  const char* c = e->GetStringUTFChars(s, nullptr);
  std::string r = c ? c : "";
  if (c) e->ReleaseStringUTFChars(s, c);
  return r;
}

jbyteArray bytes(JNIEnv* e, const std::vector<uint8_t>& v) {
  jbyteArray a = e->NewByteArray((jsize)v.size());
  if (a) e->SetByteArrayRegion(a, 0, (jsize)v.size(), (const jbyte*)v.data());
  return a;
}

}  // namespace

#define FN(ret, n) extern "C" JNIEXPORT ret JNICALL Java_com_bernardofunes_estiker_Nativo_##n

FN(jbyteArray, fijo)(JNIEnv* e, jclass, jobject bmp, jint maxBytes) {
  std::vector<uint8_t> o;
  {
    Pixeles x(e, bmp);
    if (!x.p) return nullptr;
    if (!estiker::codificarFijo(x.p, (int)x.i.width, (int)x.i.height, (int)x.i.stride,
                                (size_t)maxBytes, o))
      return nullptr;
  }
  return bytes(e, o);
}

FN(jbyteArray, animado)(JNIEnv* e, jclass, jstring ruta, jint lado, jint n, jint durMs,
                        jint maxBytes, jobject prog) {
  jmethodID m = nullptr;
  if (prog) m = e->GetMethodID(e->GetObjectClass(prog), "avance", "(I)Z");
  int ultimo = -1;
  auto p = [&](int v) -> bool {
    if (!m) return true;
    if (v < ultimo) v = ultimo;
    ultimo = v;
    const jboolean sigue = e->CallBooleanMethod(prog, m, (jint)v);
    return !e->ExceptionCheck() && sigue;
  };
  std::vector<uint8_t> o;
  std::string d;
  if (!estiker::codificarAnimado(texto(e, ruta), lado, lado, n, durMs, (size_t)maxBytes, p, o, d))
    return nullptr;
  LOG("animado: %s", d.c_str());
  return bytes(e, o);
}

FN(jboolean, opus)(JNIEnv* e, jclass, jshortArray pcm, jint n, jstring ruta, jint maxBytes) {
  std::vector<int16_t> v((size_t)n);
  e->GetShortArrayRegion(pcm, 0, n, v.data());
  if (e->ExceptionCheck()) return JNI_FALSE;
  return estiker::codificarOpus(v, texto(e, ruta), (size_t)maxBytes);
}

// Deja en `destino` la figura de `origen` sobre transparente. Devuelve {x0,y0,x1,y1} o null.
FN(jintArray, recortar)(JNIEnv* e, jclass, jobject origen, jobject destino, jstring param,
                        jbyteArray pesos) {
  std::vector<uint8_t> w((size_t)e->GetArrayLength(pesos));
  e->GetByteArrayRegion(pesos, 0, (jsize)w.size(), (jbyte*)w.data());
  jint r[4];
  {
    Pixeles s(e, origen), d(e, destino);
    if (!s.p || !d.p || s.i.width != d.i.width || s.i.height != d.i.height) return nullptr;
    const int an = (int)s.i.width, al = (int)s.i.height;
    std::vector<uint8_t> m;
    if (!estiker::recortarFigura(s.p, an, al, (int)s.i.stride, texto(e, param), w, m))
      return nullptr;
    int x0 = an, y0 = al, x1 = 0, y1 = 0;
    for (int y = 0; y < al; y++) {
      const uint8_t* a = s.p + (size_t)y * s.i.stride;
      uint8_t* b = d.p + (size_t)y * d.i.stride;
      for (int x = 0; x < an; x++, a += 4, b += 4) {
        const int k = m[(size_t)y * an + x];
        for (int c = 0; c < 4; c++) b[c] = (uint8_t)((a[c] * k + 127) / 255);
        if (k > 100) {
          x0 = std::min(x0, x), x1 = std::max(x1, x + 1);
          y0 = std::min(y0, y), y1 = std::max(y1, y + 1);
        }
      }
    }
    if (x1 <= x0 || y1 <= y0) return nullptr;
    r[0] = x0, r[1] = y0, r[2] = x1, r[3] = y1;
  }
  jintArray a = e->NewIntArray(4);
  if (a) e->SetIntArrayRegion(a, 0, 4, r);
  return a;
}
