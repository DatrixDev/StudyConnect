
const step = $input.first().json;
let request = {};
try { request = $('Validate Request').first().json; } catch (error) { request = {}; }
const statusCode = Number.isInteger(step.statusCode) ? step.statusCode : 500;
return [{ json: { statusCode, response: { success: false, correlationId: request.correlationId ?? step.correlationId ?? '',
  error: step.error ?? { code: 'UNKNOWN', message: 'Không xử lý được yêu cầu' } } } }];
