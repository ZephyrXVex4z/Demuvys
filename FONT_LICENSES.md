# Licencias de Fuentes Tipográficas en MuZicBit

MuZicBit integra únicamente tipografías con licencias compatibles con distribución propietaria y redistribución en la aplicación. Asimismo, permite al usuario importar fuentes locales desde su dispositivo o descargar opcionalmente fuentes desde Fontsource / jsDelivr en formato TTF.

## 1. Fuente predeterminada del sistema

- **Fuente del sistema (`FontFamily.Default`)**: utiliza la fuente sans-serif configurada por Android (generalmente Roboto o la tipografía OEM del dispositivo). No incluye archivos adicionales en el APK.

## 2. Fuentes incluidas en el APK (`app/src/main/res/font/`)

| Familia tipográfica | Archivo | Categoría | Licencia | Referencia |
|---|---|---|---|---|
| **Roboto Flex** | `roboto_flex.ttf` | Sans-serif (Variable) | Apache License 2.0 | https://www.apache.org/licenses/LICENSE-2.0 |
| **Inter** | `inter.ttf` | Sans-serif (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Plus Jakarta Sans** | `plus_jakarta_sans.ttf` | Sans-serif (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Space Grotesk** | `space_grotesk.ttf` | Display / Geométrica | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Poppins** | `poppins.ttf` | Sans-serif | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Nunito** | `nunito.ttf` | Sans-serif (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Playfair Display** | `playfair_display.ttf` | Serif / Editorial (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Lora** | `lora.ttf` | Serif (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **JetBrains Mono** | `jetbrains_mono.ttf` | Monoespaciada (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |
| **Fira Code** | `fira_code.ttf` | Monoespaciada (Variable) | SIL Open Font License 1.1 | https://openfontlicense.org/ |

## 3. Descargas opcionales desde Fontsource (solo si el usuario activa la búsqueda online)

- Catálogo: `https://api.fontsource.org/v1/fonts`
- Descarga de fuentes TTF offline: `https://cdn.jsdelivr.net/fontsource/fonts/`
- Cada fuente del catálogo muestra su licencia declarada (habitualmente **SIL OFL 1.1** o **Apache-2.0**) antes de descargarla y en su ficha de detalles una vez instalada offline en `filesDir/fonts/downloaded/`.
