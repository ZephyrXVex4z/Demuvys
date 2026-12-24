// MuZicBit PS4 — Etapa 2: esqueleto Hello World.
// Basado en samples/hello_world y samples/input de OpenOrbis-PS4-Toolchain.
// NO depende del proyecto Android original (MuZicBit-Zephyr-main). Repositorio separado.

#include <sstream>
#include <iostream>
#include <cstdio>

#include <orbis/libkernel.h>

#include "common/log.h"
#include "input/controller.h"

std::stringstream debugLogStream;

int main(void)
{
    setvbuf(stdout, NULL, _IONBF, 0);

    DEBUGLOG << "MuZicBit PS4 - arrancando (etapa 2: hello world + pad)";

    Controller pad;
    if (!pad.Init(-1))
    {
        DEBUGLOG << "[ERROR] No se pudo inicializar el DualShock 4. Continuando sin input.";
    }
    else
    {
        DEBUGLOG << "DualShock 4 inicializado correctamente.";
    }

    bool running = true;
    while (running)
    {
        if (pad.IsInitialized())
        {
            if (pad.XPressed())
            {
                DEBUGLOG << "Boton X presionado.";
            }
            if (pad.TrianglePressed())
            {
                DEBUGLOG << "Boton Triangulo presionado. Saliendo.";
                running = false;
            }
        }

        sceKernelUsleep(16 * 1000); // ~60Hz poll
    }

    DEBUGLOG << "MuZicBit PS4 - fin del programa.";
    return 0;
}
