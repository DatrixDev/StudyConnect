// Kết quả extractor -> ngữ cảnh có đánh dấu trang. OCR được ghi nhận để Client phân biệt với Vision.
const request = $('Validate Request').first().json;
const response = $input.first().json;
const limit = request.config.maxContextChars;
if (!Number.isInteger(response.statusCode) || response.statusCode >= 500 && !response.body?.error) {
  // Không kết nối được extractor: lỗi tạm thời, Server được phép thử lại.
  return [{ json: fail(503, 'EXTRACTOR_UNAVAILABLE', 'Dịch vụ đọc tài liệu chưa sẵn sàng') }];
}
if (response.statusCode !== 200 || response.body?.success !== true) {
  // Lỗi do tệp hoặc do máy AI thiếu OCR/LibreOffice: thử lại không giúp được, báo rõ cho người dùng.
  const message = response.body?.error?.message ?? 'Không đọc được nội dung tệp';
  return [{ json: fail(422, response.body?.error?.code ?? 'EXTRACT_FAILED', String(message).slice(0, 300)) }];
}
const pages = Array.isArray(response.body.pages) ? response.body.pages : [];
let context = '';
for (const page of pages) {
  if (!page?.text) continue;
  const block = `[Trang ${page.page}]\n${page.text}\n\n`;
  if (context.length + block.length > limit) {
    context += block.slice(0, Math.max(0, limit - context.length));
    break;
  }
  context += block;
}
return [{ json: { ok: true, context: context.trim(), analysis: response.body.analysis === 'OCR' ? 'OCR' : 'FILE',
  truncated: response.body.truncated === true || context.length >= limit, pageCount: response.body.pageCount ?? pages.length } }];
