// What nuvio-libass (libasskt.so) doesn't expose of libass, for the AssHandler's renderer, whose
// pointer the app reads from its AssRender and uses under that AssRender's lock.

#include <dlfcn.h>
#include <jni.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include "../ass/ass.h"

static __typeof__(ass_set_fonts) *set_fonts;

static int load_libass(void) {
    if (set_fonts) return 1;
    void *library = dlopen("libasskt.so", RTLD_NOW);
    if (!library) return 0;
    set_fonts = (__typeof__(ass_set_fonts) *) dlsym(library, "ass_set_fonts");
    return set_fonts != NULL;
}

// Lets libass pick its fonts again: it keeps the face it chose for each font name, so fonts added
// after a line rendered would otherwise never replace the fallback it got. The same fonts as
// nuvio-libass sets up (nativeAssRenderInit), whose fontconfig file is in place by now; setting
// them empties libass's font, shaping and bitmap caches. False when it can't.
JNIEXPORT jboolean JNICALL Java_com_nuvio_app_features_player_LibassFontsNative_reloadFonts(
        JNIEnv *env, jclass clazz, jlong renderer) {
    if (!renderer || !load_libass()) return JNI_FALSE;
    const char *tmp = getenv("TMPDIR");
    if (!tmp || !tmp[0]) tmp = "/data/local/tmp";
    char config[PATH_MAX];
    snprintf(config, sizeof(config), "%s/fonts.conf", tmp);
    set_fonts((ASS_Renderer *) renderer, NULL, "sans-serif", ASS_FONTPROVIDER_FONTCONFIG, config, 1);
    return JNI_TRUE;
}
