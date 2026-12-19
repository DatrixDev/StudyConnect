// Trích đoạn tài liệu bị báo cáo từ Qdrant (các đoạn đã lập chỉ mục, theo thứ tự trong tài liệu).
// Không có điểm nào thì vẫn tiếp tục: model chỉ đánh giá theo thông tin mô tả và Server ghi phạm vi METADATA.
const MAX_CHARS = 6000;
const response = $input.first().json;
const points = response.statusCode === 200 && Array.isArray(response.body?.result?.points) ? response.body.result.points : [];
const parts = points.map(point => ({
  chunk: Number(point?.payload?.metadata?.chunk ?? 0),
  page: Number.isInteger(point?.payload?.metadata?.page) ? point.payload.metadata.page : null,
  text: cleanText(point?.payload?.content, 2000)
})).filter(part => part.text).sort((a, b) => a.chunk - b.chunk);
const excerpt = [];
let total = 0;
for (const part of parts) {
  if (total >= MAX_CHARS) break;
  const text = part.text.slice(0, MAX_CHARS - total);
  excerpt.push({ page: part.page, text });
  total += text.length;
}
return [{ json: { excerpt, characters: total } }];
