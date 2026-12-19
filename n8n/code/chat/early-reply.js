// Phản hồi không cần gọi model: lỗi ở bước trước hoặc câu trả lời có sẵn (không có tài liệu phù hợp).
const step = $input.first().json;
let request = {};
try { request = $('Validate Request').first().json; } catch (error) { request = {}; }
if (step.direct) {
  return [{ json: { statusCode: 200, response: { success: true, correlationId: request.correlationId,
    answer: step.answer, analysis: step.analysis, model: request.model ?? null, sources: [] } } }];
}
const statusCode = Number.isInteger(step.statusCode) ? step.statusCode : 500;
return [{ json: { statusCode, response: { success: false, correlationId: request.correlationId ?? '',
  error: step.error ?? { code: 'UNKNOWN', message: 'Không xử lý được yêu cầu' } } } }];
