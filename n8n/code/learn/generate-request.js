// Kiểm tra yêu cầu tạo đề trắc nghiệm / thẻ ghi nhớ (LearningGenerator, phiên bản 3).
function validateGenerate(kind) {
  const body = $input.first().json.body ?? {};
  const LIMITS = { quiz: [3, 30], flashcard: [3, 50] };
  const DIFFICULTIES = ['EASY', 'MEDIUM', 'HARD', 'MIXED'];
  const CARD_KINDS = ['DOCUMENT', 'TOPIC', 'CONVERSATION', 'VOCABULARY', 'FORMULA', 'PROGRAMMING'];

  if (body.version !== 3 || body.kind !== kind) return reject('Yêu cầu không đúng loại hoặc phiên bản');
  const correlationId = readCorrelation(body);
  const count = Number(body.count);
  const [min, max] = LIMITS[kind];
  if (!Number.isInteger(count) || count < min || count > max) return reject(`Số lượng phải từ ${min} đến ${max}`);
  const difficulty = DIFFICULTIES.includes(body.difficulty) ? body.difficulty : null;
  if (!difficulty) return reject('Độ khó không hợp lệ');
  const language = readLanguage(body.language ?? 'vi');
  if (!language) return reject('Ngôn ngữ không được hỗ trợ');
  const topic = cleanText(body.topic, 200);
  const scope = cleanText(body.scope, 300);
  const pageFrom = readPage(body.pageFrom);
  const pageTo = readPage(body.pageTo);
  if (pageFrom === undefined || pageTo === undefined || (pageFrom && pageTo && pageFrom > pageTo)) {
    return reject('Khoảng trang không hợp lệ');
  }
  let cardKind = null;
  if (kind === 'flashcard') {
    cardKind = CARD_KINDS.includes(body.cardKind) ? body.cardKind : null;
    if (!cardKind) return reject('Loại thẻ không hợp lệ');
  }

  let source = null;
  let text = '';
  let route = 'topic';
  let grantToken = '';
  if (body.source?.type === 'conversation') {
    const id = Number(body.source.id);
    text = cleanText(body.text, 12000);
    if (!Number.isSafeInteger(id) || id <= 0 || !text) return reject('Thiếu nội dung cuộc hội thoại');
    source = { type: 'conversation', id, name: cleanText(body.source.name, 200) || 'Cuộc hội thoại' };
    route = 'text';
  } else if (body.source != null) {
    source = readFileSource(body.source);
    if (!source) return reject('Nguồn tài liệu không hợp lệ');
    grantToken = readGrant(body);
    if (!grantToken) return reject('Thiếu quyền truy cập tạm thời');
    route = source.type === 'document' ? 'document' : 'file';
  } else if (!topic) {
    return reject('Thiếu chủ đề hoặc tài liệu');
  }
  if ((pageFrom || pageTo) && route !== 'document' && route !== 'file') return reject('Chỉ chọn trang khi dùng tài liệu');

  return [{ json: { ok: true, kind, correlationId, grantToken, source, vision: false, route, text, topic, scope,
    pageFrom, pageTo, count, difficulty, language, cardKind, model: readModel(body.model), config } }];
}
