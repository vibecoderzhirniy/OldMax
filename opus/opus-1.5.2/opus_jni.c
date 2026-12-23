/* OldMax JNI bridge, Copyright (C) 2026 vibecoderzhirniy
 * SPDX-License-Identifier: GPL-3.0-only
 * 2026-12-23: New mono codec adapter for the OldMax Android client. */
#include <jni.h>
#include <pthread.h>
#include "opus.h"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static OpusEncoder *encoder;
static OpusDecoder *decoder;

JNIEXPORT jint JNICALL Java_ru_maxold_app_Opus_initEncoder(
        JNIEnv *env, jclass cls, jint rate, jint channels, jint bitrate) {
    if (channels != 1) return OPUS_BAD_ARG;
    int status;
    OpusEncoder *next = opus_encoder_create(rate, channels, OPUS_APPLICATION_VOIP, &status);
    if (!next) return status;
    status = opus_encoder_ctl(next, OPUS_SET_BITRATE(bitrate));
    if (status != OPUS_OK) { opus_encoder_destroy(next); return status; }
    pthread_mutex_lock(&lock);
    if (encoder) opus_encoder_destroy(encoder);
    encoder = next;
    pthread_mutex_unlock(&lock);
    return OPUS_OK;
}

JNIEXPORT jbyteArray JNICALL Java_ru_maxold_app_Opus_encode(
        JNIEnv *env, jclass cls, jshortArray input) {
    if (!input) return NULL;
    jsize count = (*env)->GetArrayLength(env, input);
    if (count < 1 || count > 5760) return NULL;
    jshort *samples = (*env)->GetShortArrayElements(env, input, NULL);
    if (!samples) return NULL;
    unsigned char data[4096];
    pthread_mutex_lock(&lock);
    int n = encoder ? opus_encode(encoder, samples, count, data, sizeof(data)) : -1;
    pthread_mutex_unlock(&lock);
    (*env)->ReleaseShortArrayElements(env, input, samples, JNI_ABORT);
    if (n <= 0) return NULL;
    jbyteArray packet = (*env)->NewByteArray(env, n);
    if (packet) (*env)->SetByteArrayRegion(env, packet, 0, n, (const jbyte *)data);
    return packet;
}

JNIEXPORT jint JNICALL Java_ru_maxold_app_Opus_initDecoder(
        JNIEnv *env, jclass cls, jint rate, jint channels) {
    if (channels != 1) return OPUS_BAD_ARG;
    int status;
    OpusDecoder *next = opus_decoder_create(rate, channels, &status);
    if (!next) return status;
    pthread_mutex_lock(&lock);
    if (decoder) opus_decoder_destroy(decoder);
    decoder = next;
    pthread_mutex_unlock(&lock);
    return status;
}

JNIEXPORT jshortArray JNICALL Java_ru_maxold_app_Opus_decode(
        JNIEnv *env, jclass cls, jbyteArray packet, jint frame_size) {
    if (!packet || frame_size < 1 || frame_size > 5760) return NULL;
    jsize length = (*env)->GetArrayLength(env, packet);
    if (length <= 0 || length > 65535) return NULL;
    jbyte *data = (*env)->GetByteArrayElements(env, packet, NULL);
    if (!data) return NULL;
    opus_int16 pcm[5760];
    pthread_mutex_lock(&lock);
    int n = decoder ? opus_decode(decoder, (const unsigned char *)data, length,
                                 pcm, frame_size, 0) : -1;
    pthread_mutex_unlock(&lock);
    (*env)->ReleaseByteArrayElements(env, packet, data, JNI_ABORT);
    if (n <= 0) return NULL;
    jshortArray result = (*env)->NewShortArray(env, n);
    if (result) (*env)->SetShortArrayRegion(env, result, 0, n, pcm);
    return result;
}

JNIEXPORT void JNICALL Java_ru_maxold_app_Opus_destroy(JNIEnv *env, jclass cls) {
    pthread_mutex_lock(&lock);
    if (decoder) opus_decoder_destroy(decoder);
    if (encoder) opus_encoder_destroy(encoder);
    decoder = NULL;
    encoder = NULL;
    pthread_mutex_unlock(&lock);
}
