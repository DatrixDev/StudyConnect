// Chia nội dung theo trang thành đoạn có chồng lấn; mỗi item đầu ra là một lô để tạo embedding.
const request = $('Validate Ingest').first().json;
const response = $input.first().json;
const CHUNK = 1200;
const OVERLAP = 200;
const BATCH = 16;
const MAX_CHUNKS = 2000;
const failure = (statusCode, code, message) => [{ json: { ok: false, statusCode, error: { code, message } } }];
if (!Number.isInteger(response.statusCode) || response.statusCode >= 500 && !response.body?.error) {
  return failure(503, 'EXTRACTOR_UNAVAILABLE', 'Dịch vụ đọc tài liệu chưa sẵn sàng');
}
if (response.statusCode !== 200 || response.body?.success !== true) {
  return failure(422, response.body?.error?.code ?? 'EXTRACT_FAILED',
    String(response.body?.error?.message ?? 'Không đọc được nội dung tài liệu').slice(0, 300));
}
const split = text => {
  const parts = [];
  let start = 0;
  while (start < text.length) {
    let end = Math.min(text.length, start + CHUNK);
    if (end < text.length) {
      // Cắt ở ranh giới đoạn/câu gần nhất để đoạn văn dễ đọc khi trích dẫn.
      const window = text.slice(start + Math.floor(CHUNK * 0.6), end);
      const cut = Math.max(window.lastIndexOf('\n\n'), window.lastIndexOf('. '), window.lastIndexOf('\n'));
      if (cut > 0) end = start + Math.floor(CHUNK * 0.6) + cut + 1;
    }
    const part = text.slice(start, end).trim();
    if (part) parts.push(part);
    if (end >= text.length) break;
    start = Math.max(end - OVERLAP, start + 1);
  }
  return parts;
};
const chunks = [];
let truncated = response.body.truncated === true;
for (const page of response.body.pages ?? []) {
  for (const text of split(String(page?.text ?? ''))) {
    if (chunks.length >= MAX_CHUNKS) { truncated = true; break; }
    chunks.push({ index: chunks.length, page: Number(page.page) || null, ocr: page.ocr === true, text });
  }
}
if (chunks.length === 0) return failure(422, 'NO_TEXT', 'Tài liệu không có nội dung chữ để lập chỉ mục');
const stats = { pages: Number(response.body.pageCount) || (response.body.pages ?? []).length,
  ocrPages: Number(response.body.ocrPages) || 0, characters: Number(response.body.characters) || 0, truncated };
const batches = [];
for (let i = 0; i < chunks.length; i += BATCH) {
  batches.push({ json: { ok: true, batch: chunks.slice(i, i + BATCH), stats, total: chunks.length } });
}
return batches;
