// Kiểm tra yêu cầu tóm tắt tài liệu (LearningGenerator.summarize, phiên bản 3).
const body = $input.first().json.body ?? {};
const MODES = ['SHORT', 'DETAILED', 'CHAPTERS', 'PAGES', 'KEY_POINTS', 'KEYWORDS', 'FORMULAS', 'OUTLINE'];

if (body.version !== 3 || body.kind !== 'summary') return reject('Yêu cầu không đúng loại hoặc phiên bản');
const correlationId = readCorrelation(body);
const grantToken = readGrant(body);
if (!grantToken) return reject('Thiếu quyền truy cập tạm thời');
const source = readFileSource(body.source);
if (!source) return reject('Nguồn tài liệu không hợp lệ');
const mode = MODES.includes(body.mode) ? body.mode : null;
if (!mode) return reject('Kiểu tóm tắt không hợp lệ');
const language = readLanguage(body.language ?? 'vi');
if (!language) return reject('Ngôn ngữ không được hỗ trợ');

return [{ json: { ok: true, kind: 'summary', correlationId, grantToken, source, vision: false,
  route: source.type === 'document' ? 'document' : 'file', mode, language, model: readModel(body.model), config } }];
