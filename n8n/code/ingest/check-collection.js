// Collection đã có thì kiểm tra kích thước vector; chưa có thì tạo mới (không bao giờ xóa collection).
const prepared = $('Build Points').first().json;
const response = $input.first().json;
if (response.statusCode === 404) return [{ json: { ok: true, create: true, size: prepared.size } }];
if (response.statusCode !== 200) {
  return [{ json: { ok: false, statusCode: 503, error: { code: 'QDRANT_UNAVAILABLE', message: 'Không kết nối được Qdrant' } } }];
}
const vectors = response.body?.result?.config?.params?.vectors;
const existing = typeof vectors?.size === 'number' ? vectors.size : null;
if (existing !== null && existing !== prepared.size) {
  return [{ json: { ok: false, statusCode: 422, error: { code: 'VECTOR_SIZE_MISMATCH', message:
    `Collection dùng vector ${existing} chiều nhưng model embedding tạo ${prepared.size} chiều; đổi model cần collection mới` } } }];
}
return [{ json: { ok: true, create: false, size: prepared.size } }];
