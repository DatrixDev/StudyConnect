// Hàm dùng chung để kiểm tra yêu cầu học tập (phiên bản 3) do Server StudyConnect gửi.
const FILE_SOURCE_TYPES = ['ai_attachment', 'post_attachment', 'document'];
const LANGUAGE_NAMES = { vi: 'tiếng Việt', en: 'English', ja: 'tiếng Nhật (日本語)' };
const reject = message => [{ json: { ...fail(400, 'INVALID_REQUEST', message), correlationId: '' } }];
const readCorrelation = body => (typeof body.correlationId === 'string' ? body.correlationId.slice(0, 100) : '');
const readGrant = body =>
  (typeof body.grantToken === 'string' && /^aig_[A-Za-z0-9_-]{10,190}$/.test(body.grantToken) ? body.grantToken : '');
const readModel = value => (typeof value === 'string' && /^[\w.:\/-]{1,100}$/.test(value) ? value : config.chatModel);
const readLanguage = value => (Object.prototype.hasOwnProperty.call(LANGUAGE_NAMES, value) ? value : null);
// Bỏ ký tự điều khiển (giữ xuống dòng/tab) và cắt độ dài: nội dung người dùng chỉ là dữ liệu cho model.
const cleanText = (value, max) => (typeof value === 'string'
  ? value.replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '').trim().slice(0, max) : '');
const readFileSource = s => {
  if (!s || typeof s !== 'object') return null;
  const id = Number(s.id);
  if (!FILE_SOURCE_TYPES.includes(s.type) || !Number.isSafeInteger(id) || id <= 0) return null;
  const name = typeof s.name === 'string' && s.name.trim() ? s.name.trim().slice(0, 255) : 'tai-lieu';
  // Không đọc ảnh bằng Vision ở đây: tóm tắt/tạo đề dùng OCR của extractor để có văn bản theo trang.
  return { type: s.type, id, name: name.replace(/[\\/\r\n]/g, '_'), mimeType: String(s.mimeType ?? '').slice(0, 100), image: false };
};
const readPage = value => {
  if (value == null) return null;
  const page = Number(value);
  return Number.isSafeInteger(page) && page >= 1 && page <= 100000 ? page : undefined;
};
