// Prueba de escritorio del núcleo (no forma parte de la app).
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iterator>
#include "nucleo.h"
using namespace estiker;
static std::vector<uint8_t> leer(const char* p) {
  std::ifstream f(p, std::ios::binary);
  return {std::istreambuf_iterator<char>(f), {}};
}
static void guardar(const char* p, const std::vector<uint8_t>& v) {
  std::ofstream(p, std::ios::binary).write((const char*)v.data(), (std::streamsize)v.size());
}
int main(int c, char** a) {
  auto t0 = std::chrono::steady_clock::now();
  bool ok = false;
  std::string op = a[1];
  if (op == "anim") {  // anim cuadros.rgba n durMs salida
    std::vector<uint8_t> o;
    std::string d;
    ok = codificarAnimado(a[2], 512, 512, atoi(a[3]), atoi(a[4]), 500 * 1024, nullptr, o, d);
    if (ok) guardar(a[5], o);
    printf("%s ", d.c_str());
  } else if (op == "fijo") {  // fijo px.rgba salida
    auto v = leer(a[2]);
    std::vector<uint8_t> o;
    ok = codificarFijo(v.data(), 512, 512, 2048, 100 * 1024, o);
    guardar(a[3], o);
    printf("bytes=%zu ", o.size());
  } else if (op == "opus") {  // opus pcm.s16 salida
    auto v = leer(a[2]);
    std::vector<int16_t> p(v.size() / 2);
    memcpy(p.data(), v.data(), p.size() * 2);
    ok = codificarOpus(p, a[3], 256 * 1024);
  } else if (op == "recorte") {  // recorte px.rgba w h param bin salida
    auto v = leer(a[2]);
    auto pr = leer(a[5]);
    std::vector<uint8_t> m;
    ok = recortarFigura(v.data(), atoi(a[3]), atoi(a[4]), atoi(a[3]) * 4,
                        std::string(pr.begin(), pr.end()), leer(a[6]), m);
    guardar(a[7], m);
  }
  double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
  printf("%s ok=%d %.1fs\n", op.c_str(), ok, s);
  return !ok;
}
