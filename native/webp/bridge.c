#include <jni.h>
#include <android/bitmap.h>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include "src/webp/decode.h"

// With a null target, only return dimensions. The Java side owns the bitmap.
JNIEXPORT jlong JNICALL Java_ru_maxold_app_WebPicture_decode(
        JNIEnv *env, jclass cls, jstring path, jobject target) {
    const char *name = (*env)->GetStringUTFChars(env, path, NULL);
    if (!name) return 0;
    int fd = open(name, O_RDONLY);
    (*env)->ReleaseStringUTFChars(env, path, name);
    if (fd < 0) return 0;
    struct stat st;
    if (fstat(fd, &st) || st.st_size < 12 || st.st_size > 24 * 1024 * 1024) {
        close(fd);
        return 0;
    }
    size_t size = (size_t)st.st_size;
    const uint8_t *bytes = mmap(NULL, size, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (bytes == MAP_FAILED) return 0;
    int w, h;
    jlong result = 0;
    AndroidBitmapInfo info;
    WebPDecoderConfig config;
    void *pixels;
    if (!WebPGetInfo(bytes, size, &w, &h) || w <= 0 || h <= 0 ||
            (int64_t)w * h > 16000000) goto done;
    if (!target) {
        result = ((jlong)w << 32) | (unsigned)h;
        goto done;
    }
    if (!WebPInitDecoderConfig(&config) || AndroidBitmap_getInfo(env,target,&info) ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
            AndroidBitmap_lockPixels(env,target,&pixels)) goto done;
    config.options.use_scaling = (w != info.width || h != info.height);
    config.options.scaled_width = info.width;
    config.options.scaled_height = info.height;
    config.output.colorspace = MODE_rgbA;
    config.output.is_external_memory = 1;
    config.output.u.RGBA.rgba = pixels;
    config.output.u.RGBA.stride = info.stride;
    config.output.u.RGBA.size = info.stride * info.height;
    result = WebPDecode(bytes,size,&config) == VP8_STATUS_OK;
    WebPFreeDecBuffer(&config.output);
    AndroidBitmap_unlockPixels(env,target);
done:
    munmap((void *)bytes,size);
    return result;
}
