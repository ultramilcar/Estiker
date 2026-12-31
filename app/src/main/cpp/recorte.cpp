#include <algorithm>
#include <cmath>
#include <cstring>

#include "nucleo.h"
#include "cpu.h"
#include "net.h"

namespace estiker {
namespace {

constexpr int N = 320;

struct Img {
  int w = 0, h = 0;
  std::vector<float> d;
  Img() = default;
  Img(int w_, int h_) : w(w_), h(h_) {
    const size_t n = (size_t)w_ * h_;
    d.reserve(n + 16);  // margen para lecturas vectoriales al final
    d.assign(n, 0.f);
  }
};

// Promedia al reducir e interpola al ampliar.
Img escalar(const Img& s, int w, int h) {
  Img t(w, h);
  const float ex = (float)s.w / w, ey = (float)s.h / h;
  auto eje = [](int n, int m, float e, std::vector<int>& a, std::vector<std::vector<float>>& p) {
    a.resize(n);
    p.resize(n);
    const float r = std::max(1.f, e);
    for (int i = 0; i < n; i++) {
      const float c = (i + .5f) * e - .5f;
      int i0 = (int)std::floor(c - r) + 1, i1 = (int)std::ceil(c + r) - 1;
      i0 = std::clamp(i0, 0, m - 1);
      i1 = std::clamp(i1, i0, m - 1);
      float suma = 0;
      for (int k = i0; k <= i1; k++) {
        const float v = std::max(0.f, 1 - std::abs(k - c) / r) + 1e-6f;
        p[i].push_back(v);
        suma += v;
      }
      for (auto& v : p[i]) v /= suma;
      a[i] = i0;
    }
  };
  std::vector<int> ax, ay;
  std::vector<std::vector<float>> px, py;
  eje(w, s.w, ex, ax, px);
  eje(h, s.h, ey, ay, py);
  Img m(w, s.h);
  for (int y = 0; y < s.h; y++)
    for (int x = 0; x < w; x++) {
      float v = 0;
      const float* f = &s.d[(size_t)y * s.w + ax[x]];
      for (size_t k = 0; k < px[x].size(); k++) v += f[k] * px[x][k];
      m.d[(size_t)y * w + x] = v;
    }
  for (int y = 0; y < h; y++)
    for (size_t k = 0; k < py[y].size(); k++) {
      const float* f = &m.d[(size_t)(ay[y] + k) * w];
      float* o = &t.d[(size_t)y * w];
      for (int x = 0; x < w; x++) o[x] += f[x] * py[y][k];
    }
  return t;
}

Img caja(const Img& s, int r) {
  Img a(s.w, s.h), b(s.w, s.h);
  for (int y = 0; y < s.h; y++) {
    double acc = 0;
    int n = 0;
    const float* f = &s.d[(size_t)y * s.w];
    for (int x = 0; x < std::min(r, s.w); x++) acc += f[x], n++;
    for (int x = 0; x < s.w; x++) {
      if (x + r < s.w) acc += f[x + r], n++;
      if (x - r - 1 >= 0) acc -= f[x - r - 1], n--;
      a.d[(size_t)y * s.w + x] = (float)(acc / n);
    }
  }
  std::vector<double> acc(s.w, 0);
  int n = 0;
  for (int y = 0; y < std::min(r, s.h); y++, n++)
    for (int x = 0; x < s.w; x++) acc[x] += a.d[(size_t)y * s.w + x];
  for (int y = 0; y < s.h; y++) {
    if (y + r < s.h) {
      n++;
      for (int x = 0; x < s.w; x++) acc[x] += a.d[(size_t)(y + r) * s.w + x];
    }
    if (y - r - 1 >= 0) {
      n--;
      for (int x = 0; x < s.w; x++) acc[x] -= a.d[(size_t)(y - r - 1) * s.w + x];
    }
    for (int x = 0; x < s.w; x++) b.d[(size_t)y * s.w + x] = (float)(acc[x] / n);
  }
  return b;
}

// Filtro guiado: pega el borde de la máscara al borde real de la foto.
Img guiado(const Img& g, const Img& p, int r, float eps) {
  const size_t n = g.d.size();
  Img gp(g.w, g.h), gg(g.w, g.h);
  for (size_t i = 0; i < n; i++) gp.d[i] = g.d[i] * p.d[i], gg.d[i] = g.d[i] * g.d[i];
  Img mg = caja(g, r), mp = caja(p, r), mgp = caja(gp, r), mgg = caja(gg, r);
  Img a(g.w, g.h), b(g.w, g.h);
  for (size_t i = 0; i < n; i++) {
    a.d[i] = (mgp.d[i] - mg.d[i] * mp.d[i]) / (mgg.d[i] - mg.d[i] * mg.d[i] + eps);
    b.d[i] = mp.d[i] - a.d[i] * mg.d[i];
  }
  Img ma = caja(a, r), mb = caja(b, r), o(g.w, g.h);
  for (size_t i = 0; i < n; i++) o.d[i] = std::clamp(ma.d[i] * g.d[i] + mb.d[i], 0.f, 1.f);
  return o;
}

// Quita manchas sueltas: conserva la figura mayor y las que tengan un tamaño comparable.
void quitarManchas(Img& m) {
  const Img b = escalar(m, 160, 160);
  std::vector<int> et(160 * 160, 0), pila;
  std::vector<int> area(1, 0);
  for (int i = 0; i < 160 * 160; i++) {
    if (et[i] || b.d[i] < .3f) continue;
    const int id = (int)area.size();
    area.push_back(0);
    pila.assign(1, i);
    et[i] = id;
    while (!pila.empty()) {
      const int p = pila.back();
      pila.pop_back();
      if (b.d[p] >= .5f) area[id]++;
      const int x = p % 160, y = p / 160;
      const int vx[4] = {x - 1, x + 1, x, x}, vy[4] = {y, y, y - 1, y + 1};
      for (int k = 0; k < 4; k++) {
        if (vx[k] < 0 || vy[k] < 0 || vx[k] >= 160 || vy[k] >= 160) continue;
        const int q = vy[k] * 160 + vx[k];
        if (!et[q] && b.d[q] >= .3f) et[q] = id, pila.push_back(q);
      }
    }
  }
  const int mayor = *std::max_element(area.begin(), area.end());
  if (mayor < 20) return;
  Img v(160, 160);
  for (int i = 0; i < 160 * 160; i++) v.d[i] = !et[i] || area[et[i]] >= mayor * .12f ? 1.f : 0.f;
  const Img g = escalar(v, m.w, m.h);
  for (size_t i = 0; i < m.d.size(); i++) m.d[i] *= g.d[i];
}

bool inferir(ncnn::Net& red, const Img rgb[3], int x0, int y0, int x1, int y1, Img& salida) {
  ncnn::Mat in(N, N, 3);
  const float media[3] = {.485f, .456f, .406f}, desv[3] = {.229f, .224f, .225f};
  const int w = x1 - x0, h = y1 - y0;
  for (int c = 0; c < 3; c++) {
    Img r(w, h);
    for (int y = 0; y < h; y++)
      std::memcpy(&r.d[(size_t)y * w], &rgb[c].d[(size_t)(y + y0) * rgb[c].w + x0],
                  sizeof(float) * w);
    Img e = escalar(r, N, N);
    float* d = in.channel(c);
    for (int i = 0; i < N * N; i++) d[i] = (e.d[i] - media[c]) / desv[c];
  }
  ncnn::Extractor ex = red.create_extractor();
  ncnn::Mat out;
  if (ex.input("in0", in) != 0 || ex.extract("out0", out) != 0) return false;
  if (out.w != N || out.h != N) return false;
  Img m(N, N);
  float lo = 1e9f, hi = -1e9f;
  for (int y = 0; y < N; y++) {
    const float* f = out.channel(0).row(y);
    for (int x = 0; x < N; x++) {
      if (!std::isfinite(f[x])) return false;
      m.d[(size_t)y * N + x] = f[x];
      lo = std::min(lo, f[x]);
      hi = std::max(hi, f[x]);
    }
  }
  if (hi < .15f) return false;  // no hay figura clara
  for (auto& v : m.d) v = (v - lo) / std::max(1e-6f, hi - lo);
  salida = escalar(m, w, h);
  return true;
}

}  // namespace

bool recortarFigura(const uint8_t* rgba, int w, int h, int stride, const std::string& param,
                    const std::vector<uint8_t>& pesos, std::vector<uint8_t>& mascara) {
  Img rgb[3] = {Img(w, h), Img(w, h), Img(w, h)};
  Img gris(w, h);
  for (int y = 0; y < h; y++) {
    const uint8_t* s = rgba + (size_t)y * stride;
    for (int x = 0; x < w; x++, s += 4) {
      const size_t i = (size_t)y * w + x;
      for (int c = 0; c < 3; c++) rgb[c].d[i] = s[c] / 255.f;
      gris.d[i] = .299f * rgb[0].d[i] + .587f * rgb[1].d[i] + .114f * rgb[2].d[i];
    }
  }
  ncnn::Net red;
  red.opt.num_threads =
      ncnn::get_cpu_count() <= 2 ? 1 : std::clamp(ncnn::get_big_cpu_count(), 1, 4);
  red.opt.use_vulkan_compute = false;
  red.opt.use_fp16_arithmetic = false;  // precisión completa al calcular, igual en todo teléfono
  std::vector<uint32_t> alineado((pesos.size() + 3) / 4);
  std::memcpy(alineado.data(), pesos.data(), pesos.size());
  if (red.load_param_mem(param.c_str()) != 0) return false;
  if (red.load_model((const unsigned char*)alineado.data()) <= 0) return false;

  Img m;
  if (!inferir(red, rgb, 0, 0, w, h, m)) return false;
  // Segunda mirada, de cerca, si la figura ocupa solo una parte de la foto.
  int x0 = w, y0 = h, x1 = 0, y1 = 0;
  for (int y = 0; y < h; y++)
    for (int x = 0; x < w; x++)
      if (m.d[(size_t)y * w + x] > .5f)
        x0 = std::min(x0, x), y0 = std::min(y0, y), x1 = std::max(x1, x + 1), y1 = std::max(y1, y + 1);
  if (x1 > x0 && y1 > y0) {
    const int mx = std::max(8, (x1 - x0) / 7), my = std::max(8, (y1 - y0) / 7);
    x0 = std::max(0, x0 - mx), y0 = std::max(0, y0 - my);
    x1 = std::min(w, x1 + mx), y1 = std::min(h, y1 + my);
    if ((double)(x1 - x0) * (y1 - y0) < .72 * w * h && x1 - x0 > 32 && y1 - y0 > 32) {
      Img c;
      if (inferir(red, rgb, x0, y0, x1, y1, c)) {
        Img t(w, h);
        for (int y = y0; y < y1; y++)
          for (int x = x0; x < x1; x++)
            t.d[(size_t)y * w + x] = c.d[(size_t)(y - y0) * c.w + x - x0];
        m = std::move(t);
      }
    }
  }
  quitarManchas(m);
  const int r = std::max(2, std::max(w, h) / 160);
  Img f = guiado(gris, m, r, 1e-4f);
  mascara.resize((size_t)w * h);
  for (size_t i = 0; i < f.d.size(); i++) {
    // Mezcla la máscara afinada con la original y endurece el borde.
    float v = .75f * f.d[i] + .25f * m.d[i];
    v = std::clamp((v - .22f) / .56f, 0.f, 1.f);
    mascara[i] = (uint8_t)std::lround(v * v * (3 - 2 * v) * 255);
  }
  return true;
}

}  // namespace estiker
