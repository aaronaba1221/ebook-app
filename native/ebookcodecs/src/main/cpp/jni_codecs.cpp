#include <jni.h>

#include <stdlib.h>
#include <string.h>

#include <string>

#include "mobi.h"

#include "ddjvuapi.h"
#include "miniexp.h"

static void throw_io(JNIEnv *env, const char *message) {
    jclass type = env->FindClass("java/io/IOException");
    if (type != nullptr) {
        env->ThrowNew(type, message);
    }
}

static jstring utf(JNIEnv *env, const char *text) {
    return env->NewStringUTF(text == nullptr ? "" : text);
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_ebook_codecs_MobiNative_nativeText(JNIEnv *env, jclass, jstring path) {
    const char *filename = env->GetStringUTFChars(path, nullptr);
    if (filename == nullptr) {
        return nullptr;
    }
    MOBIData *mobi = mobi_init();
    if (mobi == nullptr) {
        env->ReleaseStringUTFChars(path, filename);
        return utf(env, "F\nCould not start the Kindle reader.");
    }
    MOBI_RET loaded = mobi_load_filename(mobi, filename);
    env->ReleaseStringUTFChars(path, filename);
    if (loaded != MOBI_SUCCESS) {
        mobi_free(mobi);
        return utf(env, "F\nCould not read that Kindle file.");
    }
    if (mobi_is_encrypted(mobi)) {
        mobi_free(mobi);
        return utf(env, "E\n");
    }
    uint32_t declared = (mobi->rh != nullptr) ? mobi->rh->text_length : 0;
    if (declared == 0 || declared > 32u * 1024u * 1024u) {
        mobi_free(mobi);
        return utf(env, "F\nThat Kindle book has no readable text.");
    }
    size_t capacity = (size_t) declared + 2u;
    size_t length = capacity;
    char *text = (char *) malloc(capacity);
    if (text == nullptr) {
        mobi_free(mobi);
        return utf(env, "F\nOut of memory reading that Kindle book.");
    }
    MOBI_RET decoded = mobi_get_rawml(mobi, text, &length);
    if (decoded == MOBI_FILE_ENCRYPTED) {
        free(text);
        mobi_free(mobi);
        return utf(env, "E\n");
    }
    if (decoded != MOBI_SUCCESS) {
        free(text);
        mobi_free(mobi);
        return utf(env, "F\nCould not decode that Kindle book.");
    }
    if (length >= capacity) length = capacity - 1u;
    text[length] = '\0';
    char *title = mobi_meta_get_title(mobi);
    char *author = mobi_meta_get_author(mobi);
    jstring titleJ = utf(env, title);
    jstring authorJ = utf(env, author);
    jstring bodyJ = env->NewStringUTF(text);
    if (bodyJ == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        free(text);
        free(title);
        free(author);
        mobi_free(mobi);
        return utf(env, "F\nThat Kindle book is not UTF-8 text.");
    }
    free(text);
    free(title);
    free(author);
    mobi_free(mobi);
    // Prefix T, then title, author, and body separated by unit separators so Kotlin can split
    // without treating the book text as a status line.
    jstring result = env->NewStringUTF("T");
    jstring sep = env->NewStringUTF("\x1f");
    jclass stringClass = env->FindClass("java/lang/String");
    jmethodID concat = env->GetMethodID(stringClass, "concat", "(Ljava/lang/String;)Ljava/lang/String;");
    result = (jstring) env->CallObjectMethod(result, concat, sep);
    result = (jstring) env->CallObjectMethod(result, concat, titleJ);
    result = (jstring) env->CallObjectMethod(result, concat, sep);
    result = (jstring) env->CallObjectMethod(result, concat, authorJ);
    result = (jstring) env->CallObjectMethod(result, concat, sep);
    result = (jstring) env->CallObjectMethod(result, concat, bodyJ);
    return result;
}

static void pump(ddjvu_context_t *context) {
    ddjvu_message_wait(context);
    while (const ddjvu_message_t *message = ddjvu_message_peek(context)) {
        ddjvu_message_pop(context);
        (void) message;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_app_ebook_codecs_DjvuNative_nativePageCount(JNIEnv *env, jclass, jstring path) {
    const char *filename = env->GetStringUTFChars(path, nullptr);
    if (filename == nullptr) {
        return -1;
    }
    ddjvu_context_t *context = ddjvu_context_create("ebook");
    ddjvu_document_t *document = ddjvu_document_create_by_filename(context, filename, 0);
    env->ReleaseStringUTFChars(path, filename);
    if (document == nullptr) {
        ddjvu_context_release(context);
        return -1;
    }
    while (!ddjvu_document_decoding_done(document)) {
        if (ddjvu_document_decoding_error(document)) {
            ddjvu_document_release(document);
            ddjvu_context_release(context);
            return -1;
        }
        pump(context);
    }
    int pages = ddjvu_document_get_pagenum(document);
    ddjvu_document_release(document);
    ddjvu_context_release(context);
    return pages;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_ebook_codecs_DjvuNative_nativeRender(
    JNIEnv *env,
    jclass,
    jstring path,
    jint pageIndex,
    jintArray sizeOut
) {
    const char *filename = env->GetStringUTFChars(path, nullptr);
    if (filename == nullptr) {
        return nullptr;
    }
    ddjvu_context_t *context = ddjvu_context_create("ebook");
    ddjvu_document_t *document = ddjvu_document_create_by_filename(context, filename, 0);
    env->ReleaseStringUTFChars(path, filename);
    if (document == nullptr) {
        ddjvu_context_release(context);
        throw_io(env, "Could not open that DjVu file.");
        return nullptr;
    }
    while (!ddjvu_document_decoding_done(document)) {
        if (ddjvu_document_decoding_error(document)) {
            ddjvu_document_release(document);
            ddjvu_context_release(context);
            throw_io(env, "Could not decode that DjVu file.");
            return nullptr;
        }
        pump(context);
    }
    ddjvu_page_t *page = ddjvu_page_create_by_pageno(document, pageIndex);
    if (page == nullptr) {
        ddjvu_document_release(document);
        ddjvu_context_release(context);
        throw_io(env, "That DjVu page is missing.");
        return nullptr;
    }
    while (!ddjvu_page_decoding_done(page)) {
        if (ddjvu_page_decoding_error(page)) {
            ddjvu_page_release(page);
            ddjvu_document_release(document);
            ddjvu_context_release(context);
            throw_io(env, "Could not decode that DjVu page.");
            return nullptr;
        }
        pump(context);
    }
    int width = ddjvu_page_get_width(page);
    int height = ddjvu_page_get_height(page);
    if (width <= 0 || height <= 0) {
        ddjvu_page_release(page);
        ddjvu_document_release(document);
        ddjvu_context_release(context);
        throw_io(env, "That DjVu page has no size.");
        return nullptr;
    }
    int longSide = width > height ? width : height;
    if (longSide > 1600) {
        double scale = 1600.0 / (double) longSide;
        width = (int) (width * scale);
        height = (int) (height * scale);
        if (width < 1) width = 1;
        if (height < 1) height = 1;
    }
    ddjvu_rect_t pageRect = {0, 0, (unsigned int) width, (unsigned int) height};
    ddjvu_rect_t renderRect = pageRect;
    ddjvu_format_t *format = ddjvu_format_create(DDJVU_FORMAT_RGB24, 0, nullptr);
    ddjvu_format_set_row_order(format, 1);
    size_t bytes = (size_t) width * (size_t) height * 3u;
    jbyteArray pixels = env->NewByteArray((jsize) bytes);
    if (pixels == nullptr) {
        ddjvu_format_release(format);
        ddjvu_page_release(page);
        ddjvu_document_release(document);
        ddjvu_context_release(context);
        return nullptr;
    }
    jbyte *buffer = env->GetByteArrayElements(pixels, nullptr);
    int ok = ddjvu_page_render(
        page,
        DDJVU_RENDER_COLOR,
        &pageRect,
        &renderRect,
        format,
        (unsigned long) (width * 3),
        (char *) buffer
    );
    env->ReleaseByteArrayElements(pixels, buffer, 0);
    ddjvu_format_release(format);
    ddjvu_page_release(page);
    ddjvu_document_release(document);
    ddjvu_context_release(context);
    if (!ok) {
        throw_io(env, "Could not render that DjVu page.");
        return nullptr;
    }
    jint size[2] = {width, height};
    env->SetIntArrayRegion(sizeOut, 0, 2, size);
    return pixels;
}

static int append_puts(miniexp_io_t *io, const char *text) {
    if (text == nullptr || io == nullptr || io->data[0] == nullptr) {
        return 0;
    }
    reinterpret_cast<std::string *>(io->data[0])->append(text);
    return 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_ebook_codecs_DjvuNative_nativePageText(
    JNIEnv *env,
    jclass,
    jstring path,
    jint pageIndex
) {
    const char *filename = env->GetStringUTFChars(path, nullptr);
    if (filename == nullptr) {
        return nullptr;
    }
    ddjvu_context_t *context = ddjvu_context_create("ebook");
    ddjvu_document_t *document = ddjvu_document_create_by_filename(context, filename, 0);
    env->ReleaseStringUTFChars(path, filename);
    if (document == nullptr) {
        ddjvu_context_release(context);
        throw_io(env, "Could not open that DjVu file.");
        return nullptr;
    }
    while (!ddjvu_document_decoding_done(document)) {
        if (ddjvu_document_decoding_error(document)) {
            ddjvu_document_release(document);
            ddjvu_context_release(context);
            throw_io(env, "Could not decode that DjVu file.");
            return nullptr;
        }
        pump(context);
    }
    miniexp_t expression = miniexp_dummy;
    for (int attempt = 0; attempt < 200 && expression == miniexp_dummy; attempt++) {
        expression = ddjvu_document_get_pagetext(document, pageIndex, "word");
        if (expression == miniexp_dummy) {
            pump(context);
        }
    }
    jstring printed = nullptr;
    if (expression != miniexp_dummy && expression != miniexp_nil) {
        std::string out;
        miniexp_io_t io;
        miniexp_io_init(&io);
        io.fputs = append_puts;
        io.data[0] = &out;
        miniexp_pprin_r(&io, expression, 160);
        printed = env->NewStringUTF(out.c_str());
    }
    if (printed == nullptr) {
        printed = env->NewStringUTF("");
    }
    ddjvu_document_release(document);
    ddjvu_context_release(context);
    return printed;
}
