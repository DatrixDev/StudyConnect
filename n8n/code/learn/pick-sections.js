// Chọn nội dung cho từng lượt gọi model: tài liệu được chia phần và lấy mẫu đều từ đầu tới cuối (không chỉ trang đầu),
// số câu/thẻ chia đều cho các phần. Hội thoại và chủ đề dùng một phần duy nhất.
const request = $('Validate Request').first().json;
// Mỗi lượt tối đa 8 câu/thẻ (~2.500 token đầu ra); phần nội dung chiếm phần ngữ cảnh còn lại.
const MAX_PER_CALL = 8;
const OUTPUT_TOKENS = 3072;
const PART_CHARS = Math.max(2500, Math.min(6000, Math.floor((request.config.numCtx - OUTPUT_TOKENS - 900) * 2.2)));
const MAX_PARTS = 6;

let pages = [];
let read = null;
if (request.route === 'document' || request.route === 'file') {
  read = $input.first().json;
  pages = read.pages;
  if (request.pageFrom || request.pageTo) {
    const from = request.pageFrom ?? 1;
    const to = request.pageTo ?? Number.MAX_SAFE_INTEGER;
    pages = pages.filter(page => page.page >= from && page.page <= to);
    if (pages.length === 0) return [{ json: fail(422, 'PAGE_RANGE_EMPTY', 'Khoảng trang đã chọn không có nội dung chữ') }];
  }
} else if (request.route === 'text') {
  pages = [{ page: null, text: request.text }];
}

// Các phần liền nhau, mỗi phần tối đa PART_CHARS ký tự, giữ nhãn trang.
const chunks = [];
let current = null;
for (const page of pages) {
  const label = page.page ? `[Trang ${page.page}]\n` : '';
  for (let start = 0; start < page.text.length; start += PART_CHARS - label.length) {
    const text = label + page.text.slice(start, start + PART_CHARS - label.length);
    if (current && current.text.length + text.length + 2 > PART_CHARS) { chunks.push(current); current = null; }
    if (!current) current = { text: '', pages: [] };
    current.text += (current.text ? '\n\n' : '') + text;
    if (page.page && !current.pages.includes(page.page)) current.pages.push(page.page);
  }
}
if (current) chunks.push(current);

let chosen = chunks;
if (chunks.length > MAX_PARTS) {
  chosen = Array.from({ length: MAX_PARTS }, (_, i) => chunks[Math.round(i * (chunks.length - 1) / (MAX_PARTS - 1))]);
}
if (chosen.length === 0) chosen = [{ text: '', pages: [] }];
if (chosen.length > request.count) chosen = chosen.slice(0, request.count);

// Chia số lượng: mỗi phần ít nhất 1; hỏi dư một chút để bù câu bị loại khi kiểm tra.
const share = chosen.map((_, i) => Math.floor(request.count / chosen.length) + (i < request.count % chosen.length ? 1 : 0));
const items = [];
chosen.forEach((chunk, index) => {
  const want = share[index] + (share[index] >= 3 ? 1 : 0);
  const batches = Math.ceil(want / MAX_PER_CALL);
  for (let batch = 1; batch <= batches; batch++) {
    const ask = Math.min(MAX_PER_CALL, want - (batch - 1) * MAX_PER_CALL);
    const part = { index: index + 1, batch, batches, ask, text: chunk.text,
      fromPage: chunk.pages[0] ?? null, toPage: chunk.pages[chunk.pages.length - 1] ?? null };
    items.push({ json: { ok: true, part: part.index, ask, pages: chunk.pages, model: request.model, numPredict: OUTPUT_TOKENS,
      format: request.kind === 'quiz' ? QUIZ_SCHEMA : CARDS_SCHEMA, messages: generateMessages(request, part) } });
  }
});
const pagesUsed = [...new Set(chosen.flatMap(chunk => chunk.pages))].length;
const coverage = read
  ? { pagesTotal: read.pageCount, pagesUsed, parts: chosen.length, ocrPages: read.ocrPages, truncated: read.truncated === true }
  : { pagesTotal: null, pagesUsed: 0, parts: chosen.length, ocrPages: 0, truncated: false };
for (const item of items) item.json.coverage = coverage;
return items;
