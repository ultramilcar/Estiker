#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>

#include "nucleo.h"
#include "opus.h"

namespace estiker {
namespace {

constexpr int kHz = 48000;
constexpr int kCuadro = 960;  // 20 ms

uint32_t gTabla[256];
void iniciarCrc() {
  for (uint32_t i = 0; i < 256; i++) {
    uint32_t r = i << 24;
    for (int k = 0; k < 8; k++) r = (r & 0x80000000u) ? (r << 1) ^ 0x04c11db7u : r << 1;
    gTabla[i] = r;
  }
}

class Ogg {
 public:
  explicit Ogg(uint32_t serie) : serie_(serie) { iniciarCrc(); }
  void paquete(const uint8_t* d, size_t n) {
    size_t r = n;
    while (r >= 255) {
      seg_.push_back(255);
      r -= 255;
    }
    seg_.push_back((uint8_t)r);
    datos_.insert(datos_.end(), d, d + n);
  }
  size_t segmentos() const { return seg_.size(); }
  void pagina(int64_t granulo, uint8_t banderas) {
    std::vector<uint8_t> p;
    p.insert(p.end(), {'O', 'g', 'g', 'S', 0, banderas});
    le(p, (uint64_t)granulo, 8);
    le(p, serie_, 4);
    le(p, num_++, 4);
    le(p, 0, 4);
    p.push_back((uint8_t)seg_.size());
    p.insert(p.end(), seg_.begin(), seg_.end());
    p.insert(p.end(), datos_.begin(), datos_.end());
    uint32_t crc = 0;
    for (uint8_t b : p) crc = (crc << 8) ^ gTabla[(crc >> 24) ^ b];
    for (int i = 0; i < 4; i++) p[22 + i] = (uint8_t)(crc >> (8 * i));
    out.insert(out.end(), p.begin(), p.end());
    seg_.clear();
    datos_.clear();
  }
  static void le(std::vector<uint8_t>& v, uint64_t x, int n) {
    for (int i = 0; i < n; i++) v.push_back((uint8_t)(x >> (8 * i)));
  }
  std::vector<uint8_t> out;

 private:
  uint32_t serie_, num_ = 0;
  std::vector<uint8_t> seg_, datos_;
};

// Lleva el volumen a un nivel parejo sin saturar.
void normalizar(std::vector<int16_t>& pcm) {
  if (pcm.empty()) return;
  constexpr int V = kHz / 10;
  std::vector<double> rms;
  int pico = 1;
  for (size_t i = 0; i < pcm.size(); i += V) {
    const size_t e = std::min(pcm.size(), i + V);
    double s = 0;
    for (size_t j = i; j < e; j++) {
      s += (double)pcm[j] * pcm[j];
      pico = std::max(pico, std::abs((int)pcm[j]));
    }
    rms.push_back(std::sqrt(s / (e - i)));
  }
  std::sort(rms.begin(), rms.end());
  const double fuerte = rms[std::min(rms.size() - 1, rms.size() * 9 / 10)];
  if (fuerte < 30) return;  // prácticamente silencio: no amplificar ruido
  const double g = std::clamp(5200.0 / fuerte, 0.2, 8.0);
  const double techo = 30000.0;
  for (auto& s : pcm) {
    double x = s * g;
    const double a = std::abs(x);
    if (a > 22000) {  // codo suave
      const double y = 22000 + (techo - 22000) * std::tanh((a - 22000) / (techo - 22000));
      x = x < 0 ? -y : y;
    }
    s = (int16_t)std::lround(x);
  }
  const size_t f = std::min<size_t>(pcm.size() / 2, kHz / 200);  // 5 ms contra chasquidos
  for (size_t i = 0; i < f; i++) {
    pcm[i] = (int16_t)(pcm[i] * (double)i / f);
    pcm[pcm.size() - 1 - i] = (int16_t)(pcm[pcm.size() - 1 - i] * (double)i / f);
  }
}

}  // namespace

bool codificarOpus(std::vector<int16_t>& pcm, const std::string& ruta, size_t maxBytes) {
  if (pcm.size() < (size_t)kCuadro) return false;
  normalizar(pcm);
  int err = 0;
  OpusEncoder* enc = opus_encoder_create(kHz, 1, OPUS_APPLICATION_AUDIO, &err);
  if (err != OPUS_OK || !enc) return false;
  opus_encoder_ctl(enc, OPUS_SET_BITRATE(40000));
  opus_encoder_ctl(enc, OPUS_SET_COMPLEXITY(8));
  opus_int32 salto = 0;
  opus_encoder_ctl(enc, OPUS_GET_LOOKAHEAD(&salto));

  Ogg ogg(0x45535449u);
  std::vector<uint8_t> h;
  const char* id = "OpusHead";
  h.insert(h.end(), id, id + 8);
  h.push_back(1);
  h.push_back(1);
  Ogg::le(h, (uint64_t)salto, 2);
  Ogg::le(h, kHz, 4);
  Ogg::le(h, 0, 2);
  h.push_back(0);
  ogg.paquete(h.data(), h.size());
  ogg.pagina(0, 2);
  h.clear();
  const char* tag = "OpusTags";
  h.insert(h.end(), tag, tag + 8);
  const char* marca = "Estiker";
  Ogg::le(h, strlen(marca), 4);
  h.insert(h.end(), marca, marca + strlen(marca));
  Ogg::le(h, 0, 4);
  ogg.paquete(h.data(), h.size());
  ogg.pagina(0, 0);

  const int64_t total = (int64_t)pcm.size() + salto;
  const int64_t cuadros = (total + kCuadro - 1) / kCuadro;
  std::vector<int16_t> b(kCuadro);
  uint8_t pkt[1500];
  bool ok = true;
  int enPagina = 0;
  for (int64_t i = 0; i < cuadros; i++) {
    std::fill(b.begin(), b.end(), 0);
    const int64_t ini = i * kCuadro;
    if (ini < (int64_t)pcm.size()) {
      const size_t n = (size_t)std::min<int64_t>(kCuadro, (int64_t)pcm.size() - ini);
      std::copy(pcm.begin() + ini, pcm.begin() + ini + n, b.begin());
    }
    const int n = opus_encode(enc, b.data(), kCuadro, pkt, sizeof pkt);
    if (n <= 0) {
      ok = false;
      break;
    }
    ogg.paquete(pkt, (size_t)n);
    enPagina++;
    const bool ultimo = i == cuadros - 1;
    if (ultimo || enPagina == 25 || ogg.segmentos() > 240) {
      ogg.pagina(ultimo ? total : (i + 1) * kCuadro, ultimo ? 4 : 0);
      enPagina = 0;
    }
  }
  opus_encoder_destroy(enc);
  if (!ok || ogg.out.size() > maxBytes) return false;
  FILE* f = fopen(ruta.c_str(), "wb");
  if (!f) return false;
  ok = fwrite(ogg.out.data(), 1, ogg.out.size(), f) == ogg.out.size();
  return fclose(f) == 0 && ok;
}

}  // namespace estiker
