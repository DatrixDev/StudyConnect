// Gợi ý theo nội dung dùng grant QUERY không gắn nguồn: chỉ để tìm, không đọc được tệp nào.
const auth = $input.first().json;
const grant = auth.body ?? {};
if (auth.statusCode === 401) return [{ json: fail(422, 'GRANT_EXPIRED', 'Yêu cầu gợi ý đã hết hạn') }];
if (auth.statusCode !== 200 || grant.authorized !== true) {
  return [{ json: fail(503, 'SERVER_UNAVAILABLE', 'Không xác minh được quyền với Server StudyConnect') }];
}
if (grant.purpose !== 'QUERY' || grant.openScope !== true) {
  return [{ json: fail(422, 'SCOPE_MISMATCH', 'Quyền truy cập không dùng cho gợi ý tài liệu') }];
}
return [{ json: { ok: true, userId: Number(grant.userId) } }];
