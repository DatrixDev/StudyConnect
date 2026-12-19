// Kết quả Ollama -> phản hồi cho Server. Lỗi model trả 503 để Server thử lại/ngắt mạch đúng cách.
const request = $('Validate Request').first().json;
const prepared = $('Build Messages').first().json;
const response = $input.first().json;
const reply = (statusCode, response) => [{ json: { statusCode, response: { correlationId: request.correlationId, ...response } } }];
const failure = (statusCode, code, message) => reply(statusCode, { success: false, error: { code, message } });
if (response.statusCode === 404) {
  return failure(422, 'MODEL_NOT_FOUND', `Model ${prepared.model} chưa được cài trên máy AI`);
}
if (response.statusCode !== 200) {
  const detail = typeof response.body?.error === 'string' ? response.body.error : '';
  if (/image|vision|multimodal/i.test(detail)) {
    return failure(422, 'VISION_UNSUPPORTED', 'Model hiện tại không đọc được hình ảnh');
  }
  return failure(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi');
}
let answer = String(response.body?.message?.content ?? '');
answer = answer.replace(/<think>[\s\S]*?<\/think>/gi, '').replace(/^\s*<\/?think>\s*/gi, '').trim();
if (!answer) return failure(503, 'EMPTY_ANSWER', 'Model không trả lời');
return reply(200, { success: true, answer: answer.slice(0, 60000), analysis: prepared.analysis,
  model: response.body?.model ?? prepared.model, sources: prepared.sources ?? [] });
