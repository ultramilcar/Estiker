# Estiker

Aplicación de Android para crear paquetes de stickers de WhatsApp con imágenes y con videos con sonido.

- **Descarga:** [última versión](https://github.com/ultramilcar/Estiker/releases/latest) (Android 9 o posterior).
- Los stickers quedan solo en el teléfono. La app usa internet únicamente para buscar actualizaciones aquí.

## Reglas fijas

| | |
|---|---|
| Lienzo | Cuadrado, 512 x 512 |
| Paquetes | Hasta 10, cada uno solo de imágenes o solo de animados |
| Stickers por paquete | De 3 a 30 |
| Animados | Hasta 10 segundos y 500 KB, con sonido opcional |
| Fondo de las imágenes | Original, transparente o uno de seis grises |

## Publicar una versión

Se cambia `version.properties` (`codigo` siempre sube) y se envía a `main`. GitHub construye, firma con el
secreto `FIRMA` y publica; la app encuentra la versión nueva con el botón **Actualizar**. El secreto `FIRMA`
no debe cambiar nunca: de él sale la firma que permite instalar una versión encima de otra.

## Partes

- `app/src/main/java`: interfaz, paquetes y conexión con WhatsApp.
- `app/src/main/cpp`: núcleo nativo (WebP, Opus y recorte de la figura).
- `construir.sh`: construcción con el SDK de Android, sin Gradle.

## Componentes de terceros

[libwebp](https://github.com/webmproject/libwebp) (BSD), [Opus](https://github.com/xiph/opus) (BSD),
[ncnn](https://github.com/Tencent/ncnn) (BSD), modelo [U²-Netp](https://github.com/xuebinqin/U-2-Net) (Apache 2.0) y
las letras Manrope, Jost, Anton, Bangers y Pacifico (SIL OFL) y Permanent Marker (Apache 2.0).

Estiker es un proyecto independiente, sin relación con WhatsApp ni con Meta.
