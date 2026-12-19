// Kết quả Qdrant (từng đoạn) -> điểm cao nhất của mỗi tài liệu. Server lọc lại theo quyền xem.
const request = $('Validate Request').first().json;
const embed = $('Embed Profile').first().json;
const search = $input.first().json;
const reply = (statusCode, response) => [{ json: { statusCode, response: { correlationId: request.correlationId, ...response } } }];
if (embed.statusCode === 404) {
  return reply(422, { success: false, error: { code: 'MODEL_NOT_FOUND', message: 'Model embedding chưa được cài trên máy AI' } });
}
if (embed.statusCode !== 200 || !Array.isArray(embed.body?.embeddings?.[0])) {
  return reply(503, { success: false, error: { code: 'EMBEDDING_UNAVAILABLE', message: 'Máy AI chưa tạo được embedding' } });
}
if (search.statusCode === 404) {
  // Chưa có tài liệu nào được lập chỉ mục: không phải lỗi, chỉ là chưa có gợi ý theo nội dung.
  return reply(200, { success: true, documents: [], note: 'NO_INDEX' });
}
if (search.statusCode !== 200) {
  return reply(503, { success: false, error: { code: 'QDRANT_UNAVAILABLE', message: 'Không truy vấn được kho vector' } });
}
const points = search.body?.result?.points ?? search.body?.result ?? [];
const excluded = new Set(request.exclude);
const best = new Map();
for (const point of Array.isArray(points) ? points : []) {
  const id = Number(point?.payload?.metadata?.source_id);
  const score = Number(point?.score);
  if (point?.payload?.metadata?.source_type !== 'document' || !Number.isSafeInteger(id) || id <= 0) continue;
  if (excluded.has(id) || !Number.isFinite(score)) continue;
  if (!best.has(id) || best.get(id) < score) best.set(id, score);
}
const documents = [...best.entries()].sort((a, b) => b[1] - a[1]).slice(0, request.limit)
  .map(([id, score]) => ({ id, score: Math.round(Math.max(0, Math.min(1, score)) * 1000) / 1000 }));
return reply(200, { success: true, documents });
