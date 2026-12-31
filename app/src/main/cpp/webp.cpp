#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <memory>

#include "nucleo.h"
#include "webp/encode.h"
#include "webp/mux.h"

namespace estiker {
namespace {

void despremultiplicar(const uint8_t* src, int stride, int w, int h, uint8_t* dst) {
  for (int y = 0; y < h; y++) {
    const uint8_t* s = src + (size_t)y * stride;
    uint8_t* d = dst + (size_t)y * w * 4;
    for (int x = 0; x < w; x++, s += 4, d += 4) {
      const int a = s[3];
      if (a == 255) {
        std::memcpy(d, s, 4);
      } else if (a == 0) {
        std::memset(d, 0, 4);
      } else {
        for (int c = 0; c < 3; c++) d[c] = (uint8_t)std::min(255, (s[c] * 255 + a / 2) / a);
        d[3] = (uint8_t)a;
      }
    }
  }
}

bool codificar(const uint8_t* rgba, int w, int h, float q, std::vector<uint8_t>& out) {
  WebPConfig cfg;
  if (!WebPConfigPreset(&cfg, WEBP_PRESET_PICTURE, q)) return false;
  cfg.method = 4;
  cfg.alpha_quality = q >= 60 ? 100 : 80;
  cfg.use_sharp_yuv = q >= 60;
  cfg.thread_level = 1;
  WebPPicture pic;
  if (!WebPPictureInit(&pic)) return false;
  pic.width = w;
  pic.height = h;
  pic.use_argb = 1;
  if (!WebPPictureImportRGBA(&pic, rgba, w * 4)) return false;
  WebPMemoryWriter wr;
  WebPMemoryWriterInit(&wr);
  pic.writer = WebPMemoryWrite;
  pic.custom_ptr = &wr;
  const bool ok = WebPEncode(&cfg, &pic);
  if (ok) out.assign(wr.mem, wr.mem + wr.size);
  WebPPictureFree(&pic);
  WebPMemoryWriterClear(&wr);
  return ok;
}

// Desenfoque de caja separable, suave, para que los videos con mucho grano compriman mejor.
void suavizar(uint8_t* px, int w, int h, int radio, std::vector<uint8_t>& tmp) {
  if (radio <= 0) return;
  tmp.resize((size_t)w * h * 4);
  const int n = 2 * radio + 1;
  for (int y = 0; y < h; y++) {
    const uint8_t* s = px + (size_t)y * w * 4;
    uint8_t* d = tmp.data() + (size_t)y * w * 4;
    for (int c = 0; c < 4; c++) {
      int suma = 0;
      for (int i = -radio; i <= radio; i++) suma += s[std::clamp(i, 0, w - 1) * 4 + c];
      for (int x = 0; x < w; x++) {
        d[x * 4 + c] = (uint8_t)((suma + n / 2) / n);
        suma += s[std::min(x + radio + 1, w - 1) * 4 + c] - s[std::max(x - radio, 0) * 4 + c];
      }
    }
  }
  std::vector<int> col((size_t)w * 4, 0);
  auto fila = [&](int y) { return tmp.data() + (size_t)std::clamp(y, 0, h - 1) * w * 4; };
  for (int i = -radio; i <= radio; i++) {
    const uint8_t* f = fila(i);
    for (int x = 0; x < w * 4; x++) col[x] += f[x];
  }
  for (int y = 0; y < h; y++) {
    uint8_t* d = px + (size_t)y * w * 4;
    const uint8_t* entra = fila(y + radio + 1);
    const uint8_t* sale = fila(y - radio);
    for (int x = 0; x < w * 4; x++) {
      d[x] = (uint8_t)((col[x] + n / 2) / n);
      col[x] += entra[x] - sale[x];
    }
  }
}

// Las zonas casi quietas entre un cuadro y otro se dejan idénticas, para no gastar bytes en ellas.
void aquietar(const uint8_t* previo, uint8_t* actual, int w, int h, int umbral) {
  if (umbral <= 0) return;
  constexpr int B = 8;
  for (int by = 0; by < h; by += B) {
    for (int bx = 0; bx < w; bx += B) {
      const int ex = std::min(bx + B, w), ey = std::min(by + B, h);
      int total = 0, maximo = 0;
      for (int y = by; y < ey; y++) {
        const uint8_t* p = previo + ((size_t)y * w + bx) * 4;
        const uint8_t* a = actual + ((size_t)y * w + bx) * 4;
        for (int i = 0; i < (ex - bx) * 4; i++) {
          const int d = std::abs(p[i] - a[i]);
          total += d;
          maximo = std::max(maximo, d);
        }
      }
      const int n = (ex - bx) * (ey - by) * 4;
      if (maximo <= umbral * 4 && total <= umbral * n) {
        for (int y = by; y < ey; y++) {
          std::memcpy(actual + ((size_t)y * w + bx) * 4, previo + ((size_t)y * w + bx) * 4,
                      (size_t)(ex - bx) * 4);
        }
      }
    }
  }
}

struct Ajuste {
  float q;
  int radio;
  int umbral;
};

// De mejor a peor. La búsqueda elige el primero que cabe.
const Ajuste kEscala[] = {
    {82, 0, 1}, {74, 0, 1}, {66, 0, 2}, {58, 0, 2}, {50, 0, 3}, {42, 0, 3}, {34, 0, 4},
    {27, 0, 4}, {22, 1, 5}, {16, 1, 5}, {11, 1, 6}, {7, 1, 7},  {4, 2, 7},  {1, 2, 8},
    {0, 3, 9},
};
constexpr int kNEscala = (int)(sizeof(kEscala) / sizeof(kEscala[0]));

struct Cierre {
  void operator()(FILE* f) const {
    if (f) fclose(f);
  }
};

class Codificador {
 public:
  Codificador(FILE* f, int w, int h, int n, int dur) : f_(f), w_(w), h_(h), n_(n), dur_(dur) {
    crudo_.resize((size_t)w * h * 4);
    act_.resize(crudo_.size());
    prev_.resize(crudo_.size());
  }

  // Codifica los cuadros [desde, hasta) tomando uno de cada `paso`.
  bool pasada(const Ajuste& a, int paso, int desde, int hasta, size_t maxBytes,
              const Progreso& prog, std::vector<uint8_t>* out, size_t* bytes, bool* cancelado) {
    WebPAnimEncoderOptions op;
    WebPAnimEncoderOptionsInit(&op);
    op.anim_params.loop_count = 0;
    op.anim_params.bgcolor = 0;
    op.kmin = 1000000 - 1;  // sin cuadros clave extra: pesan mucho
    op.kmax = 1000000;
    std::unique_ptr<WebPAnimEncoder, decltype(&WebPAnimEncoderDelete)> enc(
        WebPAnimEncoderNew(w_, h_, &op), WebPAnimEncoderDelete);
    if (!enc) return false;
    WebPConfig cfg;
    if (!WebPConfigPreset(&cfg, WEBP_PRESET_PICTURE, a.q)) return false;
    cfg.method = 3;
    cfg.alpha_quality = a.q >= 50 ? 95 : 60;
    cfg.thread_level = 1;
    bool primero = true;
    for (int i = desde; i < hasta; i += paso) {
      if (!leer(i)) return false;
      suavizar(crudo_.data(), w_, h_, a.radio, tmp_);
      if (!primero) aquietar(prev_.data(), crudo_.data(), w_, h_, a.umbral);
      primero = false;
      std::swap(prev_, crudo_);
      despremultiplicar(prev_.data(), w_ * 4, w_, h_, act_.data());
      WebPPicture pic;
      if (!WebPPictureInit(&pic)) return false;
      pic.width = w_;
      pic.height = h_;
      pic.use_argb = 1;
      bool ok = WebPPictureImportRGBA(&pic, act_.data(), w_ * 4) &&
                WebPAnimEncoderAdd(enc.get(), &pic, tiempo(i - desde), &cfg);
      WebPPictureFree(&pic);
      if (!ok) return false;
      if (prog && !prog((i - desde) * 100 / std::max(1, hasta - desde))) {
        *cancelado = true;
        return false;
      }
    }
    const int fin = hasta >= n_ && desde == 0 ? dur_ : tiempo(hasta - desde);
    if (!WebPAnimEncoderAdd(enc.get(), nullptr, fin, nullptr)) return false;
    WebPData d;
    WebPDataInit(&d);
    if (!WebPAnimEncoderAssemble(enc.get(), &d)) return false;
    *bytes = d.size;
    if (out && d.size <= maxBytes) out->assign(d.bytes, d.bytes + d.size);
    WebPDataClear(&d);
    return true;
  }

  bool latido = false;

 private:
  int tiempo(int i) const { return (int)((int64_t)i * dur_ / n_); }
  bool leer(int i) {
    if (fseeko(f_, (off_t)i * (off_t)crudo_.size(), SEEK_SET) != 0) return false;
    if (fread(crudo_.data(), 1, crudo_.size(), f_) != crudo_.size()) return false;
    if (latido && i >= n_ / 2) marcar();
    return true;
  }
  // Cambio mínimo (2 x 2 puntos, en el centro) para que un video inmóvil siga siendo animado.
  void marcar() {
    for (int y = h_ / 2; y < h_ / 2 + 2; y++)
      for (int x = w_ / 2; x < w_ / 2 + 2; x++) {
        uint8_t* p = crudo_.data() + ((size_t)y * w_ + x) * 4;
        const int d = p[1] > 127 ? -28 : 28;
        for (int c = 0; c < 3; c++) p[c] = (uint8_t)std::clamp(p[c] + d, 0, 255);
        p[3] = 255;
      }
  }
  FILE* f_;
  int w_, h_, n_, dur_;
  std::vector<uint8_t> crudo_, act_, prev_, tmp_;
};

int contarCuadros(const std::vector<uint8_t>& v) {
  int n = 0;
  size_t i = 12;
  while (i + 8 <= v.size()) {
    const uint32_t t = v[i + 4] | v[i + 5] << 8 | v[i + 6] << 16 | (uint32_t)v[i + 7] << 24;
    if (!std::memcmp(&v[i], "ANMF", 4)) n++;
    i += 8 + (size_t)t + (t & 1);
  }
  return n;
}

}  // namespace

bool codificarFijo(const uint8_t* rgba, int w, int h, int stride, size_t maxBytes,
                   std::vector<uint8_t>& salida) {
  std::vector<uint8_t> px((size_t)w * h * 4);
  despremultiplicar(rgba, stride, w, h, px.data());
  for (float q : {92.f, 86.f, 80.f, 72.f, 64.f, 55.f, 45.f, 35.f, 25.f, 15.f, 5.f, 0.f}) {
    std::vector<uint8_t> v;
    if (!codificar(px.data(), w, h, q, v)) return false;
    if (v.size() <= maxBytes) {
      salida.swap(v);
      return true;
    }
  }
  return false;
}

bool codificarAnimado(const std::string& ruta, int w, int h, int n, int dur, size_t maxBytes,
                      const Progreso& progreso, std::vector<uint8_t>& salida,
                      std::string& detalle) {
  if (n < 2 || dur < 100) return false;
  std::unique_ptr<FILE, Cierre> f(fopen(ruta.c_str(), "rb"));
  if (!f) return false;
  Codificador cod(f.get(), w, h, n, dur);
  bool cancelado = false;

  // 1) Muestra corta en tres puntos del clip para estimar el peso de cada ajuste.
  const int pasoMax = std::max(1, std::min(2, n / 8));
  const int largo = std::min(n, std::max(4, n / 12));
  auto estimar = [&](const Ajuste& a, int paso) -> double {
    double total = 0, cuadros = 0;
    for (int k = 0; k < 3; k++) {
      int desde = (n - largo) * k / 2;
      size_t b1 = 0, b2 = 0;
      // Primer cuadro aparte: pesa más y solo existe una vez en el resultado final.
      if (!cod.pasada(a, 1, desde, desde + 1, 0, nullptr, nullptr, &b1, &cancelado)) return -1;
      if (!cod.pasada(a, paso, desde, desde + largo, 0, nullptr, nullptr, &b2, &cancelado))
        return -1;
      total += (double)b2 - (double)b1;
      cuadros += (largo + paso - 1) / paso - 1;
      if (n <= 12) break;
    }
    size_t uno = 0;
    if (!cod.pasada(a, 1, 0, 1, 0, nullptr, nullptr, &uno, &cancelado)) return -1;
    const double totCuadros = (n + paso - 1) / paso;
    return uno + (cuadros > 0 ? total / cuadros : 0) * (totCuadros - 1);
  };

  int paso = 1, lo = 0, hi = kNEscala - 1;
  auto buscar = [&](int p) {
    lo = 0;
    hi = kNEscala - 1;
    while (lo < hi) {
      const int m = (lo + hi) / 2;
      const double e = estimar(kEscala[m], p);
      if (e < 0) return false;
      if (e <= maxBytes * 0.95) hi = m;
      else lo = m + 1;
    }
    return true;
  };
  if (progreso && !progreso(1)) return false;
  if (!buscar(1)) return false;
  // Con mucho movimiento se ve mejor la mitad de cuadros con más nitidez.
  if (lo >= 9 && pasoMax >= 2) {
    paso = 2;
    if (!buscar(2)) return false;
  }
  if (progreso && !progreso(15)) return false;

  // 2) Codificación completa; si se pasa, baja un escalón y repite.
  int base = 15;
  for (int i = lo; i < kNEscala; i++) {
    size_t bytes = 0;
    const int desde = base, ancho = (100 - base) * 7 / 10;
    auto p = [&](int v) { return !progreso || progreso(desde + ancho * v / 100); };
    if (!cod.pasada(kEscala[i], paso, 0, n, maxBytes, p, &salida, &bytes, &cancelado))
      return false;
    if (bytes <= maxBytes && contarCuadros(salida) < 2) {
      // WhatsApp rechaza el paquete entero si un sticker animado tiene un solo cuadro.
      if (cod.latido) return false;
      cod.latido = true;
      i = std::max(-1, std::min(i, 3) - 1);
      continue;
    }
    if (bytes <= maxBytes) {
      char b[96];
      snprintf(b, sizeof b, "calidad=%d suavizado=%d paso=%d bytes=%zu", (int)kEscala[i].q,
               kEscala[i].radio, paso, bytes);
      detalle = b;
      if (progreso) progreso(100);
      return true;
    }
    base += ancho;
    // Si quedó muy por encima, salta varios escalones de una vez.
    if (bytes > maxBytes * 1.6) i += 2;
    else if (bytes > maxBytes * 1.25) i += 1;
    if (i >= kNEscala - 1 && paso < 4) {
      paso *= 2;
      i = kNEscala - 4;
    }
  }
  return false;
}

}  // namespace estiker
