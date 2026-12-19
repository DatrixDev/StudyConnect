// Bản tóm tắt cuối -> phản hồi cho Server, kèm phạm vi đã đọc thật (số trang, số phần, trang OCR).
const request = $('Validate Request').first().json;
const read = $('Read Pages').first().json;
// Tài liệu ngắn viết thẳng từ Plan Sections; tài liệu dài đi qua Collect Notes (phạm vi đã trừ phần lỗi).
const coverage = ($('Collect Notes').isExecuted ? $('Collect Notes') : $('Plan Sections')).first().json.coverage;
const response = $input.first().json;
const reply = (statusCode, body) => [{ json: { statusCode, response: { correlationId: request.correlationId, ...body } } }];
const failure = (statusCode, code, message) => reply(statusCode, { success: false, error: { code, message } });
if (response.statusCode === 404) return failure(422, 'MODEL_NOT_FOUND', `Model ${request.model} chưa được cài trên máy AI`);
if (response.statusCode !== 200) return failure(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi');
const summary = stripThinking(response.body?.message?.content);
if (!summary) return failure(503, 'EMPTY_ANSWER', 'Model không viết được bản tóm tắt');
return reply(200, { success: true, summary: summary.slice(0, 60000), model: response.body?.model ?? request.model,
  analysis: read.analysis, coverage });
