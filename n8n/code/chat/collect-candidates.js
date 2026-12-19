// Kết quả Qdrant -> danh sách nguồn để Server lọc quyền. Payload trong Qdrant có thể cũ: không tin trường visibility.
const request = $('Validate Request').first().json;
const embedded = $('Embed Question').first().json;
const response = $input.first().json;
if (embedded.statusCode !== 200 || !Array.isArray(embedded.body?.embeddings?.[0])) {
  return [{ json: fail(503, 'EMBEDDING_UNAVAILABLE', 'Máy AI chưa tạo được vector tìm kiếm') }];
}
// Collection chưa tồn tại (chưa nạp tài liệu nào) thì coi như không có kết quả.
if (response.statusCode !== 200 && response.statusCode !== 404) {
  return [{ json: fail(503, 'SEARCH_UNAVAILABLE', 'Không tìm kiếm được trong kho tài liệu') }];
}
const points = response.statusCode === 404 ? [] : (response.body?.result?.points ?? response.body?.result ?? []);
const chunks = [];
const seen = new Set();
const candidates = [];
for (const point of points) {
  if (typeof point?.score === 'number' && point.score < request.config.minScore) continue;
  const meta = point?.payload?.metadata ?? {};
  let sourceType = meta.source_type;
  let id = null;
  if (sourceType === 'document') id = Number(meta.source_id ?? meta.document_id);
  else if (sourceType === 'post_attachment') id = Number(meta.attachment_id);
  else continue;
  if (!Number.isSafeInteger(id) || id <= 0) continue;
  const text = String(point.payload?.content ?? point.payload?.text ?? '').trim();
  if (!text) continue;
  chunks.push({ sourceType, id, page: Number.isSafeInteger(Number(meta.page)) ? Number(meta.page) : null,
    score: typeof point.score === 'number' ? point.score : null, text });
  const key = `${sourceType}:${id}`;
  if (!seen.has(key)) {
    seen.add(key);
    candidates.push({ sourceType, id });
  }
}
return [{ json: { ok: true, chunks, candidates: candidates.slice(0, 50) } }];
