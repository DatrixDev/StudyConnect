// Kiểm tra yêu cầu Server gửi (AiChatService, phiên bản 3) và chọn nhánh xử lý.
const body = $input.first().json.body ?? {};
const SOURCE_TYPES = ['ai_attachment', 'post_attachment', 'document'];
const MODES = ['AUTO', 'CHAT', 'DOCUMENTS'];

const reject = message => [{ json: { ...fail(400, 'INVALID_REQUEST', message), correlationId: '' } }];

if (body.version !== 3) return reject('Phiên bản yêu cầu không được hỗ trợ');
const correlationId = typeof body.correlationId === 'string' ? body.correlationId.slice(0, 100) : '';
const grantToken = typeof body.grantToken === 'string' ? body.grantToken : '';
if (!/^aig_[A-Za-z0-9_-]{10,190}$/.test(grantToken)) return reject('Thiếu quyền truy cập tạm thời');
const question = typeof body.question === 'string' ? body.question.trim() : '';
if (question.length < 1 || question.length > 4000) return reject('Câu hỏi phải có từ 1 đến 4000 ký tự');
const mode = MODES.includes(body.mode) ? body.mode : null;
if (!mode) return reject('Chế độ hỏi không hợp lệ');

const history = [];
let historyChars = 0;
for (const turn of Array.isArray(body.history) ? body.history.slice(-20) : []) {
  if (!turn || !['user', 'assistant'].includes(turn.role) || typeof turn.content !== 'string') continue;
  const content = turn.content.slice(0, 4000);
  historyChars += content.length;
  if (historyChars > 6000) break; // giữ prompt vừa cửa sổ ngữ cảnh (numCtx)
  history.push({ role: turn.role, content });
}

let source = null;
if (body.source != null) {
  const s = body.source;
  const id = Number(s.id);
  if (!SOURCE_TYPES.includes(s.type) || !Number.isSafeInteger(id) || id <= 0) return reject('Nguồn tài liệu không hợp lệ');
  const name = typeof s.name === 'string' && s.name.trim() ? s.name.trim().slice(0, 255) : 'tai-lieu';
  source = { type: s.type, id, name: name.replace(/[\\/\r\n]/g, '_'), mimeType: String(s.mimeType ?? ''), image: s.image === true };
}

const model = typeof body.model === 'string' && /^[\w.:\/-]{1,100}$/.test(body.model) ? body.model : config.chatModel;
let route = 'search';
if (source && source.type !== 'document') route = 'file';
else if (source) route = 'document';
else if (mode === 'CHAT') route = 'chat';

return [{ json: { ok: true, correlationId, grantToken, question, mode, history, source, vision: body.vision === true,
  model, route, language: body.language === 'en' ? 'en' : 'vi', config } }];
