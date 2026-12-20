

const reject = message => [{ json: { ...fail(400, 'INVALID_REQUEST', message), correlationId: '' } }];
const readCorrelation = body => (typeof body.correlationId === 'string' ? body.correlationId.slice(0, 100) : '');
const readModel = value => (typeof value === 'string' && /^[\w.:\/-]{1,100}$/.test(value) ? value : config.chatModel);

const cleanText = (value, max) => (typeof value === 'string' || typeof value === 'number'
  ? String(value).replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '')
    .replace(/<\/?\s*(bang_chung|trich_doan|du_lieu_bao_mat)[^>]*>/gi, '[thẻ đã bỏ]').trim().slice(0, max) : '');
const readCount = (value, max = 1e9) => {
  const number = Number(value);
  return Number.isFinite(number) && number >= 0 ? Math.min(Math.round(number), max) : null;
};
const SEVERITIES = ['INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
