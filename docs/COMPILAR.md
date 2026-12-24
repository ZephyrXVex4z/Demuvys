# Compilar MuZicBit PS4

## Dependencias

- Linux, macOS o Windows (este Makefile cubre Linux/macOS; en Windows usar MSVC/los .vcxproj equivalentes).
- `clang`/`clang++` y `ld.lld` (LLVM). En Debian/Ubuntu: `sudo apt install clang lld`.
- **OpenOrbis PS4 Toolchain, version release (zip o instalador oficial)**, no el repositorio git solo:
  https://github.com/OpenOrbis/OpenOrbis-PS4-Toolchain/releases
  El repo git por si solo NO trae headers de libc/libc++, `crt1.o`, stubs de libreria ni los binarios de empaquetado (`PkgTool.Core`, `create-fself`, `create-gp4`). Ver `docs/RESULTADOS.md` para la prueba que confirma esto.
- .NET Core 3.0 Runtime (requerido por `PkgTool.Core`, que es una herramienta .NET).

## Variables de entorno

```bash
export OO_PS4_TOOLCHAIN=/ruta/a/tu/instalacion/openorbis
```

## Compilar

```bash
make check-toolchain   # valida que el toolchain este completo antes de nada
make main              # compila src/main.cpp + src/input/controller.cpp -> eboot.bin
make audio_test        # compila src/audio_wav_test.cpp (ejecutable independiente) -> eboot_audio.bin
make pkg_main           # genera el PKG del target principal (requiere 'make main' primero)
```

`make all` corre `main` y `audio_test` (no genera PKG de ambos automaticamente; usar `pkg_main` para el principal).

## Assets de prueba

`audio_test` espera un archivo WAV en `/app0/assets/audio/test_tone.wav` dentro del PKG (ruta montada por el sistema homebrew para el contenido del paquete). Colocar un WAV de prueba PCM 16-bit en `assets/audio/test_tone.wav` antes de empaquetar.

## Instalacion en PS4 Homebrew

1. Copiar el `.pkg` generado a una memoria USB o servirlo por red segun el instalador homebrew en uso (p.ej. un package installer compatible con Mira/HEN).
2. Instalar desde el menu de homebrew de la consola jailbreak.
3. Ejecutar y revisar el log de salida (via herramienta de debug del homebrew, p.ej. sobre socket TCP si el proyecto lo agrega — no incluido en esta etapa).

No se ha podido completar ni verificar estos pasos en este entorno por falta de PS4 fisica/jailbreak y por no poder descargar el release del toolchain (ver docs/RESULTADOS.md, seccion 1).
