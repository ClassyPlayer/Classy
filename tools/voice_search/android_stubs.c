// Stand-ins for liblog in a static program (the NDK has no static liblog): print to stderr.
#include <stdarg.h>
#include <stdio.h>

int __android_log_vprint(int prio, const char *tag, const char *fmt, va_list ap) {
  (void)prio;
  fprintf(stderr, "[%s] ", tag ? tag : "");
  int n = vfprintf(stderr, fmt, ap);
  fputc('\n', stderr);
  return n;
}

int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
  va_list ap;
  va_start(ap, fmt);
  int n = __android_log_vprint(prio, tag, fmt, ap);
  va_end(ap);
  return n;
}

int __android_log_write(int prio, const char *tag, const char *text) {
  (void)prio;
  return fprintf(stderr, "[%s] %s\n", tag ? tag : "", text ? text : "");
}

void __android_log_assert(const char *cond, const char *tag, const char *fmt, ...) {
  (void)fmt;
  fprintf(stderr, "[%s] assert %s\n", tag ? tag : "", cond ? cond : "");
  __builtin_trap();
}

// libandroid has no static version either; sherpa-onnx links it but uses nothing from it in this program.
int classy_asr_android_stub = 0;
