// Gom ghi chú từng phần. Ghi chú vừa một lần đọc thì viết bản cuối; dài quá thì chia nhóm để gộp thêm một bước.
const request = $('Validate Request').first().json;
const sections = $('Plan Sections').all().map(item => item.json);
const responses = $input.all().map(item => item.json);
const GROUP_CHARS = charBudget(request, MERGE_TOKENS);
const FINAL_CHARS = charBudget(request, FINAL_TOKENS);

if (responses.some(response => response.statusCode === 404)) {
  return [{ json: fail(422, 'MODEL_NOT_FOUND', `Model ${request.model} chưa được cài trên máy AI`) }];
}
const notes = [];
const failedPages = new Set();
sections.forEach((section, index) => {
  const response = responses[index] ?? {};
  const text = response.statusCode === 200 ? stripThinking(response.body?.message?.content) : '';
  if (text) notes.push({ section, text: text.slice(0, 6000) });
  else section.pages.forEach(page => failedPages.add(page));
});
// Quá nhiều phần lỗi thì báo lỗi tạm thời để Server thử lại, thay vì trả bản tóm tắt thiếu nhiều.
if (notes.length === 0 || notes.length < sections.length * 0.8) {
  return [{ json: fail(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi khi đọc tài liệu') }];
}
// Trang thuộc phần model không trả lời được tính là chưa đọc.
const coverage = coverageOf($('Read Pages').first().json, [...sections[0].missingPages, ...failedPages], notes.length);

const blocks = notes.map(note => `### Phần ${note.section.index} (trang ${note.section.fromPage}–${note.section.toPage})\n${note.text}`);
const total = blocks.reduce((sum, block) => sum + block.length + 2, 0);
if (total <= FINAL_CHARS) {
  return [{ json: { ok: true, stage: 'final', model: request.model, numPredict: FINAL_TOKENS, coverage,
    messages: summaryFinalMessages(request, blocks.join('\n\n'), false) } }];
}
const groups = [];
for (const block of blocks) {
  const last = groups[groups.length - 1];
  if (last && last.length + block.length + 2 <= GROUP_CHARS) groups[groups.length - 1] = `${last}\n\n${block}`;
  else groups.push(block);
}
return groups.map((text, index) => ({ json: { ok: true, stage: 'group', model: request.model, numPredict: MERGE_TOKENS, coverage,
  messages: summaryMergeMessages(request, { index: index + 1, total: groups.length, text }) } }));
