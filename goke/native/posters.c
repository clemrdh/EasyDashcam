// SPDX-License-Identifier: GPL-3.0-or-later
// Generate one preview from a bounded, in-memory MPEG-TS prefix. No file or network protocol.
#include <jni.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libswscale/swscale.h>
#include <string.h>

enum { WIDTH = 320, HEIGHT = 180, BUFFER_SIZE = 16384, MAX_BYTES = 2 * 1024 * 1024 };
typedef struct {
    const uint8_t *head;
    int left;
} Source;

static int receive(void *opaque, uint8_t *dest, int requested) {
    Source *src = opaque;
    if (src->left <= 0) return AVERROR_EOF;
    const int size = FFMIN(requested, src->left);
    memcpy(dest, src->head, size);
    src->head += size;
    src->left -= size;
    return size;
}

static int paint(AVFrame *pic, uint8_t *rgba) {
    if (pic->width < 16 || pic->width > 4096 || pic->height < 16 || pic->height > 2304) return 0;
    SwsContext *scale = sws_getContext(pic->width, pic->height, pic->format, WIDTH, HEIGHT,
                                       AV_PIX_FMT_RGBA, SWS_FAST_BILINEAR, NULL, NULL, NULL);
    if (!scale) return 0;
    int stride[4] = {WIDTH * 4, 0, 0, 0};
    uint8_t *planes[4] = {rgba, NULL, NULL, NULL};
    int lines = sws_scale(scale, (const uint8_t * const *)pic->data, pic->linesize, 0, pic->height, planes, stride);
    sws_freeContext(scale);
    return lines == HEIGHT;
}

static AVCodecContext *setup(AVCodecParameters *par) {
    if (par->codec_id != AV_CODEC_ID_H264 && par->codec_id != AV_CODEC_ID_HEVC) return NULL;
    const AVCodec *codec = avcodec_find_decoder(par->codec_id);
    if (!codec) return NULL;
    AVCodecContext *ctx = avcodec_alloc_context3(codec);
    if (!ctx || avcodec_parameters_to_context(ctx, par) < 0) goto fail;
    ctx->max_pixels = 4096 * 2304;
    ctx->thread_count = 1;
    ctx->skip_frame = AVDISCARD_NONKEY;
    if (avcodec_open2(ctx, codec, NULL) >= 0) return ctx;
fail:
    avcodec_free_context(&ctx);
    return NULL;
}

static int read_image(AVFormatContext *fmt, uint8_t *rgba) {
    AVPacket *pkt = av_packet_alloc();
    AVFrame *pic = av_frame_alloc();
    AVCodecContext *decoder = NULL;
    int ok = 0, video = -1;
    if (!pkt || !pic) goto finish;
    for (int i = 0; i < 160 && av_read_frame(fmt, pkt) >= 0; ++i) {
        AVCodecParameters *par = fmt->streams[pkt->stream_index]->codecpar;
        if (!decoder && par->codec_type == AVMEDIA_TYPE_VIDEO) {
            decoder = setup(par);
            if (!decoder) break;
            video = pkt->stream_index;
        }
        if (pkt->stream_index == video && decoder && avcodec_send_packet(decoder, pkt) >= 0 &&
            avcodec_receive_frame(decoder, pic) >= 0) {
            ok = paint(pic, rgba);
            break;
        }
        av_packet_unref(pkt);
    }
    if (!ok && decoder && avcodec_send_packet(decoder, NULL) >= 0 && avcodec_receive_frame(decoder, pic) >= 0) {
        ok = paint(pic, rgba);
    }
finish:
    avcodec_free_context(&decoder);
    av_packet_free(&pkt);
    av_frame_free(&pic);
    return ok;
}

JNIEXPORT jboolean JNICALL Java_com_juanm_easydashcam_core_net_TsPoster_extract(
    JNIEnv *env, jclass type, jbyteArray bytes, jobject target) {
    (void)type;
    if (!bytes || !target || (*env)->GetDirectBufferCapacity(env, target) < WIDTH * HEIGHT * 4) return JNI_FALSE;
    uint8_t *rgba = (*env)->GetDirectBufferAddress(env, target);
    int size = (*env)->GetArrayLength(env, bytes);
    if (!rgba || size < 188 || size > MAX_BYTES) return JNI_FALSE;
    av_log_set_level(AV_LOG_QUIET);
    int ok = 0;
    uint8_t *data = av_malloc(size);
    uint8_t *buffer = av_malloc(BUFFER_SIZE);
    AVFormatContext *fmt = avformat_alloc_context();
    AVIOContext *io = NULL;
    if (!data || !buffer || !fmt) goto done;
    (*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)data);
    if ((*env)->ExceptionCheck(env)) goto done;
    Source src = {data, size};
    io = avio_alloc_context(buffer, BUFFER_SIZE, 0, &src, receive, NULL, NULL);
    if (!io) goto done;
    buffer = NULL;
    fmt->pb = io;
    fmt->flags |= AVFMT_FLAG_CUSTOM_IO;
    fmt->max_streams = 12;
    const AVInputFormat *ts = av_find_input_format("mpegts");
    if (ts && avformat_open_input(&fmt, NULL, ts, NULL) == 0) ok = read_image(fmt, rgba);
done:
    avformat_close_input(&fmt);
    if (io) av_freep(&io->buffer);
    avio_context_free(&io);
    av_free(buffer);
    av_free(data);
    return ok ? JNI_TRUE : JNI_FALSE;
}
