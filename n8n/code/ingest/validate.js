// Kiểm tra yêu cầu lập chỉ mục do Server gửi (AiIndexingService, phiên bản 3).
const body = $input.first().json.body ?? {};
const reject = message => [{ json: { ok: false, statusCode: 400, correlationId: '',
  error: { code: 'INVALID_REQUEST', message } } }];
if (body.version !== 3) return reject('Phiên bản yêu cầu không được hỗ trợ');
const correlationId = typeof body.correlationId === 'string' ? body.correlationId.slice(0, 100) : '';
if (!['index', 'remove'].includes(body.action)) return reject('Thao tác không hợp lệ');
if (body.sourceType !== 'document') return reject('Loại nguồn không hợp lệ');
const documentId = Number(body.documentId);
if (!Number.isSafeInteger(documentId) || documentId <= 0) return reject('Mã tài liệu không hợp lệ');
const text = (value, max) => typeof value === 'string' ? value.trim().slice(0, max) : '';
const request = { ok: true, correlationId, action: body.action, documentId, config };
if (body.action === 'index') {
  const grantToken = typeof body.grantToken === 'string' ? body.grantToken : '';
  if (!/^aig_[A-Za-z0-9_-]{10,190}$/.test(grantToken)) return reject('Thiếu quyền truy cập tạm thời');
  const fileName = text(body.fileName, 255);
  if (!fileName || /[\\/\r\n]/.test(fileName)) return reject('Tên tệp không hợp lệ');
  Object.assign(request, { grantToken, fileName, title: text(body.title, 255) || fileName,
    subject: text(body.subject, 120) });
}
return [{ json: request }];
