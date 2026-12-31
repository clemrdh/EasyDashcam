// SPDX-License-Identifier: GPL-3.0-or-later
// One decoder per session, used on its receiving thread only. No FFmpeg networking or file I/O.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <libavcodec/avcodec.h>
#include <libswscale/swscale.h>

#define JNI_NAME(fn) Java_com_juanm_easydashcam_core_net_HevcDecoder_##fn
enum { WIDTH = 1024, HEIGHT = 576, LIMIT = 4 * 1024 * 1024 };
typedef struct {
    AVCodecContext *codec;
    AVPacket *packet;
    AVFrame *frame;
    SwsContext *scale;
} Decoder;

static void cleanup(Decoder *d) {
    if (!d) return;
    avcodec_free_context(&d->codec);
    av_packet_free(&d->packet);
    av_frame_free(&d->frame);
    sws_freeContext(d->scale);
    free(d);
}

JNIEXPORT jlong JNICALL JNI_NAME(open)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    av_log_set_level(AV_LOG_QUIET);
    const AVCodec *codec = avcodec_find_decoder(AV_CODEC_ID_HEVC);
    Decoder *d = calloc(1, sizeof(*d));
    if (!d || !codec) goto fail;
    d->codec = avcodec_alloc_context3(codec);
    d->packet = av_packet_alloc();
    d->frame = av_frame_alloc();
    if (!d->codec || !d->packet || !d->frame) goto fail;
    d->codec->max_pixels = 2560 * 1536;
    d->codec->thread_count = 2;
    d->codec->thread_type = FF_THREAD_SLICE;
    d->codec->flags |= AV_CODEC_FLAG_LOW_DELAY;
    if (avcodec_open2(d->codec, codec, NULL) < 0) goto fail;
    return (jlong)(intptr_t)d;
fail:
    cleanup(d);
    return 0;
}

static int render(Decoder *d, uint8_t *rgba) {
    AVFrame *f = d->frame;
    if (f->width < 16 || f->height < 16 || f->width > 2560 || f->height > 1536) return -4;
    d->scale = sws_getCachedContext(d->scale, f->width, f->height, f->format,
        WIDTH, HEIGHT, AV_PIX_FMT_RGBA, SWS_FAST_BILINEAR, NULL, NULL, NULL);
    if (!d->scale) return -5;
    uint8_t *planes[4] = {rgba, NULL, NULL, NULL};
    int strides[4] = {WIDTH * 4, 0, 0, 0};
    return sws_scale(d->scale, (const uint8_t *const *)f->data, f->linesize, 0, f->height,
                     planes, strides) == HEIGHT ? 1 : -6;
}

JNIEXPORT jint JNICALL JNI_NAME(push)(JNIEnv *env, jclass type, jlong handle,
                                     jbyteArray data, jobject buffer) {
    (void)type;
    Decoder *d = (Decoder *)(intptr_t)handle;
    if (!d || !buffer || !data || (*env)->GetDirectBufferCapacity(env, buffer) < WIDTH * HEIGHT * 4) return -1;
    uint8_t *rgba = (*env)->GetDirectBufferAddress(env, buffer);
    int size = (*env)->GetArrayLength(env, data);
    if (!rgba || size <= 0 || size > LIMIT || av_new_packet(d->packet, size) < 0) return -1;
    (*env)->GetByteArrayRegion(env, data, 0, size, (jbyte *)d->packet->data);
    int err = (*env)->ExceptionCheck(env) ? -1 : avcodec_send_packet(d->codec, d->packet);
    av_packet_unref(d->packet);
    if (err < 0) return -2;
    int result = 0;
    while ((err = avcodec_receive_frame(d->codec, d->frame)) >= 0) {
        result = render(d, rgba);
        av_frame_unref(d->frame);
    }
    return err == AVERROR(EAGAIN) ? result : -3;
}

JNIEXPORT void JNICALL JNI_NAME(destroy)(JNIEnv *env, jclass type, jlong handle) {
    (void)env; (void)type;
    cleanup((Decoder *)(intptr_t)handle);
}
