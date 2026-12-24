// MuZicBit PS4 - prueba independiente de salida de audio WAV.
// Adaptado de samples/audio-wav/audio-wav/main.cpp (OpenOrbis-PS4-Toolchain).
// Compila a un ejecutable PS4 SEPARADO de main.cpp (ver docs/COMPILAR.md, target audio_test).
// Objetivo: validar sceAudioOutInit/Open/Output + decodificacion WAV via dr_wav, de forma aislada
// del resto de la app, antes de integrar al reproductor completo.

#include <stdio.h>
#include <stdlib.h>
#include <stddef.h>
#include <unistd.h>

#include <orbis/libkernel.h>
#include <orbis/AudioOut.h>
#include <orbis/UserService.h>

#define DR_WAV_IMPLEMENTATION
#include "dr_wav.h"

// Formato fijado por la prueba: 16-bit, estereo, 48000 Hz.
// No se ha confirmado en hardware real si otros sample rates o profundidades
// de bits son aceptados por sceAudioOutOpen en entorno homebrew.

int32_t audio = 0;

int main()
{
    int rc;
    OrbisUserServiceUserId userId = ORBIS_USER_SERVICE_USER_ID_SYSTEM;

    sceUserServiceInitialize(NULL);

    rc = sceAudioOutInit();
    if (rc != 0)
    {
        printf("[ERROR] sceAudioOutInit fallo, rc=%d\n", rc);
        return rc;
    }

    audio = sceAudioOutOpen(userId, ORBIS_AUDIO_OUT_PORT_TYPE_MAIN, 0, 256, 48000,
                             ORBIS_AUDIO_OUT_PARAM_FORMAT_S16_STEREO);
    if (audio <= 0)
    {
        printf("[ERROR] sceAudioOutOpen fallo, handle=%d\n", audio);
        return audio;
    }

    drwav wav;
    const char *path = "/app0/assets/audio/test_tone.wav";

    if (!drwav_init_file(&wav, path, NULL))
    {
        printf("[ERROR] No se pudo decodificar %s\n", path);
        return -1;
    }

    printf("[OK] WAV decodificado: %u canales, %u Hz, %llu frames\n",
           wav.channels, wav.sampleRate, (unsigned long long)wav.totalPCMFrameCount);

    size_t sampleCount = (size_t)wav.totalPCMFrameCount * wav.channels;
    drwav_int16 *pSampleData = (drwav_int16 *)malloc(sampleCount * sizeof(int16_t));

    if (!pSampleData)
    {
        printf("[ERROR] malloc fallo para %zu samples\n", sampleCount);
        drwav_uninit(&wav);
        return -1;
    }

    drwav_read_pcm_frames_s16(&wav, wav.totalPCMFrameCount, pSampleData);

    // Buffer de salida fijo en 256 frames estereo (igual que el sample de referencia).
    const int32_t framesPerBuffer = 256;
    const int32_t samplesPerBuffer = framesPerBuffer * 2;

    int32_t sOffs = 0;
    int loops = 0;
    const int maxLoops = 200; // prueba acotada, no bucle infinito: termina sola

    while (loops < maxLoops)
    {
        drwav_int16 *pSample = &pSampleData[sOffs];

        if (sceAudioOutOutput(audio, pSample) < 0)
        {
            printf("[ERROR] sceAudioOutOutput fallo en offset %d\n", sOffs);
            break;
        }

        sOffs += samplesPerBuffer;
        if ((size_t)sOffs >= sampleCount)
        {
            sOffs = 0;
            loops++;
        }
    }

    printf("[OK] Prueba de audio WAV finalizada (%d vueltas de buffer).\n", loops);

    free(pSampleData);
    drwav_uninit(&wav);
    sceAudioOutClose(audio);

    return 0;
}
