// Đọc đánh giá của model (kể cả khi bọc trong ``` hoặc có <think>), chuẩn hóa nhãn và trả cho Server.
// Không vi phạm thì không đề xuất xử lý; Server kiểm tra lại toàn bộ trước khi lưu.
const request = $('Validate Request').first().json;
const prompt = $('Build Prompt').first().json;
const response = $input.first().json;
const reply = (statusCode, body) => [{ json: { statusCode, response: { correlationId: request.correlationId, ...body } } }];
const failure = (statusCode, code, message) => reply(statusCode, { success: false, error: { code, message } });
if (response.statusCode === 404) return failure(422, 'MODEL_NOT_FOUND', `Model ${request.model} chưa được cài trên máy AI`);
if (response.statusCode !== 200) return failure(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi');

const text = String(response.body?.message?.content ?? '').replace(/<think>[\s\S]*?<\/think>/gi, '')
  .replace(/```(?:json)?/gi, '').trim();
let parsed = null;
const start = text.indexOf('{');
const end = text.lastIndexOf('}');
if (start >= 0 && end > start) {
  try { parsed = JSON.parse(text.slice(start, end + 1)); } catch (error) { parsed = null; }
}
if (!parsed || typeof parsed !== 'object') return failure(502, 'BAD_MODEL_OUTPUT', 'Model không trả về đánh giá hợp lệ');
const pick = (value, allowed) => {
  const upper = String(value ?? '').trim().toUpperCase();
  return allowed.includes(upper) ? upper : null;
};
let category = pick(parsed.category, ['CLEAN', 'SPAM', 'INAPPROPRIATE', 'HARASSMENT', 'SCAM', 'COPYRIGHT', 'MALWARE',
  'MISINFORMATION', 'OTHER']);
let severity = pick(parsed.severity, ['NONE', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL']);
let suggestedAction = pick(parsed.suggestedAction, ['NONE', 'WARN', 'HIDE', 'DELETE', 'RESTRICT']);
const summary = cleanText(parsed.summary, 1000);
if (!category || !severity || !suggestedAction || !summary) {
  return failure(502, 'BAD_MODEL_OUTPUT', 'Model trả về nhãn hoặc tóm tắt không hợp lệ');
}
if (category === 'CLEAN') { severity = 'NONE'; suggestedAction = 'NONE'; }
else if (severity === 'NONE') severity = 'LOW';
let confidence = Number(parsed.confidence);
if (Number.isFinite(confidence) && confidence > 0 && confidence <= 1 && String(parsed.confidence).includes('.')) confidence *= 100;
confidence = Number.isFinite(confidence) ? Math.max(0, Math.min(100, Math.round(confidence))) : null;
return reply(200, { success: true, category, severity, confidence, summary,
  explanation: cleanText(parsed.explanation, 4000), suggestedAction, coverage: prompt.coverage,
  model: response.body?.model ?? request.model });
