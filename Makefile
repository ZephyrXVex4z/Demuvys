# MuZicBit PS4 - Makefile basado en el patron real de samples/*/Makefile del
# OpenOrbis-PS4-Toolchain (hello_world, input, audio-wav). No inventado.
#
# Requiere: variable de entorno OO_PS4_TOOLCHAIN apuntando a una instalacion
# COMPLETA del toolchain (release zip/instalador oficial, no solo el repo git),
# ya que $(OO_PS4_TOOLCHAIN)/lib/*.a, crt1.o y bin/<os>/{PkgTool.Core,create-fself,
# create-gp4} son generados/distribuidos solo en esa release. Ver docs/RESULTADOS.md.

TITLE       := MuZicBit PS4
VERSION     := 0.0.1
TITLE_ID    := MZCB00001
CONTENT_ID  := IV0000-MZCB00001_00-MUZICBITPS4000000

TOOLCHAIN   := $(OO_PS4_TOOLCHAIN)
SRCDIR      := src
INTDIR      := build/x64/Debug

ASSETS      := $(wildcard assets/**/*)

UNAME_S     := $(shell uname -s)
ifeq ($(UNAME_S),Linux)
	CC  := clang
	CCX := clang++
	LD  := ld.lld
	CDIR := linux
endif
ifeq ($(UNAME_S),Darwin)
	CC  := /usr/local/opt/llvm/bin/clang
	CCX := /usr/local/opt/llvm/bin/clang++
	LD  := /usr/local/opt/llvm/bin/ld.lld
	CDIR := macos
endif

CFLAGS      := --target=x86_64-pc-freebsd12-elf -fPIC -funwind-tables -c -isysroot $(TOOLCHAIN) -isystem $(TOOLCHAIN)/include
CXXFLAGS    := $(CFLAGS) -isystem $(TOOLCHAIN)/include/c++/v1

# --- Target 1: app principal (main.cpp + input/controller.cpp) ---
MAIN_LIBS   := -lc -lkernel -lc++ -lScePad -lSceUserService
MAIN_SRCS   := $(SRCDIR)/main.cpp $(SRCDIR)/input/controller.cpp
MAIN_OBJS   := $(INTDIR)/main.o $(INTDIR)/input_controller.o
MAIN_LDFLAGS:= -m elf_x86_64 -pie --script $(TOOLCHAIN)/link.x --eh-frame-hdr -L$(TOOLCHAIN)/lib $(MAIN_LIBS) $(TOOLCHAIN)/lib/crt1.o

# --- Target 2: prueba independiente de audio WAV ---
AUDIO_LIBS  := -lc -lkernel -lc++ -lSceAudioOut -lSceUserService
AUDIO_SRCS  := $(SRCDIR)/audio_wav_test.cpp
AUDIO_OBJS  := $(INTDIR)/audio_wav_test.o
AUDIO_LDFLAGS := -m elf_x86_64 -pie --script $(TOOLCHAIN)/link.x --eh-frame-hdr -L$(TOOLCHAIN)/lib $(AUDIO_LIBS) $(TOOLCHAIN)/lib/crt1.o

_unused := $(shell mkdir -p $(INTDIR))

.PHONY: all main audio_test pkg_main pkg_audio clean check-toolchain

all: check-toolchain main audio_test

check-toolchain:
	@if [ -z "$(TOOLCHAIN)" ]; then \
		echo "[ERROR] OO_PS4_TOOLCHAIN no esta definida. Ver docs/COMPILAR.md"; exit 1; \
	fi
	@if [ ! -f "$(TOOLCHAIN)/lib/crt1.o" ]; then \
		echo "[ERROR] $(TOOLCHAIN)/lib/crt1.o no existe."; \
		echo "        El repositorio git de OpenOrbis NO incluye los stubs de libreria ni crt1.o."; \
		echo "        Se requiere el release zip/instalador oficial del toolchain. Ver docs/RESULTADOS.md."; \
		exit 1; \
	fi

# ---- Compilacion ----

main: check-toolchain $(MAIN_OBJS)
	$(LD) $(MAIN_OBJS) -o $(INTDIR)/muzicbit_ps4.elf $(MAIN_LDFLAGS)
	$(TOOLCHAIN)/bin/$(CDIR)/create-fself -in=$(INTDIR)/muzicbit_ps4.elf -out=$(INTDIR)/muzicbit_ps4.oelf --eboot "eboot.bin" --paid 0x3800000000000011

audio_test: check-toolchain $(AUDIO_OBJS)
	$(LD) $(AUDIO_OBJS) -o $(INTDIR)/audio_wav_test.elf $(AUDIO_LDFLAGS)
	$(TOOLCHAIN)/bin/$(CDIR)/create-fself -in=$(INTDIR)/audio_wav_test.elf -out=$(INTDIR)/audio_wav_test.oelf --eboot "eboot_audio.bin" --paid 0x3800000000000011

$(INTDIR)/main.o: $(SRCDIR)/main.cpp
	$(CCX) $(CXXFLAGS) -o $@ $<

$(INTDIR)/input_controller.o: $(SRCDIR)/input/controller.cpp
	$(CCX) $(CXXFLAGS) -o $@ $<

$(INTDIR)/audio_wav_test.o: $(SRCDIR)/audio_wav_test.cpp
	$(CCX) $(CXXFLAGS) -o $@ $<

# ---- Empaquetado PKG (requiere eboot.bin generado arriba) ----

# NOTA: el sample oficial hello_world/input tambien incluye sce_sys/about/right.sprx
# (o right.prx) en el .gp4. Ese archivo NO esta en el repo git (solo .gitkeep en
# sce_sys/about/); lo provee el release/instalador del toolchain junto a los demas
# binarios. Si tu instalacion lo trae, agregalo a la lista de --files abajo:
#   sce_sys/about/right.sprx
# Sin verificar en una instalacion real si el PKG se genera o se instala sin el.
pkg_main: main sce_sys/param.sfo sce_sys/icon0.png
	$(TOOLCHAIN)/bin/$(CDIR)/create-gp4 -out pkg_main.gp4 --content-id=$(CONTENT_ID) --files "eboot.bin sce_sys/param.sfo sce_sys/icon0.png $(ASSETS)"
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core pkg_build pkg_main.gp4 .

sce_sys/param.sfo: Makefile
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_new $@
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ APP_TYPE --type Integer --maxsize 4 --value 1
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ APP_VER --type Utf8 --maxsize 8 --value '$(VERSION)'
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ ATTRIBUTE --type Integer --maxsize 4 --value 0
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ CATEGORY --type Utf8 --maxsize 4 --value 'gd'
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ CONTENT_ID --type Utf8 --maxsize 48 --value '$(CONTENT_ID)'
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ DOWNLOAD_DATA_SIZE --type Integer --maxsize 4 --value 0
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ SYSTEM_VER --type Integer --maxsize 4 --value 0
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ TITLE --type Utf8 --maxsize 128 --value '$(TITLE)'
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ TITLE_ID --type Utf8 --maxsize 12 --value '$(TITLE_ID)'
	$(TOOLCHAIN)/bin/$(CDIR)/PkgTool.Core sfo_setentry $@ VERSION --type Utf8 --maxsize 8 --value '$(VERSION)'

clean:
	rm -rf build eboot.bin eboot_audio.bin pkg_main.gp4 *.pkg sce_sys/param.sfo
