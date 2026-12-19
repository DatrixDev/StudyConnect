// Kiểm tra yêu cầu phân tích bảo mật (InsightService.requestSecurityReport, phiên bản 3). Dữ liệu chỉ gồm số liệu
// đã gom từ security_events và phát hiện theo luật của Server (đã che bí mật), không có mật khẩu, token hay khóa.
const body = $input.first().json.body ?? {};
if (body.version !== 3 || body.kind !== 'security') return reject('Yêu cầu không đúng loại hoặc phiên bản');
const correlationId = readCorrelation(body);
const hours = Number(body.window?.hours);
if (!Number.isInteger(hours) || hours < 1 || hours > 168) return reject('Khoảng thời gian phân tích không hợp lệ');
if (!Array.isArray(body.findings) || !Array.isArray(body.eventCounts)) return reject('Thiếu dữ liệu phát hiện');

const severity = value => (SEVERITIES.includes(value) ? value : 'INFO');
const findings = body.findings.slice(0, 50).filter(entry => entry && typeof entry === 'object').map(entry => ({
  code: cleanText(entry.code, 40), severity: severity(entry.severity), title: cleanText(entry.title, 200),
  detail: cleanText(entry.detail, 500), count: readCount(entry.count) ?? 0,
  subjects: Array.isArray(entry.subjects) ? entry.subjects.slice(0, 10).map(subject => cleanText(subject, 120)) : [],
  firstAt: cleanText(entry.firstAt, 40), lastAt: cleanText(entry.lastAt, 40)
}));
const eventCounts = body.eventCounts.slice(0, 60).filter(entry => entry && typeof entry === 'object').map(entry => ({
  type: cleanText(entry.type, 40), label: cleanText(entry.label, 80), severity: severity(entry.severity),
  count: readCount(entry.count) ?? 0 }));
const notableEvents = Array.isArray(body.notableEvents) ? body.notableEvents.slice(0, 30)
  .filter(entry => entry && typeof entry === 'object').map(entry => ({
    type: cleanText(entry.type, 40), severity: severity(entry.severity), at: cleanText(entry.at, 40),
    ip: cleanText(entry.ip, 45), login: cleanText(entry.login, 100), detail: cleanText(entry.detail, 300) })) : [];
const data = {
  window: { hours, from: cleanText(body.window?.from, 40), to: cleanText(body.window?.to, 40) },
  ruleRiskLevel: SEVERITIES.includes(body.ruleRiskLevel) ? body.ruleRiskLevel : null,
  totalEvents: readCount(body.totalEvents) ?? 0, eventCounts, findings, notableEvents
};
return [{ json: { ok: true, kind: 'security', correlationId, data, model: readModel(body.model), config } }];
