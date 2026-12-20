// Chia tài liệu thành các phần để tóm tắt từng phần (bước "map"). Tài liệu ngắn thì viết bản cuối ngay.
// Không lấy vài đoạn rồi coi như đã tóm tắt cả tài liệu: mọi trang đều được đọc, trừ khi vượt giới hạn tài nguyên;
// khi đó phạm vi đã đọc được báo thật qua coverage.
const request = $('Validate Request').first().json;
const read = $input.first().json;
const SINGLE_PASS = charBudget(request, FINAL_TOKENS);
const MAX_SECTION = Math.min(16000, charBudget(request, NOTE_TOKENS));
const MIN_SECTION = Math.min(6000, MAX_SECTION);
const MAX_SECTIONS = 24;

// Mỗi khối là một trang (trang quá dài thì tách), luôn kèm số trang để bản tóm tắt dẫn đúng trang.
const blocks = [];
for (const page of read.pages) {
  const header = `[Trang ${page.page}]\n`;
  const room = MAX_SECTION - header.length;
  for (let start = 0; start < page.text.length; start += room) {
    blocks.push({ page: page.page, text: header + page.text.slice(start, start + room) });
  }
}
const total = blocks.reduce((sum, block) => sum + block.text.length + 2, 0);
if (total <= SINGLE_PASS) {
  return [{ json: { ok: true, stage: 'final', model: request.model, numPredict: FINAL_TOKENS, missingPages: [],
    coverage: coverageOf(read, [], 1),
    messages: summaryFinalMessages(request, blocks.map(block => block.text).join('\n\n'), true) } }];
}

// Ghép các trang liền nhau thành phần không quá `size` ký tự; dừng khi đủ MAX_SECTIONS phần.
const pack = size => {
  const sections = [];
  let current = null;
  let included = 0;
  for (const block of blocks) {
    if (current && current.text.length + block.text.length + 2 > size) {
      sections.push(current);
      current = null;
    }
    if (!current) {
      if (sections.length >= MAX_SECTIONS) break;
      current = { text: '', pages: [] };
    }
    current.text += (current.text ? '\n\n' : '') + block.text;
    if (!current.pages.includes(block.page)) current.pages.push(block.page);
    included++;
  }
  if (current) sections.push(current);
  return { sections, included };
};
// Phần càng lớn khi tài liệu càng dài: tăng dần kích thước tới khi đọc được hết (hoặc chạm MAX_SECTION),
// để số lần gọi model có giới hạn mà không bỏ trang.
let size = Math.min(MAX_SECTION, Math.max(MIN_SECTION, Math.ceil(total / MAX_SECTIONS)));
let packed = pack(size);
while (packed.included < blocks.length && size < MAX_SECTION) {
  size = Math.min(MAX_SECTION, Math.ceil(size * 1.15));
  packed = pack(size);
}
const { sections, included } = packed;

// Trang có khối chưa được đưa vào phần nào (vượt giới hạn) là trang chưa đọc.
const missingPages = [...new Set(blocks.slice(included).map(block => block.page))];
const coverage = coverageOf(read, missingPages, sections.length);
return sections.map((section, index) => {
  const info = { index: index + 1, total: sections.length, fromPage: section.pages[0],
    toPage: section.pages[section.pages.length - 1], text: section.text };
  return { json: { ok: true, stage: 'section', index: info.index, total: info.total, pages: section.pages,
    fromPage: info.fromPage, toPage: info.toPage, model: request.model, numPredict: NOTE_TOKENS, missingPages, coverage,
    messages: summaryNoteMessages(request, info) } };
});
