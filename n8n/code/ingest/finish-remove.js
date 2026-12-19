// Gỡ chỉ mục: xóa mọi điểm của tài liệu. Collection chưa tồn tại cũng tính là đã gỡ.
const request = $('Validate Ingest').first().json;
const response = $input.first().json;
if (response.statusCode !== 200 && response.statusCode !== 404) {
  return [{ json: { statusCode: 503, response: { success: false, correlationId: request.correlationId,
    error: { code: 'QDRANT_DELETE_FAILED', message: 'Không xóa được chỉ mục của tài liệu' } } } }];
}
return [{ json: { statusCode: 200, response: { success: true, correlationId: request.correlationId,
  documentId: request.documentId, removed: true } } }];
