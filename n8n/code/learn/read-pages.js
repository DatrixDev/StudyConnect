// Kết quả extractor -> danh sách trang đầy đủ cho tóm tắt/tạo đề. OCR được đếm riêng để báo cho người dùng.
const response = $input.first().json;
const MAX_TOTAL = 400000;
if (!Number.isInteger(response.statusCode) || response.statusCode >= 500 && !response.body?.error) {
  return [{ json: fail(503, 'EXTRACTOR_UNAVAILABLE', 'Dịch vụ đọc tài liệu chưa sẵn sàng') }];
}
if (response.statusCode !== 200 || response.body?.success !== true) {
  const message = response.body?.error?.message ?? 'Không đọc được nội dung tệp';
  return [{ json: fail(422, response.body?.error?.code ?? 'EXTRACT_FAILED', String(message).slice(0, 300)) }];
}
const pages = [];
let characters = 0;
let truncated = response.body.truncated === true;
for (const [index, page] of (Array.isArray(response.body.pages) ? response.body.pages : []).entries()) {
  const text = String(page?.text ?? '').trim();
  if (!text) continue;
  if (characters + text.length > MAX_TOTAL) { truncated = true; break; }
  pages.push({ page: Number(page.page) || index + 1, text, ocr: page.ocr === true });
  characters += text.length;
}
if (pages.length === 0) return [{ json: fail(422, 'NO_TEXT', 'Tài liệu không có nội dung chữ để xử lý') }];
const ocrPages = pages.filter(page => page.ocr).length;
return [{ json: { ok: true, pages, pageCount: Number(response.body.pageCount) || pages.length, ocrPages, characters,
  truncated, analysis: ocrPages > 0 || response.body.analysis === 'OCR' ? 'OCR' : 'FILE' } }];
