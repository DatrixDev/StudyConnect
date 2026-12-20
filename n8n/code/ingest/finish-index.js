// Kết quả lập chỉ mục cho Server (AiIndexingService đọc chunks/pages/ocrPages/characters).
const request = $('Validate Ingest').first().json;
const prepared = $('Build Points').first().json;
const ran = name => { try { return $(name).isExecuted; } catch (error) { return false; } };
const removed = $('Delete Old Vectors').first().json;
const failure = (statusCode, code, message) => [{ json: { statusCode, response: { success: false,
  correlationId: request.correlationId, error: { code, message } } } }];
if (ran('Create Collection') && $('Create Collection').first().json.statusCode !== 200) {
  return failure(503, 'QDRANT_CREATE_FAILED', 'Không tạo được collection trong Qdrant');
}
if (removed.statusCode !== 200 && removed.statusCode !== 404) {
  return failure(503, 'QDRANT_DELETE_FAILED', 'Không xóa được chỉ mục cũ của tài liệu');
}
if ($input.all().some(item => item.json.statusCode !== 200)) {
  return failure(503, 'QDRANT_UPSERT_FAILED', 'Không ghi được chỉ mục vào Qdrant');
}
return [{ json: { statusCode: 200, response: { success: true, correlationId: request.correlationId,
  documentId: request.documentId, chunks: prepared.chunks, pages: prepared.pages, ocrPages: prepared.ocrPages,
  characters: prepared.characters, truncated: prepared.truncated } } }];
