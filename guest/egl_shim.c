/*
 * pxdroid: sits in front of Android 7.1's software GL driver, inside the guest.
 *
 * Google's libGLES_android.so only knows OpenGL ES 1. WebView refuses to start
 * without an ES 2 context, although it can draw pages with the processor. This
 * library passes everything through and hands out an empty ES 2 context, on
 * which every GL call does nothing.
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>

#define EXPORT __attribute__((visibility("default")))
typedef void *(*Proc)(const char *);
typedef unsigned E;
enum { EGL_RENDERABLE_TYPE = 0x3040, EGL_SURFACE_TYPE = 0x3033, EGL_NONE = 0x3038, EGL_CLIENT_VERSION = 0x3098,
       EGL_WIDTH = 0x3057, EGL_HEIGHT = 0x3056, EGL_CONFORMANT = 0x3042, EGL_SUCCESS = 0x3000, EGL_VERSION = 0x3054,
       EGL_CLIENT_APIS = 0x308D, EGL_CONFIG_ID = 0x3028, EGL_DRAW = 0x3059 };

static void *lib, *self;
static Proc real_proc;
static pthread_key_t key;                     /* the thread's empty context */
static pthread_once_t once = PTHREAD_ONCE_INIT;
static struct Obj { int magic, w, h; } ctxs[256], bufs[256];
static int nctx, nbuf;
static int plain;                             /* SurfaceFlinger draws the screen: it must not get the empty context */

static void init(void) {
    char b[128] = {0};
    int f = open("/proc/self/cmdline", O_RDONLY);
    if (f >= 0) { if (read(f, b, sizeof b - 1) > 0) plain = strstr(b, "surfaceflinger") || strstr(b, "bootanim") || strstr(b, "system_server"); close(f); }
    pthread_key_create(&key, 0);
    /* the real driver lies next to this file (Android 8 and 9) or in /pxegl */
    Dl_info me;
    char p[256];
    const char *e;
    if (dladdr((void *)init, &me) && me.dli_fname && (e = strrchr(me.dli_fname, '/')) && e - me.dli_fname < 200) {
        memcpy(p, me.dli_fname, e - me.dli_fname + 1);
        strcpy(p + (e - me.dli_fname) + 1, "orig.so");
        lib = dlopen(p, RTLD_NOW | RTLD_LOCAL);
        self = dlopen(me.dli_fname, RTLD_NOW | RTLD_NOLOAD);
    }
    if (!lib) lib = dlopen("/pxegl/orig.so", RTLD_NOW | RTLD_LOCAL);
    if (lib) real_proc = (Proc)dlsym(lib, "eglGetProcAddress");
}
static void *real(const char *n) {
    pthread_once(&once, init);
    void *p = lib ? dlsym(lib, n) : 0;
    return p ? p : real_proc ? real_proc(n) : 0;
}
#define REAL(ret, name, ...) static ret (*r)(__VA_ARGS__); if (!r) r = real(name)
static int is(struct Obj *a, const void *p) { return (struct Obj *)p >= a && (struct Obj *)p < a + 256; }
static struct Obj *cur(void) { pthread_once(&once, init); return pthread_getspecific(key); }

EXPORT void *eglCreateContext(void *d, void *c, void *share, const int *a) {
    cur();
    for (const int *p = a; !plain && p && *p != EGL_NONE; p += 2)
        if (*p == EGL_CLIENT_VERSION && p[1] >= 2) {
            if (p[1] > 2) return 0;
            return &ctxs[__sync_fetch_and_add(&nctx, 1) & 255];
        }
    REAL(void *, "eglCreateContext", void *, void *, void *, const int *);
    return r(d, c, is(ctxs, share) ? 0 : share, a);
}
EXPORT E eglDestroyContext(void *d, void *c) {
    if (is(ctxs, c)) return 1;
    REAL(E, "eglDestroyContext", void *, void *);
    return r(d, c);
}
/* The old driver has no config that says ES 2: ask without that condition. */
EXPORT E eglChooseConfig(void *d, const int *a, void **out, int size, int *n) {
    REAL(E, "eglChooseConfig", void *, const int *, void **, int, int *);
    int b[64], k = 0, es2 = 0;
    if (plain) return r(d, a, out, size, n);
    for (const int *p = a; p && *p != EGL_NONE && k < 60; p += 2) {
        if ((*p == EGL_RENDERABLE_TYPE || *p == EGL_CONFORMANT) && (p[1] & ~1)) {
            if (p[1] & 0x40) { *n = 0; return 1; }      /* ES 3: really not there */
            es2 = 1;
            continue;
        }
        b[k++] = p[0];
        b[k++] = p[1];
    }
    b[k] = EGL_NONE;
    return r(d, es2 ? b : a, out, size, n);
}
EXPORT E eglGetConfigAttrib(void *d, void *c, int a, int *v) {
    REAL(E, "eglGetConfigAttrib", void *, void *, int, int *);
    E e = r(d, c, a, v);
    if (e && !plain && (a == EGL_RENDERABLE_TYPE || a == EGL_CONFORMANT)) *v |= 4;
    return e;
}
EXPORT void *eglCreatePbufferSurface(void *d, void *c, const int *a) {
    REAL(void *, "eglCreatePbufferSurface", void *, void *, const int *);
    void *s = r(d, c, a);
    if (s || plain) return s;
    struct Obj *o = &bufs[__sync_fetch_and_add(&nbuf, 1) & 255];
    o->w = o->h = 1;
    for (const int *p = a; p && *p != EGL_NONE; p += 2) {
        if (*p == EGL_WIDTH) o->w = p[1];
        if (*p == EGL_HEIGHT) o->h = p[1];
    }
    static int (*err)(void);
    if (!err) err = real("eglGetError");
    err();                                      /* forget the refusal */
    return o;
}
EXPORT E eglDestroySurface(void *d, void *s) {
    if (is(bufs, s)) return 1;
    REAL(E, "eglDestroySurface", void *, void *);
    return r(d, s);
}
EXPORT E eglQuerySurface(void *d, void *s, int a, int *v) {
    if (is(bufs, s)) {
        struct Obj *o = s;
        *v = a == EGL_WIDTH ? o->w : a == EGL_HEIGHT ? o->h : 0;
        return 1;
    }
    REAL(E, "eglQuerySurface", void *, void *, int, int *);
    return r(d, s, a, v);
}
EXPORT E eglQueryContext(void *d, void *c, int a, int *v) {
    if (is(ctxs, c)) { *v = a == EGL_CLIENT_VERSION ? 2 : 0; return 1; }
    REAL(E, "eglQueryContext", void *, void *, int, int *);
    return r(d, c, a, v);
}
EXPORT E eglMakeCurrent(void *d, void *draw, void *read, void *c) {
    REAL(E, "eglMakeCurrent", void *, void *, void *, void *);
    if (is(ctxs, c)) {
        r(d, 0, 0, 0);
        pthread_setspecific(key, c);
        return 1;
    }
    if (cur()) pthread_setspecific(key, 0);
    return r(d, is(bufs, draw) ? 0 : draw, is(bufs, read) ? 0 : read, c);
}
EXPORT E eglSwapBuffers(void *d, void *s) {
    if (cur() || is(bufs, s)) return 1;
    REAL(E, "eglSwapBuffers", void *, void *);
    return r(d, s);
}

/* GL on the empty context */
EXPORT const char *glGetString(E n) {
    if (cur()) switch (n) {
        case 0x1F00: return "pxdroid";
        case 0x1F01: return "empty";
        case 0x1F02: return "OpenGL ES 2.0 pxdroid";
        case 0x8B8C: return "OpenGL ES GLSL ES 1.00";
        default: return "";
    }
    REAL(const char *, "glGetString", E);
    return r(n);
}
EXPORT void glGetIntegerv(E n, int *v) {
    if (cur()) {
        *v = n == 0x0D33 ? 2048 : n == 0x8872 || n == 0x8B4C || n == 0x8B4D || n == 0x8869 ? 8 :
             n == 0x8DFB || n == 0x8DFD || n == 0x8DFC ? 128 : n == 0x84E8 || n == 0x851C ? 2048 : 0;
        if (n == 0x0D3A) v[0] = v[1] = 2048;
        return;
    }
    REAL(void, "glGetIntegerv", E, int *);
    r(n, v);
}
EXPORT E glCheckFramebufferStatus(E t) { return 0x8CD5; }
static int counter;
EXPORT E glCreateShader(E t) { return __sync_add_and_fetch(&counter, 1); }
EXPORT E glCreateProgram(void) { return __sync_add_and_fetch(&counter, 1); }
EXPORT void glGetShaderiv(E s, E n, int *v) { *v = n == 0x8B81; }
EXPORT void glGetProgramiv(E s, E n, int *v) { *v = n == 0x8B82 || n == 0x8B83; }
static void gen(int n, E *v) { while (n-- > 0) *v++ = __sync_add_and_fetch(&counter, 1); }
EXPORT void glGenBuffers(int n, E *v) { if (cur()) { gen(n, v); return; } REAL(void, "glGenBuffers", int, E *); r(n, v); }
EXPORT void glGenTextures(int n, E *v) { if (cur()) { gen(n, v); return; } REAL(void, "glGenTextures", int, E *); r(n, v); }
EXPORT void glGenFramebuffers(int n, E *v) { gen(n, v); }
EXPORT void glGenRenderbuffers(int n, E *v) { gen(n, v); }

/*
 * Everything else goes through a slot: with the empty context current it
 * returns 0, otherwise it jumps to the real function with untouched arguments.
 */
#define SLOTS 1024
__attribute__((used)) void *px_slot[SLOTS];
static const char *slot_name[SLOTS];
static int nslot;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static long nothing(void) { return 0; }
__attribute__((used, visibility("hidden"))) void *px_pick(long i) { return cur() ? (void *)nothing : px_slot[i]; }
extern char px_table[] __attribute__((visibility("hidden")));
asm(".text\n.balign 8\n.hidden px_table\npx_table:\n"
    ".set i,0\n.rept 1024\n  mov w16,#i\n  b px_go\n.set i,i+1\n.endr\n"
    "px_go:\n"
    "  stp x29,x30,[sp,#-208]!\n  mov x29,sp\n  stp x0,x1,[sp,#16]\n  stp x2,x3,[sp,#32]\n  stp x4,x5,[sp,#48]\n  stp x6,x7,[sp,#64]\n"
    "  stp q0,q1,[sp,#80]\n  stp q2,q3,[sp,#112]\n  stp q4,q5,[sp,#144]\n  stp q6,q7,[sp,#176]\n"
    "  mov x0,x16\n  bl px_pick\n  mov x16,x0\n"
    "  ldp q0,q1,[sp,#80]\n  ldp q2,q3,[sp,#112]\n  ldp q4,q5,[sp,#144]\n  ldp q6,q7,[sp,#176]\n"
    "  ldp x0,x1,[sp,#16]\n  ldp x2,x3,[sp,#32]\n  ldp x4,x5,[sp,#48]\n  ldp x6,x7,[sp,#64]\n  ldp x29,x30,[sp],#208\n  br x16\n");

EXPORT void *eglGetProcAddress(const char *n) {
    void *p;
    cur();
    if (self && strcmp(n, "eglGetProcAddress") && (p = dlsym(self, n))) return p;
    p = real(n);
    if (strncmp(n, "gl", 2)) return p;
    pthread_mutex_lock(&lock);
    int i;
    for (i = 0; i < nslot && strcmp(slot_name[i], n); i++) ;
    if (i == nslot && nslot < SLOTS) {
        static char pool[65536]; static int used;
        int l = strlen(n) + 1;
        if (used + l <= (int)sizeof pool) {
            memcpy(pool + used, n, l);
            slot_name[i] = pool + used;
            used += l;
            px_slot[i] = p ? p : (void *)nothing;
            nslot++;
        }
    }
    pthread_mutex_unlock(&lock);
    return i < SLOTS ? px_table + 8 * i : p;
}
