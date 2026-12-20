// Gom kết quả các lượt gọi model: đọc JSON (kể cả khi model bọc trong ```), chuẩn hóa, bỏ trùng, cắt đúng số lượng.
// Server kiểm tra lại toàn bộ trước khi lưu (LearningContentValidator).
const request = $('Validate Request').first().json;
const parts = $('Pick Sections').all().map(item => item.json);
const responses = $input.all().map(item => item.json);
const reply = (statusCode, body) => [{ json: { statusCode, response: { correlationId: request.correlationId, ...body } } }];
const failure = (statusCode, code, message) => reply(statusCode, { success: false, error: { code, message } });
if (responses.some(response => response.statusCode === 404)) {
  return failure(422, 'MODEL_NOT_FOUND', `Model ${request.model} chưa được cài trên máy AI`);
}

const parseJson = raw => {
  const text = String(raw ?? '').replace(/<think>[\s\S]*?<\/think>/gi, '').replace(/```(?:json)?/gi, '').trim();
  for (const [open, close] of [['{', '}'], ['[', ']']]) {
    const start = text.indexOf(open);
    const end = text.lastIndexOf(close);
    if (start < 0 || end <= start) continue;
    try { return JSON.parse(text.slice(start, end + 1)); } catch (error) { /* thử dạng khác */ }
  }
  return null;
};
const str = (value, max) => (typeof value === 'string' || typeof value === 'number' ? String(value).trim().slice(0, max) : '');
const key = value => value.toLowerCase().replace(/[\s\p{P}]+/gu, ' ').trim();
const LEVELS = ['EASY', 'MEDIUM', 'HARD'];
const level = value => (LEVELS.includes(String(value).toUpperCase()) ? String(value).toUpperCase() : undefined);
const pageOf = (value, part) => {
  const page = Number(value);
  if (Number.isInteger(page) && page >= 1 && (!part.pages.length || part.pages.includes(page))) return page;
  return part.pages.length === 1 ? part.pages[0] : null;
};

const seen = new Set();
const results = [];
let failed = 0;
let model = request.model;
responses.forEach((response, index) => {
  const part = parts[index] ?? { pages: [] };
  if (response.statusCode !== 200) { failed++; return; }
  model = response.body?.model ?? model;
  const parsed = parseJson(response.body?.message?.content);
  const list = Array.isArray(parsed) ? parsed
    : Array.isArray(parsed?.questions) ? parsed.questions : Array.isArray(parsed?.cards) ? parsed.cards : [];
  for (const raw of list) {
    if (!raw || typeof raw !== 'object') continue;
    if (request.kind === 'quiz') {
      const question = str(raw.question, 1000);
      const options = Array.isArray(raw.options) ? raw.options.map(option => str(option, 300)).filter(Boolean) : [];
      let correctIndex = Number.isInteger(raw.correctIndex) ? raw.correctIndex : null;
      // Một số model ghi đáp án dạng chữ cái hoặc nguyên văn lựa chọn.
      if (correctIndex == null && typeof raw.answer === 'string') {
        const letter = raw.answer.trim().toUpperCase();
        correctIndex = /^[A-F]$/.test(letter) ? letter.charCodeAt(0) - 65 : options.indexOf(raw.answer.trim());
      }
      if (!question || options.length < 2 || correctIndex == null || correctIndex < 0 || correctIndex >= options.length) continue;
      if (seen.has(key(question))) continue;
      seen.add(key(question));
      results.push({ question, options, correctIndex, explanation: str(raw.explanation, 2000),
        difficulty: level(raw.difficulty) ?? (request.difficulty === 'MIXED' ? 'MEDIUM' : request.difficulty),
        sourcePage: pageOf(raw.sourcePage, part) });
    } else {
      const front = str(raw.front, 500);
      const back = str(raw.back, 2000);
      if (!front || !back || seen.has(key(front))) continue;
      seen.add(key(front));
      results.push({ front, back, topic: str(raw.topic, 200) || request.topic || null,
        difficulty: level(raw.difficulty) ?? (request.difficulty === 'MIXED' ? 'MEDIUM' : request.difficulty),
        sourcePage: pageOf(raw.sourcePage, part) });
    }
  }
});
if (results.length === 0) {
  return failed > 0 ? failure(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi')
    : failure(422, 'NO_ITEMS', 'Model không tạo được nội dung hợp lệ, hãy thử lại hoặc đổi chủ đề');
}
const items = results.slice(0, request.count);
const coverage = parts[0]?.coverage ?? null;
return reply(200, { success: true, [request.kind === 'quiz' ? 'questions' : 'cards']: items, model, coverage,
  requested: request.count, returned: items.length, failedCalls: failed });
