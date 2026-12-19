// Báo cáo Markdown của model -> phản hồi cho Server (Server lưu kèm phát hiện theo luật để đối chiếu).
const request = $('Validate Request').first().json;
const response = $input.first().json;
const reply = (statusCode, body) => [{ json: { statusCode, response: { correlationId: request.correlationId, ...body } } }];
const failure = (statusCode, code, message) => reply(statusCode, { success: false, error: { code, message } });
if (response.statusCode === 404) return failure(422, 'MODEL_NOT_FOUND', `Model ${request.model} chưa được cài trên máy AI`);
if (response.statusCode !== 200) return failure(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi');
const report = String(response.body?.message?.content ?? '').replace(/<think>[\s\S]*?<\/think>/gi, '')
  .replace(/^\s*<\/?think>\s*/gi, '').trim();
if (!report) return failure(503, 'EMPTY_ANSWER', 'Model không viết được báo cáo');
return reply(200, { success: true, report: report.slice(0, 60000), model: response.body?.model ?? request.model });
