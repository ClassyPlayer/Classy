# The sources of libflacJNI for libFLAC 1.4.3. Replaces flac_sources.mk of ExoPlayer 2.13.3's
# FLAC extension, which lists the files of libFLAC 1.3.2 (1.4 dropped lpc_intrin_sse.c and added
# a few files). The x86 and NEON intrinsics files compile to nothing with FLAC__NO_ASM; the Ogg
# files are left out (FLAC__HAS_OGG=0).
FLAC_SOURCES = \
  flac_jni.cc \
  flac_parser.cc \
  $(filter-out flac/src/libFLAC/ogg_%,$(subst $(LOCAL_PATH)/,,$(wildcard $(LOCAL_PATH)/flac/src/libFLAC/*.c)))
