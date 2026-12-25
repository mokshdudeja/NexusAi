package com.nexusai.app.llama

/**
 * Raw JNI bindings for libnexus_llama.so. Never call these directly without a try/catch:
 * a missing library or a bad handle throws. [LlamaNativeEngine] wraps every call.
 */
object LlamaBridge {
    val isLoaded: Boolean = runCatching { System.loadLibrary("nexus_llama") }.isSuccess

    external fun nativeLastError(): String
    external fun nativeLoadModel(path: String): Long
    external fun nativeFreeModel(handle: Long)
    external fun nativeCreateContext(modelHandle: Long, nCtx: Int, nThreads: Int): Long
    external fun nativeFreeContext(ctxHandle: Long)
    external fun nativeReset(ctxHandle: Long)
    external fun nativeCancel(ctxHandle: Long)
    external fun nativeTokenize(modelHandle: Long, text: ByteArray, addSpecial: Boolean): IntArray
    external fun nativeSetPrompt(ctxHandle: Long, tokens: IntArray): Boolean
    external fun nativeNextToken(ctxHandle: Long, temperature: Float, topP: Float, topK: Int, seed: Int): Int
    external fun nativeIsEog(modelHandle: Long, token: Int): Boolean
    external fun nativeTokenBytes(modelHandle: Long, token: Int): ByteArray
    external fun nativeFormatChat(modelHandle: Long, roles: Array<String>, contents: Array<ByteArray>): ByteArray?
}
