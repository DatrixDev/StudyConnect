// Kiểm tra yêu cầu gợi ý tài liệu theo nội dung (RecommendationService, phiên bản 3).
// Hồ sơ chỉ gồm chủ đề quan tâm và (nếu người dùng cho phép) tên/môn tài liệu đã xem; không có dữ liệu cá nhân khác.
const body = $input.first().json.body ?? {};
if (body.version !== 3 || body.kind !== 'recommend') return reject('Yêu cầu không đúng loại hoặc phiên bản');
const correlationId = readCorrelation(body);
const grantToken = readGrant(body);
if (!grantToken) return reject('Thiếu quyền truy cập tạm thời');
const profile = cleanText(body.profile, 2000);
if (!profile) return reject('Thiếu hồ sơ quan tâm');
const exclude = [...new Set((Array.isArray(body.exclude) ? body.exclude : [])
  .map(Number).filter(id => Number.isSafeInteger(id) && id > 0))].slice(0, 200);
const limit = Number.isInteger(body.limit) && body.limit >= 1 && body.limit <= 50 ? body.limit : 30;
// Bộ lọc chỉ thu hẹp kết quả; Server vẫn kiểm tra lại quyền xem từng tài liệu.
const filter = { must: [{ key: 'metadata.source_type', match: { value: 'document' } }] };
if (exclude.length) filter.must_not = [{ key: 'metadata.source_id', match: { any: exclude } }];
return [{ json: { ok: true, kind: 'recommend', correlationId, grantToken, profile, exclude, limit, filter, config } }];
