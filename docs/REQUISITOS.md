# Requisitos para continuar el desarrollo de MuZicBit PS4

Esto es lo que necesitas instalar en tu PC para retomar el proyecto desde donde quedo aqui. No se ha verificado ninguno de estos pasos en una maquina real por mi parte (sin acceso a tu PC); son los requisitos documentados por el propio OpenOrbis-PS4-Toolchain y por las herramientas que usa.

## 1. OpenOrbis PS4 Toolchain (release completo, no el repo git solo)

Descargar el **release zip o instalador** (no clonar solo el repositorio git, que carece de headers libc/libc++, `crt1.o`, stubs de libreria y binarios de empaquetado — confirmado en `docs/RESULTADOS.md`, seccion 1):

https://github.com/OpenOrbis/OpenOrbis-PS4-Toolchain/releases

Despues de instalarlo, define la variable de entorno (Linux/macOS, agregar a `~/.bashrc`/`~/.zshrc`):
```bash
export OO_PS4_TOOLCHAIN=/ruta/donde/instalaste/el/toolchain
```
En Windows: variable de entorno de sistema `OO_PS4_TOOLCHAIN`, o usar el instalador que la configura automaticamente.

## 2. Compilador: Clang + LLD (LLVM)

Debian/Ubuntu:
```bash
sudo apt update
sudo apt install clang lld
```
Arch:
```bash
sudo pacman -S clang lld
```
macOS (usar LLVM de Homebrew, no el Apple Clang del sistema, segun advierte el propio README del toolchain):
```bash
brew install llvm
```
Windows: binarios precompilados de https://releases.llvm.org/download.html

## 3. .NET Core 3.0 Runtime

Requerido porque `PkgTool.Core` (la herramienta que genera el `.pkg`, `.sfo`, `.gp4`) es una aplicacion .NET:
https://dotnet.microsoft.com/en-us/download/dotnet/thank-you/runtime-3.0.3-windows-x64-installer

(Esta URL es la que referencia el propio README del toolchain; verifica si hay una version mas reciente del runtime 3.0.x disponible al momento de instalar.)

## 4. make / build tools basicos

Debian/Ubuntu:
```bash
sudo apt install make build-essential
```
macOS: Xcode Command Line Tools (`xcode-select --install`).
Windows: usar los proyectos `.sln`/`.vcxproj` incluidos en el toolchain con Visual Studio, en vez de `make`.

## 5. git (para clonar/actualizar este proyecto y el toolchain)

Ya lo tienes si pudiste clonar el repositorio de MuZicBit original.

## 6. Hardware para pruebas reales de ejecucion

**No sustituible por software**: para probar que el PKG realmente corre, necesitas:
- Una PS4 fisica con **jailbreak activo** (HEN via Mira Project u otro exploit equivalente vigente para tu version de firmware). Verifica en el momento cual firmware tiene jailbreak publico actualmente — el rango historico 1.05–9.00 que documenta la comunidad no garantiza que tu firmware especifico tenga un exploit disponible hoy.
- Forma de transferir el `.pkg` a la consola (USB o un instalador de paquetes homebrew compatible con tu entorno Mira/HEN).

**No existe un emulador PS4 capaz de ejecutar PKG homebrew** al momento de esta investigacion (diciembre 2026) — a diferencia de otras consolas con emuladores maduros (RPCS3 para PS3, por ejemplo). Si esto cambia, hay que re-verificarlo antes de asumirlo.

## 7. Opcional, para seguir las etapas futuras del plan (NO necesario todavia)

Cuando se llegue a las etapas de decodificacion de audio (MP3/FLAC/AAC/Opus) y UI (SDL2), vas a necesitar ademas:
- Codigo fuente de `libmpg123`, `libFLAC`, `libopus` y una alternativa AAC con licencia compatible (ver riesgo documentado en la auditoria: `fdk-aac` tiene licencia restrictiva) para compilar contra el sysroot musl-ps4 del toolchain.
- `SDL-PS4` (puerto de SDL2 listado en el toolchain) si se opta por esa via de renderizado en vez de la API grafica cruda (`libSceGnm`/Gnmx).

No instales esto todavia — la tarea actual es solo validar hello-world + pad + audio WAV.
