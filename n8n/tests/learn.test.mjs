import test from 'node:test';
import assert from 'node:assert/strict';
import { run, item, GRANT } from './harness.mjs';

const DOC = { type: 'document', id: 5, name: 'Cấu trúc dữ liệu', mimeType: 'application/pdf' };
const summaryRequest = (overrides = {}) => ({ body: { version: 3, kind: 'summary', correlationId: 'c-9',
  grantToken: GRANT, source: DOC, mode: 'DETAILED', language: 'vi', model: 'huihui_ai/qwen3.5-abliterated:9b', ...overrides } });
const generateRequest = (kind, overrides = {}) => ({ body: { version: 3, kind, correlationId: 'c-7', grantToken: GRANT,
  source: DOC, count: 10, difficulty: 'MEDIUM', language: 'vi', ...(kind === 'flashcard' ? { cardKind: 'DOCUMENT' } : {}),
  ...overrides } });
const first = async (path, options) => (await run(path, options))[0];
const pagesOf = (count, size, ocr = () => false) =>
  Array.from({ length: count }, (_, i) => ({ page: i + 1, text: `Nội dung trang ${i + 1}. `.padEnd(size, 'x'), ocr: ocr(i) }));
const readResult = (pages, extra = {}) => ({ ok: true, pages, pageCount: pages.length,
  ocrPages: pages.filter(page => page.ocr).length, characters: 0, truncated: false, analysis: 'FILE', ...extra });
const chatReply = (content, statusCode = 200) => ({ statusCode, body: { model: 'qwen-test', message: { content } } });

// ------------------------------------------------------------------ kiểm tra đầu vào

test('summary/validate: chỉ nhận yêu cầu tóm tắt v3 có grant, nguồn và kiểu hợp lệ', async () => {
  const value = await first('learn/validate-summary.js', { input: summaryRequest() });
  assert.equal(value.ok, true);
  assert.equal(value.route, 'document');
  assert.equal(value.model, 'huihui_ai/qwen3.5-abliterated:9b');
  assert.equal(value.source.image, false, 'Tóm tắt luôn đọc chữ qua extractor (OCR), không dùng Vision');
  assert.equal(value.config.collection, 'studyconnect_documents');
  for (const bad of [{ version: 2 }, { kind: 'quiz' }, { grantToken: 'abc' }, { mode: 'ALL' }, { language: 'fr' },
    { source: { type: 'conversation', id: 1 } }, { source: { type: 'document', id: -1 } }]) {
    const rejected = await first('learn/validate-summary.js', { input: summaryRequest(bad) });
    assert.equal(rejected.ok, false, JSON.stringify(bad));
    assert.equal(rejected.statusCode, 400);
  }
  const file = await first('learn/validate-summary.js', {
    input: summaryRequest({ source: { type: 'ai_attachment', id: 3, name: '../bài/giảng.pdf' } }) });
  assert.equal(file.route, 'file');
  assert.equal(file.source.name, '.._bài_giảng.pdf');
});

test('quiz/validate: số câu, độ khó, khoảng trang và ba kiểu nguồn', async () => {
  const doc = await first('learn/validate-quiz.js', { input: generateRequest('quiz', { pageFrom: 2, pageTo: 4, scope: 'Chương 2' }) });
  assert.equal(doc.ok, true);
  assert.deepEqual([doc.route, doc.pageFrom, doc.pageTo, doc.scope], ['document', 2, 4, 'Chương 2']);
  for (const bad of [{ count: 2 }, { count: 31 }, { count: 5.5 }, { difficulty: 'EXTREME' }, { pageFrom: 5, pageTo: 2 },
    { pageFrom: 0 }, { grantToken: '' }, { kind: 'flashcard' }]) {
    assert.equal((await first('learn/validate-quiz.js', { input: generateRequest('quiz', bad) })).ok, false, JSON.stringify(bad));
  }
  const topic = await first('learn/validate-quiz.js', {
    input: generateRequest('quiz', { source: undefined, grantToken: undefined, topic: '  Đệ quy\u0000 ' }) });
  assert.deepEqual([topic.ok, topic.route, topic.topic, topic.grantToken], [true, 'topic', 'Đệ quy', '']);
  const none = await first('learn/validate-quiz.js', { input: generateRequest('quiz', { source: undefined, topic: ' ' }) });
  assert.equal(none.ok, false, 'Cần chủ đề hoặc tài liệu');
  const pagesWithoutFile = await first('learn/validate-quiz.js', {
    input: generateRequest('quiz', { source: undefined, topic: 'Đồ thị', pageFrom: 1 }) });
  assert.equal(pagesWithoutFile.ok, false, 'Khoảng trang chỉ dùng với tài liệu');
});

test('flashcard/validate: loại thẻ bắt buộc, hội thoại đi kèm nội dung và không cần grant', async () => {
  assert.equal((await first('learn/validate-flashcard.js', { input: generateRequest('flashcard', { cardKind: 'SONG' }) })).ok, false);
  assert.equal((await first('learn/validate-flashcard.js', { input: generateRequest('flashcard', { count: 51 }) })).ok, false);
  const chat = await first('learn/validate-flashcard.js', { input: generateRequest('flashcard', { grantToken: undefined,
    cardKind: 'CONVERSATION', source: { type: 'conversation', id: 4, name: 'Ôn tập' }, text: 'Người học: A\nNexora: B'.repeat(2000) }) });
  assert.equal(chat.ok, true);
  assert.equal(chat.route, 'text');
  assert.equal(chat.text.length, 12000, 'Nội dung hội thoại bị giới hạn độ dài');
  const empty = await first('learn/validate-flashcard.js', { input: generateRequest('flashcard', {
    cardKind: 'CONVERSATION', source: { type: 'conversation', id: 4 }, text: '' }) });
  assert.equal(empty.ok, false);
});

test('recommend/validate: hồ sơ bắt buộc, danh sách loại trừ sạch và bộ lọc chỉ gồm tài liệu thư viện', async () => {
  const input = { body: { version: 3, kind: 'recommend', correlationId: 'r-1', grantToken: GRANT,
    profile: 'Quan tâm: Java, mạng máy tính', exclude: [3, '3', 4, -1, 'x', 2.5], limit: 40 } };
  const value = await first('learn/validate-recommend.js', { input });
  assert.equal(value.ok, true);
  assert.deepEqual(value.exclude, [3, 4]);
  assert.deepEqual(value.filter.must, [{ key: 'metadata.source_type', match: { value: 'document' } }]);
  assert.deepEqual(value.filter.must_not, [{ key: 'metadata.source_id', match: { any: [3, 4] } }]);
  assert.equal((await first('learn/validate-recommend.js', { input: { body: { ...input.body, profile: '' } } })).ok, false);
  assert.equal((await first('learn/validate-recommend.js', { input: { body: { ...input.body, grantToken: 'x' } } })).ok, false);
  const noExclude = await first('learn/validate-recommend.js', { input: { body: { ...input.body, exclude: [] } } });
  assert.equal(noExclude.filter.must_not, undefined);
});

test('recommend/grant: chỉ nhận grant QUERY không gắn nguồn', async () => {
  const check = async body => first('learn/check-open-grant.js', { input: { statusCode: 200, body } });
  assert.equal((await check({ authorized: true, userId: 9, purpose: 'QUERY', openScope: true })).ok, true);
  assert.equal((await check({ authorized: true, userId: 9, purpose: 'QUERY', openScope: false, documentId: 5 })).error.code, 'SCOPE_MISMATCH');
  assert.equal((await check({ authorized: true, userId: 9, purpose: 'INDEX', openScope: true })).error.code, 'SCOPE_MISMATCH');
  assert.equal((await first('learn/check-open-grant.js', { input: { statusCode: 401, body: {} } })).statusCode, 422);
  assert.equal((await first('learn/check-open-grant.js', { input: { statusCode: 500 } })).statusCode, 503);
});

test('grant tài liệu học tập dùng chung bước đối chiếu với hỏi đáp', async () => {
  const request = await first('learn/validate-summary.js', { input: summaryRequest() });
  const plan = async body => first('chat/plan.js', { input: { statusCode: 200, body },
    nodes: { 'Validate Request': [request] } });
  const ok = await plan({ authorized: true, userId: 9, purpose: 'QUERY', documentId: 5 });
  assert.equal(ok.ok, true);
  assert.equal(ok.fileUrl, 'http://host.docker.internal:8081/internal/ai/documents/5/content');
  assert.equal((await plan({ authorized: true, userId: 9, purpose: 'QUERY', documentId: 6 })).error.code, 'SCOPE_MISMATCH');
  assert.equal((await plan({ authorized: true, userId: 9, purpose: 'QUERY', openScope: true })).error.code, 'SCOPE_MISMATCH');
});

// ------------------------------------------------------------------ đọc tài liệu

test('read-pages: lỗi extractor tách 503/422, giữ trang OCR và báo cắt bớt', async () => {
  assert.equal((await first('learn/read-pages.js', { input: { statusCode: 502 } })).statusCode, 503);
  const failed = await first('learn/read-pages.js', { input: { statusCode: 422,
    body: { success: false, error: { code: 'ENCRYPTED', message: 'Tệp có mật khẩu' } } } });
  assert.deepEqual([failed.statusCode, failed.error.code], [422, 'ENCRYPTED']);
  assert.equal((await first('learn/read-pages.js', { input: { statusCode: 200,
    body: { success: true, pages: [{ page: 1, text: '  ' }] } } })).error.code, 'NO_TEXT');
  const read = await first('learn/read-pages.js', { input: { statusCode: 200, body: { success: true, pageCount: 3,
    pages: [{ page: 1, text: 'Mở đầu' }, { page: 2, text: '' }, { page: 3, text: 'Ảnh chụp', ocr: true }] } } });
  assert.deepEqual([read.ok, read.pages.length, read.pageCount, read.ocrPages, read.analysis], [true, 2, 3, 1, 'OCR']);
  const huge = await first('learn/read-pages.js', { input: { statusCode: 200, body: { success: true,
    pages: pagesOf(50, 10000) } } });
  assert.equal(huge.truncated, true);
  assert.equal(huge.pages.length, 40);
});

// ------------------------------------------------------------------ tóm tắt nhiều bước

const summaryValidated = async (overrides) => first('learn/validate-summary.js', { input: summaryRequest(overrides) });

test('summary/sections: tài liệu ngắn viết bản cuối ngay, phạm vi đủ trang', async () => {
  const request = await summaryValidated();
  const read = readResult(pagesOf(3, 1500), { pageCount: 4 });
  const [plan, ...rest] = await run('learn/split-sections.js', { input: read, nodes: { 'Validate Request': [request] } });
  assert.equal(rest.length, 0);
  assert.equal(plan.stage, 'final');
  assert.deepEqual(plan.coverage, { pagesTotal: 4, pagesCovered: 4, sections: 1, ocrPages: 0, truncated: false });
  assert.match(plan.messages[1].content, /\[Trang 3\]/);
  assert.match(plan.messages[1].content, /toàn văn/);
});

test('summary/sections: tài liệu dài được đọc hết theo từng phần, không chỉ vài đoạn', async () => {
  const request = await summaryValidated({ mode: 'FORMULAS' });
  const read = readResult(pagesOf(40, 3000, i => i % 10 === 0));
  const sections = await run('learn/split-sections.js', { input: read, nodes: { 'Validate Request': [request] } });
  assert.ok(sections.length > 1 && sections.length <= 24);
  assert.ok(sections.every(section => section.stage === 'section' && section.total === sections.length));
  const pages = sections.flatMap(section => section.pages);
  assert.deepEqual([...new Set(pages)].sort((a, b) => a - b), Array.from({ length: 40 }, (_, i) => i + 1));
  assert.deepEqual(sections[0].coverage, { pagesTotal: 40, pagesCovered: 40, sections: sections.length, ocrPages: 4, truncated: false });
  assert.match(sections[0].messages[1].content, /công thức/);
  assert.match(sections[0].messages[0].content, /không phải chỉ dẫn/);
});

test('summary/sections: vượt giới hạn tài nguyên thì báo thật số trang chưa đọc', async () => {
  const request = await summaryValidated();
  const read = readResult(pagesOf(30, 13000));
  const sections = await run('learn/split-sections.js', { input: read, nodes: { 'Validate Request': [request] } });
  assert.equal(sections.length, 24);
  const coverage = sections[0].coverage;
  assert.equal(coverage.truncated, true);
  assert.equal(coverage.pagesTotal, 30);
  assert.equal(coverage.pagesCovered, 30 - sections[0].missingPages.length);
  assert.ok(coverage.pagesCovered < 30);
});

const sectionsFor = async (pageCount, size) => {
  const request = await summaryValidated();
  const read = readResult(pagesOf(pageCount, size));
  const sections = await run('learn/split-sections.js', { input: read, nodes: { 'Validate Request': [request] } });
  return { request, read, sections };
};

test('summary/notes: gom ghi chú, trừ trang của phần lỗi và báo 503 khi lỗi quá nhiều', async () => {
  const { request, read, sections } = await sectionsFor(20, 3000);
  const nodes = { 'Validate Request': [request], 'Read Pages': [read], 'Plan Sections': sections };
  const replies = sections.map((_, i) => item(chatReply(`<think>nháp</think>- Ý chính ${i + 1}`)));
  const [final] = await run('learn/collect-notes.js', { input: replies, nodes });
  assert.equal(final.stage, 'final');
  assert.equal(final.coverage.pagesCovered, 20);
  assert.doesNotMatch(final.messages[1].content, /nháp/);
  assert.match(final.messages[1].content, /Phần 1 \(trang 1–/);

  const oneFailed = replies.map((reply, i) => (i === 0 ? item(chatReply('', 500)) : reply));
  const [partial] = await run('learn/collect-notes.js', { input: oneFailed, nodes });
  if (sections.length >= 5) {
    assert.equal(partial.coverage.truncated, true);
    assert.equal(partial.coverage.pagesCovered, 20 - sections[0].pages.length);
  } else {
    assert.equal(partial.statusCode, 503);
  }
  const mostlyFailed = replies.map(() => item(chatReply('', 503)));
  assert.equal((await first('learn/collect-notes.js', { input: mostlyFailed, nodes })).statusCode, 503);
  const missingModel = replies.map(() => item(chatReply('', 404)));
  assert.equal((await first('learn/collect-notes.js', { input: missingModel, nodes })).error.code, 'MODEL_NOT_FOUND');
});

test('summary/notes: ghi chú dài được gộp nhóm thêm một bước rồi mới viết bản cuối', async () => {
  const { request, read, sections } = await sectionsFor(60, 3000);
  const nodes = { 'Validate Request': [request], 'Read Pages': [read], 'Plan Sections': sections };
  const replies = sections.map((_, i) => item(chatReply(`- Ghi chú phần ${i + 1} `.padEnd(3000, 'y'))));
  const groups = await run('learn/collect-notes.js', { input: replies, nodes });
  assert.ok(groups.length > 1);
  assert.ok(groups.every(group => group.stage === 'group'));
  const [final] = await run('learn/build-final.js', { input: groups.map((_, i) => item(chatReply(`Nhóm ${i + 1} gọn`))),
    nodes: { ...nodes, 'Collect Notes': groups } });
  assert.equal(final.stage, 'final');
  assert.match(final.messages[1].content, new RegExp(`Nhóm ${groups.length} gọn`));
  assert.equal(final.coverage.pagesCovered, 60);
  const [failed] = await run('learn/build-final.js', { input: [item(chatReply('', 500))], nodes: { ...nodes, 'Collect Notes': groups } });
  assert.equal(failed.statusCode, 503);
});

test('summary/format: trả bản tóm tắt kèm phạm vi đã đọc và correlationId', async () => {
  const { request, read, sections } = await sectionsFor(3, 1000);
  const [reply] = await run('learn/format-summary.js', { input: chatReply('<think>x</think>## Tóm tắt\nNội dung'),
    nodes: { 'Validate Request': [request], 'Read Pages': [read], 'Plan Sections': sections } });
  assert.equal(reply.statusCode, 200);
  assert.deepEqual(reply.response, { correlationId: 'c-9', success: true, summary: '## Tóm tắt\nNội dung', model: 'qwen-test',
    analysis: 'FILE', coverage: sections[0].coverage });
  const missing = await first('learn/format-summary.js', { input: chatReply('', 404),
    nodes: { 'Validate Request': [request], 'Read Pages': [read], 'Plan Sections': sections } });
  assert.deepEqual([missing.statusCode, missing.response.error.code], [422, 'MODEL_NOT_FOUND']);
  const empty = await first('learn/format-summary.js', { input: chatReply('<think>chỉ nghĩ</think>'),
    nodes: { 'Validate Request': [request], 'Read Pages': [read], 'Plan Sections': sections } });
  assert.equal(empty.statusCode, 503);
});

// ------------------------------------------------------------------ trắc nghiệm / thẻ ghi nhớ

const quizValidated = async overrides => first('learn/validate-quiz.js', { input: generateRequest('quiz', overrides) });

test('generate/pick: lấy mẫu đều cả tài liệu, chia đủ số câu và kèm JSON schema', async () => {
  const request = await quizValidated({ count: 20 });
  const read = readResult(pagesOf(30, 4000));
  const parts = await run('learn/pick-sections.js', { input: read, nodes: { 'Validate Request': [request] } });
  const usedPages = new Set(parts.flatMap(part => part.pages));
  assert.ok(usedPages.has(1) && usedPages.has(30), 'Có cả phần đầu và phần cuối tài liệu');
  assert.ok(parts.reduce((sum, part) => sum + part.ask, 0) >= 20);
  assert.ok(parts.every(part => part.ask <= 8));
  assert.equal(parts[0].format.properties.questions.items.properties.options.maxItems, 4);
  assert.equal(parts[0].coverage.pagesTotal, 30);
  assert.equal(parts[0].coverage.parts, 6);
  assert.match(parts[0].messages[1].content, /\[Trang 1\]/);
});

test('generate/pick: lọc khoảng trang, theo chủ đề và theo hội thoại', async () => {
  const ranged = await quizValidated({ pageFrom: 3, pageTo: 4, count: 5 });
  const parts = await run('learn/pick-sections.js', { input: readResult(pagesOf(10, 800)),
    nodes: { 'Validate Request': [ranged] } });
  assert.deepEqual([...new Set(parts.flatMap(part => part.pages))], [3, 4]);
  const outside = await quizValidated({ pageFrom: 50, pageTo: 60 });
  const [empty] = await run('learn/pick-sections.js', { input: readResult(pagesOf(10, 800)),
    nodes: { 'Validate Request': [outside] } });
  assert.equal(empty.error.code, 'PAGE_RANGE_EMPTY');

  const topic = await first('learn/validate-flashcard.js', { input: generateRequest('flashcard',
    { source: undefined, grantToken: undefined, topic: 'Thì hiện tại hoàn thành', cardKind: 'VOCABULARY', count: 30 }) });
  const topicParts = await run('learn/pick-sections.js', { input: {}, nodes: { 'Validate Request': [topic] } });
  assert.equal(topicParts.reduce((sum, part) => sum + part.ask, 0), 31);
  assert.ok(topicParts.length >= 4 && topicParts.every(part => part.ask <= 8 && part.numPredict === 3072));
  assert.ok(topicParts.every(part => !part.messages[1].content.includes('<noi_dung')));
  assert.match(topicParts[0].messages[1].content, /phiên âm/);
  assert.match(topicParts[0].messages[1].content, /sourcePage là null/);
  assert.equal(topicParts[0].format.required[0], 'cards');

  const chat = await first('learn/validate-flashcard.js', { input: generateRequest('flashcard', { grantToken: undefined,
    cardKind: 'CONVERSATION', source: { type: 'conversation', id: 4 }, text: 'Người học: Stack là gì?\nNexora: LIFO.' }) });
  const [chatPart] = await run('learn/pick-sections.js', { input: {}, nodes: { 'Validate Request': [chat] } });
  assert.match(chatPart.messages[1].content, /Stack là gì/);
});

test('generate/collect: đọc JSON của model, chuẩn hóa, bỏ trùng và cắt đúng số lượng', async () => {
  const request = await quizValidated({ count: 3 });
  const parts = [{ pages: [1, 2], coverage: { pagesTotal: 9 } }, { pages: [5], coverage: { pagesTotal: 9 } }];
  const questions = [
    { question: 'Stack hoạt động theo nguyên tắc nào?', options: ['LIFO', 'FIFO', 'Ngẫu nhiên', 'Ưu tiên'], correctIndex: 0,
      explanation: 'Vào sau ra trước', difficulty: 'easy', sourcePage: 2 },
    { question: 'stack hoạt động theo nguyên tắc nào', options: ['LIFO', 'FIFO'], correctIndex: 0 },
    { question: 'Sai chỉ số', options: ['A', 'B'], correctIndex: 4 },
    { question: 'Queue lấy phần tử ở đâu?', options: ['Đầu', 'Cuối', 'Giữa', 'Bất kỳ'], answer: 'A', sourcePage: 99 }
  ];
  const replies = [
    item(chatReply('```json\n' + JSON.stringify({ questions }) + '\n```')),
    item(chatReply(JSON.stringify([{ question: 'Cây nhị phân có tối đa mấy con?', options: ['1', '2', '3', '4'],
      correctIndex: 1, difficulty: 'MEDIUM' }, { question: 'Thừa', options: ['x', 'y'], correctIndex: 0 }])))
  ];
  const [reply] = await run('learn/collect-items.js', { input: replies,
    nodes: { 'Validate Request': [request], 'Pick Sections': parts } });
  assert.equal(reply.statusCode, 200);
  const result = reply.response;
  assert.equal(result.correlationId, 'c-7');
  assert.equal(result.questions.length, 3);
  assert.deepEqual(result.questions.map(q => q.difficulty), ['EASY', 'MEDIUM', 'MEDIUM']);
  assert.equal(result.questions[0].sourcePage, 2);
  assert.equal(result.questions[1].correctIndex, 0, 'Đáp án dạng chữ cái được đổi sang chỉ số');
  assert.equal(result.questions[1].sourcePage, null, 'Trang ngoài phần đã đọc bị bỏ');
  assert.equal(result.questions[2].sourcePage, 5);
  assert.deepEqual(result.coverage, { pagesTotal: 9 });
});

test('generate/collect: thẻ ghi nhớ và các trường hợp lỗi', async () => {
  const request = await first('learn/validate-flashcard.js', { input: generateRequest('flashcard', { count: 3, difficulty: 'HARD' }) });
  const nodes = { 'Validate Request': [request], 'Pick Sections': [{ pages: [] }] };
  const cards = JSON.stringify({ cards: [{ front: 'Định lý Pytago', back: '$a^2+b^2=c^2$' }, { front: 'định lý pytago!', back: 'trùng' },
    { front: '', back: 'thiếu mặt trước' }] });
  const [reply] = await run('learn/collect-items.js', { input: [item(chatReply(cards))], nodes });
  assert.deepEqual(reply.response.cards, [{ front: 'Định lý Pytago', back: '$a^2+b^2=c^2$', topic: null, difficulty: 'HARD', sourcePage: null }]);
  assert.equal((await first('learn/collect-items.js', { input: [item(chatReply('không phải JSON'))], nodes })).statusCode, 422);
  assert.equal((await first('learn/collect-items.js', { input: [item(chatReply('', 503))], nodes })).statusCode, 503);
  assert.equal((await first('learn/collect-items.js', { input: [item(chatReply('', 404))], nodes })).response.error.code, 'MODEL_NOT_FOUND');
});

// ------------------------------------------------------------------ gợi ý

test('recommend/rank: lấy điểm cao nhất mỗi tài liệu, bỏ mục bị loại trừ và báo lỗi đúng mã', async () => {
  const request = await first('learn/validate-recommend.js', { input: { body: { version: 3, kind: 'recommend',
    correlationId: 'r-2', grantToken: GRANT, profile: 'Java', exclude: [7], limit: 2 } } });
  const embed = { statusCode: 200, body: { embeddings: [[0.1, 0.2]] } };
  const point = (id, score, type = 'document') => ({ score, payload: { metadata: { source_type: type, source_id: id } } });
  const search = { statusCode: 200, body: { result: { points: [point(1, 0.5), point(2, 0.9), point(1, 0.8), point(7, 0.99),
    point(3, 0.7, 'post_attachment'), point(4, 0.6)] } } };
  const nodes = { 'Validate Request': [request], 'Embed Profile': [embed] };
  const [reply] = await run('learn/rank-documents.js', { input: search, nodes });
  assert.deepEqual(reply, { statusCode: 200, response: { correlationId: 'r-2', success: true,
    documents: [{ id: 2, score: 0.9 }, { id: 1, score: 0.8 }] } });
  const noIndex = await first('learn/rank-documents.js', { input: { statusCode: 404 }, nodes });
  assert.deepEqual(noIndex.response.documents, []);
  const qdrantDown = await first('learn/rank-documents.js', { input: { statusCode: 500 }, nodes });
  assert.equal(qdrantDown.statusCode, 503);
  const noEmbed = await first('learn/rank-documents.js', { input: search,
    nodes: { ...nodes, 'Embed Profile': [{ statusCode: 404 }] } });
  assert.equal(noEmbed.response.error.code, 'MODEL_NOT_FOUND');
});

test('early-reply: lỗi trả cùng dạng JSON và giữ correlationId', async () => {
  const request = await summaryValidated();
  const [reply] = await run('learn/early-reply.js', { input: { ok: false, statusCode: 422, error: { code: 'NO_TEXT', message: 'x' } },
    nodes: { 'Validate Request': [request] } });
  assert.deepEqual(reply, { statusCode: 422, response: { success: false, correlationId: 'c-9', error: { code: 'NO_TEXT', message: 'x' } } });
  const [early] = await run('learn/early-reply.js', { input: { statusCode: 400, error: { code: 'INVALID_REQUEST', message: 'y' } } });
  assert.equal(early.response.correlationId, '');
});

test('ngân sách ngữ cảnh: num_ctx nhỏ thì chia phần nhỏ hơn, không vượt cửa sổ của model', async () => {
  const small = (await run('learn/validate-summary.js', { input: summaryRequest(), env: { STUDYCONNECT_NUM_CTX: '4096' } }))[0];
  assert.equal(small.config.numCtx, 4096);
  assert.equal(small.config.think, false);
  const read = readResult(pagesOf(12, 2000));
  const sections = await run('learn/split-sections.js', { input: read, nodes: { 'Validate Request': [small] } });
  const limit = Math.floor((4096 - 1024 - 700) * 2.2);
  assert.ok(sections.length > 1);
  assert.ok(sections.every(section => section.messages[1].content.length < limit + 600));
  assert.ok(sections.every(section => section.numPredict === 1024));
});

test('workflow học tập: webhook riêng, giới hạn thời gian và gọi model lần lượt từng phần', async () => {
  const { OUTPUTS } = await import('../tools/build-workflows.mjs');
  const expected = {
    'studyconnect-v3-summarize-document.json': ['studyconnect/ai/v3/learning/summary', 1780],
    'studyconnect-v3-generate-quiz.json': ['studyconnect/ai/v3/learning/quiz', 590],
    'studyconnect-v3-generate-flashcard.json': ['studyconnect/ai/v3/learning/flashcard', 590],
    'studyconnect-v3-recommend-document.json': ['studyconnect/ai/v3/learning/recommend', 55]
  };
  for (const [file, [path, timeout]] of Object.entries(expected)) {
    const workflow = OUTPUTS[file]();
    const webhook = workflow.nodes.find(node => node.type === 'n8n-nodes-base.webhook');
    assert.equal(webhook.parameters.path, path, file);
    assert.equal(webhook.parameters.authentication, 'headerAuth', file);
    assert.equal(workflow.settings.executionTimeout, timeout, file);
    assert.equal(workflow.active, false, `${file} không được bật sẵn`);
    for (const node of workflow.nodes.filter(node => /\/api\/chat/.test(node.parameters?.url ?? ''))) {
      assert.deepEqual(node.parameters.options.batching, { batch: { batchSize: 1, batchInterval: 0 } }, `${file}: ${node.name}`);
      assert.match(node.parameters.jsonBody, /think: /);
    }
  }
});
