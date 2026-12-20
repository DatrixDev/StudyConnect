// Kiểm tra yêu cầu gợi ý kiểm duyệt (InsightService.analyzeReport, phiên bản 3). Bằng chứng do Server chuẩn bị
// (đã che bí mật); workflow chỉ đọc thêm trích đoạn tài liệu đã lập chỉ mục và không ghi gì vào hệ thống.
const body = $input.first().json.body ?? {};
const TARGETS = ['POST', 'COMMENT', 'DOCUMENT', 'USER'];
const REASONS = ['SPAM', 'INAPPROPRIATE', 'HARASSMENT', 'SCAM', 'COPYRIGHT', 'MALWARE', 'MISINFORMATION', 'OTHER'];

if (body.version !== 3 || body.kind !== 'moderation') return reject('Yêu cầu không đúng loại hoặc phiên bản');
const correlationId = readCorrelation(body);
const report = body.report && typeof body.report === 'object' ? body.report : {};
const reportId = Number(report.id);
if (!Number.isSafeInteger(reportId) || reportId <= 0) return reject('Mã báo cáo không hợp lệ');
if (!TARGETS.includes(report.targetType)) return reject('Loại nội dung bị báo cáo không hợp lệ');
const source = body.content && typeof body.content === 'object' ? body.content : null;
if (!source) return reject('Thiếu nội dung bị báo cáo');

const content = {};
const copy = (key, max) => { const value = cleanText(source[key], max); if (value) content[key] = value; };
copy('title', 300); copy('postTitle', 300); copy('subject', 100); copy('body', 6500); copy('description', 2000);
copy('fileName', 255); copy('extension', 20); copy('fileKind', 30); copy('status', 20);
copy('username', 100); copy('displayName', 150);
for (const key of ['sizeBytes', 'ageHours']) if (readCount(source[key]) != null) content[key] = readCount(source[key]);
for (const key of ['hasAttachment', 'truncated']) if (typeof source[key] === 'boolean') content[key] = source[key];
if (Array.isArray(source.recentItems)) {
  content.recentItems = source.recentItems.slice(0, 8).filter(entry => entry && typeof entry === 'object').map(entry => ({
    kind: entry.kind === 'COMMENT' ? 'COMMENT' : 'POST', title: cleanText(entry.title, 200),
    excerpt: cleanText(entry.excerpt, 400), status: cleanText(entry.status, 20), ageHours: readCount(entry.ageHours) }));
}
const signals = Array.isArray(body.signals)
  ? body.signals.slice(0, 12).map(signal => cleanText(signal, 300)).filter(Boolean) : [];
const stats = {};
if (body.stats && typeof body.stats === 'object') {
  for (const [key, value] of Object.entries(body.stats).slice(0, 20)) {
    if (!/^[A-Za-z0-9]{1,40}$/.test(key)) continue;
    if (typeof value === 'number' && Number.isFinite(value)) stats[key] = value;
    else if (typeof value === 'string') stats[key] = cleanText(value, 30);
  }
}
const evidence = {
  report: { targetType: report.targetType, reason: REASONS.includes(report.reason) ? report.reason : 'OTHER',
    reasonLabel: cleanText(report.reasonLabel, 60), detail: cleanText(report.detail, 1000) },
  content, signals, stats
};
let documentId = null;
if (report.targetType === 'DOCUMENT' && body.document && body.document.indexed === true) {
  const id = Number(body.document.id);
  if (Number.isSafeInteger(id) && id > 0) documentId = id;
}
const route = documentId ? 'excerpt' : 'direct';
const qdrantFilter = documentId ? { must: [{ key: 'metadata.source_type', match: { value: 'document' } },
  { key: 'metadata.source_id', match: { value: documentId } }] } : null;

return [{ json: { ok: true, kind: 'moderation', correlationId, reportId, targetType: report.targetType, evidence,
  route, documentId, qdrantFilter, model: readModel(body.model), config } }];
