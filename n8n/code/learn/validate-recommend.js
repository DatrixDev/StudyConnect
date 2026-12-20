

const body = $input.first().json.body ?? {};
if (body.version !== 3 || body.kind !== 'recommend') return reject('Yêu cầu không đúng loại hoặc phiên bản');
const correlationId = readCorrelation(body);
const grantToken = readGrant(body);
if (!grantToken) return reject('Thiếu quyền truy cập tạm thời');
const profile = cleanText(body.profile, 2000);
if (!profile) return reject('Thiếu hồ sơ quan tâm');
const exclude = [...new Set((Array.isArray(body.exclude) ? body.exclude : [])
  .map(Number).filter(id => Number.isSafeInteger(id) && id > 0))].slice(0, 200);
const limit = Number.isInteger(body.limit) && body.limit >= 1 && body.limit <= 50 ? body.limit : 30;

const filter = { must: [{ key: 'metadata.source_type', match: { value: 'document' } }] };
if (exclude.length) filter.must_not = [{ key: 'metadata.source_id', match: { any: exclude } }];
return [{ json: { ok: true, kind: 'recommend', correlationId, grantToken, profile, exclude, limit, filter, config } }];
