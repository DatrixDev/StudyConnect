// Grant lập chỉ mục phải đúng mục đích INDEX và đúng tài liệu được yêu cầu.
const request = $('Validate Ingest').first().json;
const auth = $input.first().json;
const grant = auth.body ?? {};
const failure = (statusCode, code, message) => [{ json: { ok: false, statusCode, error: { code, message } } }];
if (auth.statusCode === 401) return failure(422, 'GRANT_EXPIRED', 'Quyền lập chỉ mục đã hết hạn');
if (auth.statusCode !== 200 || grant.authorized !== true) {
  return failure(503, 'SERVER_UNAVAILABLE', 'Không xác minh được quyền với Server StudyConnect');
}
if (grant.purpose !== 'INDEX' || Number(grant.documentId) !== request.documentId) {
  return failure(422, 'SCOPE_MISMATCH', 'Quyền được cấp không dùng để lập chỉ mục tài liệu này');
}
return [{ json: { ok: true, contentUrl: `${request.config.serverUrl}/internal/ai/documents/${request.documentId}/content` } }];
