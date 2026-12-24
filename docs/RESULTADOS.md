# MuZicBit PS4 — Etapa 2: resultados, errores y limitaciones

Fecha: 2026-12-23. Entorno: contenedor Linux sandbox sin PS4 ni emulador PS4.

## 1. Toolchain

Clonado `OpenOrbis/OpenOrbis-PS4-Toolchain` via git (commit de la rama default al 2026-12-23).

**Hallazgo critico, confirmado por prueba real, no supuesto:**
El repositorio git del OpenOrbis-PS4-Toolchain **no contiene**:
- Headers de libc/libc++ (`sstream`, `stdio.h`, `stdint.h`, etc. — cero archivos). Solo trae headers especificos de PS4 (`include/orbis/*`), EGL/GLES, freetype y stb.
- `lib/*.a` (stubs de `libkernel`, `libScePad`, `libSceAudioOut`, etc.) — `lib/` solo contiene un `README.md` placeholder.
- `lib/crt1.o` (arranque del ejecutable).
- Binarios de `bin/linux/` (`PkgTool.Core`, `create-fself`, `create-gp4`) — carpeta vacia, solo `.gitkeep`.

Esto coincide exactamente con la advertencia del propio `README.md` del proyecto:
> "Use the release zip or an installer, or you'll have to build the libraries and binaries yourself."

**Intento de descarga del release oficial (zip/instalador):** bloqueado. El acceso de red de este entorno pasa por una lista blanca que permite `git clone` sobre `github.com` (protocolo git) pero rechaza con 403 las descargas de `github.com/.../releases/...` (assets binarios) y la API de GitHub. No se pudo traer el release.

**Consecuencia:** en este entorno, ni siquiera el *compilado a objeto* (`.c`/`.cpp` → `.o`) de un programa trivial es posible, porque faltan los headers estandar de C/C++. Se intento compilar `main.cpp` contra el `isysroot` del toolchain:

```
clang++ --target=x86_64-pc-freebsd12-elf -fPIC -funwind-tables -c \
  -isysroot $OO_PS4_TOOLCHAIN -isystem $OO_PS4_TOOLCHAIN/include \
  -isystem $OO_PS4_TOOLCHAIN/include/c++/v1 -o build/.../main.o src/main.cpp
```

Resultado real:
```
src/main.cpp:5:10: fatal error: 'sstream' file not found
    5 | #include <sstream>
1 error generated.
```

No se intento falsear este resultado ni generar un `.o`, `.elf`, `eboot.bin` o `.pkg` sin que el paso anterior funcionara de verdad. Ningun PKG fue "compilado y probado" — ninguno existe.

## 2. Que SI se hizo y es verificable

- `clang` 18.1.3 y `ld.lld` 18 estan instalados en el sandbox y funcionan (verificado con `--version`).
- Se escribio codigo fuente real contra la **API documentada y confirmada en los samples oficiales** del toolchain (no inventada):
  - `src/main.cpp`, `src/common/log.h` — basado en `samples/hello_world`.
  - `src/input/controller.h/.cpp` — basado en `samples/input/input/controller.cpp`, usando `orbis/Pad.h` (`scePadInit`, `scePadOpen`, `scePadReadState`, struct `OrbisPadData` con `leftStick`, `rightStick`, `analogButtons`, confirmados leyendo `include/orbis/_types/pad.h`).
  - `src/audio_wav_test.cpp` — basado en `samples/audio-wav/audio-wav/main.cpp`, usando `orbis/AudioOut.h` (`sceAudioOutInit`, `sceAudioOutOpen` con `ORBIS_AUDIO_OUT_PORT_TYPE_MAIN` y `ORBIS_AUDIO_OUT_PARAM_FORMAT_S16_STEREO`, `sceAudioOutOutput`, `sceAudioOutClose`, todos confirmados en `include/orbis/AudioOut.h`).
  - `src/dr_wav.h` copiado tal cual del sample oficial (decoder WAV de dominio publico/MIT-0, usado por Sony/homebrew community, no third-party dudoso).
- `Makefile` del proyecto, calcado del patron real usado en `samples/hello_world/Makefile`, `samples/input/Makefile` y `samples/audio-wav/Makefile` (mismos flags `--target=x86_64-pc-freebsd12-elf`, mismo `link.x`, mismas llamadas a `PkgTool.Core`/`create-fself`/`create-gp4`), adaptado a dos targets independientes (`main`, `audio_test`) como pide la tarea.
- El `Makefile` incluye un target `check-toolchain` que verifica la presencia de `crt1.o` **antes** de intentar compilar, y falla con un mensaje explicito si el toolchain no esta instalado completo — para que este mismo problema no pase desapercibido en otra maquina.

## 3. Lo que falta para validar esto de verdad (pasos reales, no narrativa)

1. Obtener el **release oficial** del OpenOrbis-PS4-Toolchain (zip o instalador) desde una maquina con acceso normal a GitHub (no este sandbox), que trae los headers libc/libc++, `lib/*.a`, `crt1.o` y los binarios `PkgTool.Core`/`create-fself`/`create-gp4`.
2. Con eso: `export OO_PS4_TOOLCHAIN=/ruta/al/toolchain` y correr `make main audio_test` en este mismo proyecto — el codigo fuente y el Makefile ya estan listos para ese paso.
3. Generar `eboot.bin` + `.pkg` con `make pkg_main`.
4. Probar en PS4 jailbreak real con Mira/HEN, o reportar si no hay hardware disponible — **no existe un emulador PS4 capaz de correr PKG homebrew**, asi que la unica validacion real de ejecucion es en consola fisica jailbreak.

## 4. Limitaciones ya documentadas de la API (no nuevas, confirmadas leyendo los headers reales)

- `include/orbis/Pad.h`: de ~50 funciones `scePad*` listadas, la mayoria (gyro, touchpad extendido, deteccion de dispositivo, vibracion avanzada) aparecen como `void scePadX()` sin tipo de retorno ni parametros — es decir, **prototipos sin reversar, no funcionales**. Solo ~17 funciones tienen firma completa (`scePadInit`, `scePadOpen`, `scePadRead`, `scePadReadState`, `scePadSetVibration`, `scePadSetLightBar`, etc.) y son las que uso en `controller.cpp`.
- El struct `OrbisPadData` SI incluye campos para `orientation`, `acceleration`, `angularVelocity` y datos de touch — pero que el campo exista en el struct no confirma que el driver homebrew los rellene correctamente; **no verificado en hardware**, no debe afirmarse como soportado hasta probarlo.
- `sceAudioOutOpen` en el sample oficial solo se usa con 48000 Hz / S16 estereo. No hay confirmacion de otros sample rates u otros formatos (`ORBIS_AUDIO_OUT_PARAM_FORMAT_*` tiene mas constantes en el header, pero ninguna probada en los samples oficiales).

## 5. Revision estatica (sin toolchain completo, sin ejecutar nada)

Hecha linea por linea contra los headers reales del repo (`include/orbis/*`) y contra los samples oficiales (`samples/hello_world`, `samples/input`, `samples/audio-wav`). Nada de esto se compilo de extremo a extremo (no se puede, ver seccion 1); es revision de texto + headers.

**Verificado (coincide exactamente con headers/samples oficiales):**
- `scePadInit`, `scePadOpen`, `scePadReadState`, struct `OrbisPadData` (`buttons`, `leftStick.x/.y`, `rightStick.x/.y`) — confirmado contra `include/orbis/Pad.h` y `include/orbis/_types/pad.h`.
- `sceUserServiceInitialize`, `sceUserServiceGetInitialUser`, struct `OrbisUserServiceInitializeParams{ uint32_t priority }`, constante `ORBIS_KERNEL_PRIO_FIFO_LOWEST` — confirmado contra `include/orbis/UserService.h` y `include/orbis/_types/user.h`.
- `sceAudioOutInit`, `sceAudioOutOpen(userId, ORBIS_AUDIO_OUT_PORT_TYPE_MAIN, 0, 256, 48000, ORBIS_AUDIO_OUT_PARAM_FORMAT_S16_STEREO)`, `sceAudioOutOutput`, `sceAudioOutClose` — firma y enums confirmados contra `include/orbis/AudioOut.h` e `include/orbis/_types/audio_out.h`.
- `drwav_init_file(drwav*, const char*, const drwav_allocation_callbacks*)` — firma real confirmada en `dr_wav.h` linea 2502; llamarla con `NULL` en el 3er parametro es valido.
- `drwav_read_pcm_frames_s16`, `drwav_uninit` — firmas confirmadas (devuelven `drwav_uint64` y `drwav_result` respectivamente; el codigo ignora esos valores de retorno, lo cual compila pero no detecta decodificacion parcial — ver pendientes).
- `create-fself ... --paid 0x3800000000000011` — valor copiado tal cual de `samples/hello_world/Makefile` y `samples/input/Makefile`, no inventado.
- `sceKernelUsleep(uint32_t)` — confirmado en `include/orbis/libkernel.h` linea 437.

**Corregido en esta revision:**
- `Makefile`: `sce_sys/param.sfo` no dependia de `Makefile`, asi que un cambio de VERSION/TITLE_ID no regeneraba el SFO. Corregido (`sce_sys/param.sfo: Makefile`).
- `Makefile`: el target `pkg_main` no incluye `sce_sys/about/right.sprx`, que el sample oficial SI empaqueta en su `.gp4`. Ese archivo no existe en el repo git (solo `.gitkeep`), lo entrega el release del toolchain. Se dejo un comentario explicito en el Makefile; no se puede confirmar si el PKG es valido sin ese archivo porque no hay forma de generar un PKG real en este entorno.

**Pendiente de verificar (no son errores conocidos, son huecos de cobertura):**
- `wav.channels` es `drwav_uint16` y se imprime con `%u` en `printf` — valido por promocion de enteros en C/C++ varargs, pero no probado con `-Wformat` del compilador real de PS4 (clang del toolchain podria advertir distinto que clang de Linux).
- No se verifico si `scePadOpen(userID, 0, 0, NULL)` acepta `NULL` como cuarto parametro en runtime real (en los samples oficiales se usa igual, pero sin confirmar en hardware).
- Los campos `orientation`, `acceleration`, `angularVelocity`, `touch` de `OrbisPadData` existen en el struct pero no se usan ni se documentan como funcionales (ver seccion 4).
- No hay manejo de error si `scePadReadState` devuelve codigo de error negativo dentro de `Controller::CheckButtonsPressed` (se ignora el valor de retorno) — a corregir antes de produccion, no bloqueante para esta etapa de validacion basica.
- `drwav_read_pcm_frames_s16`/`drwav_uninit`: valores de retorno ignorados (ver arriba) — mismo tipo de pendiente, no bloqueante para esta etapa.

## 6. Reglas respetadas

- Proyecto Android original (`MuZicBit-Zephyr-main/`) no tocado, solo leido.
- `muzicbit_ps4/` es directorio independiente, sin mezclar codigo.
- No se avanzo a UI, decoders MP3/FLAC/AAC/Opus, red Wi-Fi, ni nada mas alla de lo pedido en esta etapa.
- No se declara ningun PKG "funcional" ni "probado en PS4" — porque no se compilo ni se corrio en ningun hardware/emulador.
