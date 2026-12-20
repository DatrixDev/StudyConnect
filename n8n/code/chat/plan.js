
const request = $('Validate Request').first().json;
const auth = $input.first().json;
const grant = auth.body ?? {};

if (auth.statusCode === 401) {
  return [{ json: fail(422, 'GRANT_EXPIRED', 'Phiên hỏi đã hết hạn, vui lòng gửi lại câu hỏi') }];
}
if (auth.statusCode !== 200 || grant.authorized !== true) {
  return [{ json: fail(503, 'SERVER_UNAVAILABLE', 'Không xác minh được quyền với Server StudyConnect') }];
}
if (grant.purpose && grant.purpose !== 'QUERY') {
  return [{ json: fail(422, 'WRONG_PURPOSE', 'Quyền truy cập không dùng cho hỏi đáp') }];
}
const source = request.source;
const sameId = (value, id) => value != null && Number(value) === id;
let allowed = true;
if (source?.type === 'ai_attachment') allowed = sameId(grant.aiAttachmentId, source.id);
else if (source?.type === 'post_attachment') allowed = sameId(grant.attachmentId, source.id);
else if (source?.type === 'document') allowed = sameId(grant.documentId, source.id);
else allowed = grant.openScope === true;
if (!allowed) {
  return [{ json: fail(422, 'SCOPE_MISMATCH', 'Nguồn tài liệu không khớp quyền được cấp') }];
}

const fileUrl = source?.type === 'ai_attachment'
  ? `${request.config.serverUrl}/internal/ai/ai-attachments/${source.id}/content`
  : source?.type === 'post_attachment'
    ? `${request.config.serverUrl}/internal/ai/attachments/${source.id}/content`
    : source?.type === 'document'
      ? `${request.config.serverUrl}/internal/ai/documents/${source.id}/content`
      : null;

const qdrantFilter = request.route === 'document'
  ? { must: [{ key: 'metadata.source_type', match: { value: 'document' } },
             { key: 'metadata.source_id', match: { value: source.id } }] }
  : { must: [{ key: 'metadata.source_type', match: { any: ['document', 'post_attachment'] } }] };
return [{ json: { ok: true, route: request.route, userId: Number(grant.userId), fileUrl, qdrantFilter } }];
