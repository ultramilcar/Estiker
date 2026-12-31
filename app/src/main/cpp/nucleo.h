// Núcleo nativo de Estiker: WebP fijo y animado, Opus en Ogg y recorte de la figura.
#pragma once
#include <cstddef>
#include <cstdint>
#include <functional>
#include <string>
#include <vector>

namespace estiker {

using Progreso = std::function<bool(int /*0..100*/)>;  // devuelve false para cancelar

// Entrada RGBA con alfa premultiplicado (como los Bitmap de Android).
bool codificarFijo(const uint8_t* rgba, int w, int h, int stride, size_t maxBytes,
                   std::vector<uint8_t>& salida);

// Lee nCuadros cuadros RGBA premultiplicados, consecutivos, del archivo rutaCuadros.
// Ajusta calidad, suavizado y cuadros por segundo hasta caber en maxBytes.
bool codificarAnimado(const std::string& rutaCuadros, int w, int h, int nCuadros, int duracionMs,
                      size_t maxBytes, const Progreso& progreso, std::vector<uint8_t>& salida,
                      std::string& detalle);

// PCM mono de 48 kHz -> archivo Ogg Opus. Normaliza el volumen.
bool codificarOpus(std::vector<int16_t>& pcm, const std::string& ruta, size_t maxBytes);

// Máscara de la figura principal (0..255), del mismo tamaño que la imagen.
bool recortarFigura(const uint8_t* rgba, int w, int h, int stride, const std::string& param,
                    const std::vector<uint8_t>& pesos, std::vector<uint8_t>& mascara);

}  // namespace estiker
