

const env = (name, fallback) => {
  try {
    const value = $env[name];
    return value ? String(value).replace(/\/+$/, '') : fallback;
  } catch (error) {
    return fallback;
  }
};
const config = {
  serverUrl: env('STUDYCONNECT_SERVER_INTERNAL_URL', 'http://host.docker.internal:8081'),
  ollamaUrl: env('STUDYCONNECT_OLLAMA_URL', 'http://host.docker.internal:11434'),
  qdrantUrl: env('STUDYCONNECT_QDRANT_URL', 'http://host.docker.internal:6333'),
  extractorUrl: env('STUDYCONNECT_EXTRACTOR_URL', 'http://host.docker.internal:8001'),
  collection: env('STUDYCONNECT_QDRANT_COLLECTION', 'studyconnect_documents'),
  embeddingModel: env('STUDYCONNECT_EMBED_MODEL', 'bge-m3:latest'),
  chatModel: env('STUDYCONNECT_CHAT_MODEL', 'qwen2.5:3b'),
  maxContextChars: Number(env('STUDYCONNECT_MAX_CONTEXT_CHARS', '12000')) || 12000,
  topK: Number(env('STUDYCONNECT_RAG_TOP_K', '8')) || 8,
  minScore: Number(env('STUDYCONNECT_RAG_MIN_SCORE', '0.35')) || 0.35,

  numCtx: Number(env('STUDYCONNECT_NUM_CTX', '8192')) || 8192,

  think: env('STUDYCONNECT_OLLAMA_THINK', 'false') === 'true'
};
