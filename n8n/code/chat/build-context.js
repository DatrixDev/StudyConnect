// Chỉ giữ đoạn văn thuộc nguồn Server cho phép (theo quyền hiện tại của người hỏi), đánh số để trích dẫn.
const request = $('Validate Request').first().json;
const collected = $('Collect Candidates').first().json;
const response = $input.first().json;
const limit = request.config.maxContextChars;
if (response.statusCode === 401) {
  return [{ json: fail(422, 'GRANT_EXPIRED', 'Phiên hỏi đã hết hạn, vui lòng gửi lại câu hỏi') }];
}
if (response.statusCode !== 200) {
  return [{ json: fail(503, 'FILTER_FAILED', 'Không kiểm tra được quyền xem tài liệu với Server') }];
}
const allowed = new Map();
for (const source of response.body?.allowed ?? []) allowed.set(`${source.sourceType}:${Number(source.id)}`, source);
const order = [];
const sources = [];
let context = '';
for (const chunk of collected.chunks) {
  const key = `${chunk.sourceType}:${chunk.id}`;
  const permitted = allowed.get(key);
  if (!permitted) continue;
  const citeKey = `${key}:${chunk.page ?? ''}`;
  let number = order.indexOf(citeKey) + 1;
  if (number === 0) {
    if (order.length >= 8) continue;
    order.push(citeKey);
    number = order.length;
    sources.push({ sourceType: chunk.sourceType, id: chunk.id, page: chunk.page, score: chunk.score });
  }
  const title = String(permitted.title ?? 'Tài liệu').slice(0, 200);
  const block = `[${number}] ${title}${chunk.page ? ` (trang ${chunk.page})` : ''}\n${chunk.text}\n\n`;
  if (context.length + block.length > limit) break;
  context += block;
}
if (!context) {
  // Tài liệu được chọn nhưng chưa có đoạn nào trong Qdrant (chưa lập chỉ mục): đọc trực tiếp tệp.
  if (request.route === 'document' && !collected.chunks.some(chunk => chunk.sourceType === 'document' && chunk.id === request.source.id)) {
    return [{ json: { ok: true, fallbackFile: true } }];
  }
  if (request.route === 'document' || request.mode === 'DOCUMENTS') {
    return [{ json: { ok: true, direct: true, analysis: 'RAG', sources: [],
      answer: 'Mình không tìm thấy nội dung phù hợp trong những tài liệu bạn được phép xem. Bạn thử hỏi cụ thể hơn hoặc chọn tài liệu khác nhé.' } }];
  }
  return [{ json: { ok: true, context: '', analysis: 'CHAT', sources: [] } }];
}
return [{ json: { ok: true, context: context.trim(), analysis: 'RAG', sources } }];
