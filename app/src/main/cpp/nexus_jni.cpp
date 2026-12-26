// JNI bridge for com.nexusai.app.llama.LlamaBridge.
#include <jni.h>

#include <cstring>
#include <string>
#include <vector>

#include "nexus_llama.h"

namespace {

std::string last_error() {
    // The C++ layer keeps its last error in a thread local string. Read it via a null error call path:
    // nexus_load_model / nexus_create_context write into caller buffers, so JNI keeps its own copy.
    return std::string();
}

thread_local std::string g_jni_error;

std::string jstring_to_utf8(JNIEnv * env, jstring s) {
    if (s == nullptr) return std::string();
    const char * chars = env->GetStringUTFChars(s, nullptr);
    if (chars == nullptr) return std::string();
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

std::string jbytes_to_string(JNIEnv * env, jbyteArray arr) {
    if (arr == nullptr) return std::string();
    const jsize len = env->GetArrayLength(arr);
    std::string out(static_cast<size_t>(len), '\0');
    if (len > 0) {
        env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte *>(out.data()));
    }
    return out;
}

jbyteArray string_to_jbytes(JNIEnv * env, const char * data, int32_t len) {
    jbyteArray arr = env->NewByteArray(len);
    if (arr == nullptr) return nullptr;
    if (len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte *>(data));
    }
    return arr;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeLastError(JNIEnv * env, jobject) {
    return env->NewStringUTF(g_jni_error.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeLoadModel(JNIEnv * env, jobject, jstring path) {
    char err[512] = {0};
    const std::string p = jstring_to_utf8(env, path);
    nexus_model * model = nexus_load_model(p.c_str(), err, sizeof(err));
    g_jni_error = err;
    return reinterpret_cast<jlong>(model);
}

JNIEXPORT void JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeFreeModel(JNIEnv *, jobject, jlong handle) {
    nexus_free_model(reinterpret_cast<nexus_model *>(handle));
}

JNIEXPORT jlong JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeCreateContext(JNIEnv *, jobject, jlong model_handle, jint n_ctx, jint n_threads) {
    char err[512] = {0};
    nexus_context * ctx = nexus_create_context(reinterpret_cast<nexus_model *>(model_handle), n_ctx, n_threads, err, sizeof(err));
    g_jni_error = err;
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeFreeContext(JNIEnv *, jobject, jlong ctx_handle) {
    nexus_free_context(reinterpret_cast<nexus_context *>(ctx_handle));
}

JNIEXPORT void JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeReset(JNIEnv *, jobject, jlong ctx_handle) {
    nexus_reset(reinterpret_cast<nexus_context *>(ctx_handle));
}

JNIEXPORT void JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeCancel(JNIEnv *, jobject, jlong ctx_handle) {
    nexus_cancel(reinterpret_cast<nexus_context *>(ctx_handle));
}

JNIEXPORT jintArray JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeTokenize(JNIEnv * env, jobject, jlong model_handle, jbyteArray text, jboolean add_special) {
    auto * model = reinterpret_cast<nexus_model *>(model_handle);
    const std::string utf8 = jbytes_to_string(env, text);
    if (model == nullptr || utf8.empty()) return env->NewIntArray(0);
    const jint add = add_special ? 1 : 0;
    int32_t needed = nexus_tokenize(model, utf8.data(), static_cast<int32_t>(utf8.size()), add, nullptr, 0);
    if (needed < 0) needed = -needed;
    if (needed <= 0) return env->NewIntArray(0);
    std::vector<int32_t> tokens(static_cast<size_t>(needed));
    const int32_t written = nexus_tokenize(model, utf8.data(), static_cast<int32_t>(utf8.size()), add, tokens.data(), needed);
    if (written <= 0 || written > needed) return env->NewIntArray(0);
    jintArray out = env->NewIntArray(written);
    if (out == nullptr) return nullptr;
    env->SetIntArrayRegion(out, 0, written, reinterpret_cast<const jint *>(tokens.data()));
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeSetPrompt(JNIEnv * env, jobject, jlong ctx_handle, jintArray tokens) {
    auto * ctx = reinterpret_cast<nexus_context *>(ctx_handle);
    if (ctx == nullptr || tokens == nullptr) return JNI_FALSE;
    const jsize n = env->GetArrayLength(tokens);
    std::vector<int32_t> buf(static_cast<size_t>(n));
    if (n > 0) {
        env->GetIntArrayRegion(tokens, 0, n, reinterpret_cast<jint *>(buf.data()));
    }
    const int32_t kept = nexus_set_prompt(ctx, buf.data(), static_cast<int32_t>(n));
    return kept > 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeNextToken(JNIEnv *, jobject, jlong ctx_handle, jfloat temperature, jfloat top_p, jint top_k, jint seed) {
    return nexus_next_token(reinterpret_cast<nexus_context *>(ctx_handle), temperature, top_p, top_k, static_cast<uint32_t>(seed));
}

JNIEXPORT jboolean JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeIsEog(JNIEnv *, jobject, jlong model_handle, jint token) {
    return nexus_is_eog(reinterpret_cast<nexus_model *>(model_handle), token) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeTokenBytes(JNIEnv * env, jobject, jlong model_handle, jint token) {
    auto * model = reinterpret_cast<nexus_model *>(model_handle);
    if (model == nullptr) return env->NewByteArray(0);
    char buf[512];
    int32_t n = nexus_token_to_bytes(model, token, buf, static_cast<int32_t>(sizeof(buf)));
    if (n < 0 && -n <= 4096) {
        std::vector<char> big(static_cast<size_t>(-n));
        n = nexus_token_to_bytes(model, token, big.data(), static_cast<int32_t>(big.size()));
        if (n > 0) return string_to_jbytes(env, big.data(), n);
    }
    if (n <= 0) return env->NewByteArray(0);
    return string_to_jbytes(env, buf, n);
}

JNIEXPORT jbyteArray JNICALL
Java_com_nexusai_app_llama_LlamaBridge_nativeFormatChat(JNIEnv * env, jobject, jlong model_handle, jobjectArray roles, jobjectArray contents) {
    auto * model = reinterpret_cast<nexus_model *>(model_handle);
    if (model == nullptr || roles == nullptr || contents == nullptr) return nullptr;
    const jsize n = env->GetArrayLength(roles);
    if (n <= 0 || env->GetArrayLength(contents) != n) return nullptr;

    std::vector<std::string> role_storage(static_cast<size_t>(n));
    std::vector<std::string> content_storage(static_cast<size_t>(n));
    std::vector<const char *> role_ptrs(static_cast<size_t>(n));
    std::vector<const char *> content_ptrs(static_cast<size_t>(n));

    for (jsize i = 0; i < n; ++i) {
        auto r = static_cast<jstring>(env->GetObjectArrayElement(roles, i));
        auto c = static_cast<jbyteArray>(env->GetObjectArrayElement(contents, i));
        role_storage[static_cast<size_t>(i)] = jstring_to_utf8(env, r);
        content_storage[static_cast<size_t>(i)] = jbytes_to_string(env, c);
        if (r != nullptr) env->DeleteLocalRef(r);
        if (c != nullptr) env->DeleteLocalRef(c);
        role_ptrs[static_cast<size_t>(i)] = role_storage[static_cast<size_t>(i)].c_str();
        content_ptrs[static_cast<size_t>(i)] = content_storage[static_cast<size_t>(i)].c_str();
    }

    int32_t needed = nexus_format_chat(model, role_ptrs.data(), content_ptrs.data(), n, nullptr, 0);
    if (needed <= 0) return nullptr;
    std::vector<char> out(static_cast<size_t>(needed) + 1);
    const int32_t written = nexus_format_chat(model, role_ptrs.data(), content_ptrs.data(), n, out.data(), needed + 1);
    if (written <= 0) return nullptr;
    return string_to_jbytes(env, out.data(), written);
}

} // extern "C"
