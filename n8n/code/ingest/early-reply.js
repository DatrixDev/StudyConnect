
const step = $input.first().json;
let correlationId = '';
try { correlationId = $('Validate Ingest').first().json.correlationId ?? ''; } catch (error) { correlationId = ''; }
return [{ json: { statusCode: Number.isInteger(step.statusCode) ? step.statusCode : 500, response: { success: false,
  correlationId, error: step.error ?? { code: 'UNKNOWN', message: 'Không xử lý được yêu cầu' } } } }];
