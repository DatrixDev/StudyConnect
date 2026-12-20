// Sau khi gộp nhóm: ghép ghi chú cô đọng của mọi nhóm rồi viết bản tóm tắt cuối.
const request = $('Validate Request').first().json;
const coverage = $('Collect Notes').first().json.coverage;
const responses = $input.all().map(item => item.json);
const MAX_MATERIAL = charBudget(request, FINAL_TOKENS);
if (responses.some(response => response.statusCode === 404)) {
  return [{ json: fail(422, 'MODEL_NOT_FOUND', `Model ${request.model} chưa được cài trên máy AI`) }];
}
const merged = responses.map(response => (response.statusCode === 200 ? stripThinking(response.body?.message?.content) : ''));
if (merged.some(text => !text)) {
  return [{ json: fail(503, 'MODEL_UNAVAILABLE', 'Máy AI đang bận hoặc không phản hồi khi gộp ghi chú') }];
}
// Mỗi nhóm giữ phần tương xứng để mọi phần của tài liệu đều có mặt trong bản cuối.
const share = Math.floor(MAX_MATERIAL / merged.length);
const material = merged.map((text, index) => `## Nhóm ${index + 1}\n${text.slice(0, share)}`).join('\n\n');
return [{ json: { ok: true, stage: 'final', model: request.model, numPredict: FINAL_TOKENS, coverage,
  messages: summaryFinalMessages(request, material, false) } }];
