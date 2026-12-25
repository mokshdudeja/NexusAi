// Small C API around llama.cpp for Nexus AI.
// Flow: load model -> create context -> tokenize -> set prompt -> next token (loop) -> free.
#ifndef NEXUS_LLAMA_H
#define NEXUS_LLAMA_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// Return codes of nexus_next_token() that are not token ids.
#define NEXUS_TOKEN_ERR_CONTEXT_FULL (-1)
#define NEXUS_TOKEN_ERR_DECODE       (-2)
#define NEXUS_TOKEN_ERR_ARG          (-3)

typedef struct nexus_model   nexus_model;
typedef struct nexus_context nexus_context;

// Loads a GGUF model from disk. Returns NULL on failure and writes a message to err.
nexus_model * nexus_load_model(const char * path, char * err, int32_t err_len);
void          nexus_free_model(nexus_model * model);

// Creates a generation context for the model. Returns NULL on failure and writes a message to err.
nexus_context * nexus_create_context(nexus_model * model, int32_t n_ctx, int32_t n_threads,
                                     char * err, int32_t err_len);
void            nexus_free_context(nexus_context * ctx);

// Clears the KV cache and the prompt queue.
void nexus_reset(nexus_context * ctx);

// Asks an in-flight nexus_next_token() call to stop as soon as possible. Safe to call from another thread.
void nexus_cancel(nexus_context * ctx);

// Converts UTF-8 text to token ids. Returns the number of tokens written to out, or a negative value on error.
int32_t nexus_tokenize(const nexus_model * model, const char * text, int32_t text_len,
                       int32_t add_special, int32_t * out, int32_t out_len);

// Resets the context and queues the prompt tokens. If the prompt is longer than the context, the
// oldest tokens are dropped. Returns the number of tokens kept, or a negative value on error.
int32_t nexus_set_prompt(nexus_context * ctx, const int32_t * tokens, int32_t n_tokens);

// Evaluates queued tokens as needed and samples the next token.
// Returns a token id (>= 0) or one of the NEXUS_TOKEN_ERR_* codes.
int32_t nexus_next_token(nexus_context * ctx, float temperature, float top_p, int32_t top_k, uint32_t seed);

// True when the token marks the end of generation for this model.
int32_t nexus_is_eog(const nexus_model * model, int32_t token);

// Writes the UTF-8 bytes of a token into buf (no null terminator). Returns the byte count, or a
// negative value when the buffer is too small.
int32_t nexus_token_to_bytes(const nexus_model * model, int32_t token, char * buf, int32_t buf_len);

// Formats a chat with the model's built-in chat template. Returns the byte count written to out,
// or a negative value on error (out may be NULL to query the needed size).
int32_t nexus_format_chat(const nexus_model * model, const char * const * roles, const char * const * contents,
                          int32_t n_messages, char * out, int32_t out_len);

#ifdef __cplusplus
}
#endif

#endif // NEXUS_LLAMA_H
