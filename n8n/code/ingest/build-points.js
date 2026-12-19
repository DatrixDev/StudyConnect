// Ghép embedding với đoạn văn thành điểm Qdrant. Payload giữ dạng {content, metadata} như workflow v2.
const request = $('Validate Ingest').first().json;
const batches = $('Chunk Pages').all();
const embedded = $input.all();
const failure = (statusCode, code, message) => [{ json: { ok: false, statusCode, error: { code, message } } }];
// Mã điểm cố định theo (tài liệu, số đoạn): nạp lại cùng tài liệu ghi đè đúng điểm cũ.
const uuid = key => {
  const hex = [0x811c9dc5, 0x01000193, 0x27d4eb2f, 0x165667b1].map(seed => {
    let hash = seed >>> 0;
    for (let i = 0; i < key.length; i++) {
      hash ^= key.charCodeAt(i);
      hash = Math.imul(hash, 0x01000193) >>> 0;
    }
    return hash.toString(16).padStart(8, '0');
  }).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-5${hex.slice(13, 16)}-a${hex.slice(17, 20)}-${hex.slice(20, 32)}`;
};
const points = [];
let size = 0;
for (let b = 0; b < batches.length; b++) {
  const response = embedded[b]?.json ?? {};
  const vectors = response.body?.embeddings;
  if (response.statusCode === 404) {
    return failure(422, 'EMBED_MODEL_NOT_FOUND', `Model embedding ${request.config.embeddingModel} chưa được cài trên máy AI`);
  }
  if (response.statusCode !== 200 || !Array.isArray(vectors) || vectors.length !== batches[b].json.batch.length) {
    return failure(503, 'EMBEDDING_UNAVAILABLE', 'Máy AI chưa tạo được embedding cho tài liệu');
  }
  batches[b].json.batch.forEach((chunk, i) => {
    size = vectors[i].length;
    points.push({ id: uuid(`document:${request.documentId}:${chunk.index}`), vector: vectors[i], payload: {
      content: chunk.text,
      metadata: { source_type: 'document', source_id: request.documentId, document_id: request.documentId,
        page: chunk.page, chunk: chunk.index, ocr: chunk.ocr, title: request.title, subject: request.subject,
        file_name: request.fileName, embedding_model: request.config.embeddingModel }
    } });
  });
}
const stats = batches[0].json.stats;
return [{ json: { ok: true, points, size, chunks: points.length, ...stats } }];
