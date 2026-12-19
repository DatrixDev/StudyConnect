import test from 'node:test';
import assert from 'node:assert/strict';
import { run, GRANT } from './harness.mjs';

const body = (overrides = {}) => ({ body: { version: 3, correlationId: 'i-1', action: 'index', sourceType: 'document',
  documentId: 5, grantToken: GRANT, fileName: 'Giáo trình.pdf', mimeType: 'application/pdf', title: 'Giáo trình CTDL',
  subject: 'CTDL', ...overrides } });
const validated = async overrides => (await run('ingest/validate.js', { input: body(overrides) }))[0];

test('validate: lập chỉ mục cần grant và tên tệp, gỡ chỉ mục thì không', async () => {
  assert.equal((await validated({})).ok, true);
  assert.equal((await validated({ grantToken: undefined })).ok, false);
  assert.equal((await validated({ fileName: '../a.pdf' })).ok, false);
  assert.equal((await validated({ sourceType: 'ai_attachment' })).ok, false);
  assert.equal((await validated({ documentId: -1 })).ok, false);
  const remove = await validated({ action: 'remove', grantToken: undefined, fileName: undefined });
  assert.equal(remove.ok, true);
  assert.equal(remove.action, 'remove');
});

test('check-grant: đúng mục đích INDEX và đúng tài liệu', async () => {
  const nodes = { 'Validate Ingest': [await validated({})] };
  const check = async auth => (await run('ingest/check-grant.js', { input: auth, nodes }))[0];
  assert.equal((await check({ statusCode: 200, body: { authorized: true, purpose: 'QUERY', documentId: 5 } })).ok, false);
  assert.equal((await check({ statusCode: 200, body: { authorized: true, purpose: 'INDEX', documentId: 6 } })).ok, false);
  assert.equal((await check({ statusCode: 401, body: {} })).statusCode, 422);
  const ok = await check({ statusCode: 200, body: { authorized: true, purpose: 'INDEX', documentId: 5 } });
  assert.equal(ok.contentUrl, 'http://host.docker.internal:8081/internal/ai/documents/5/content');
});

test('chunk-pages: giữ số trang, có chồng lấn, chia lô 16 đoạn', async () => {
  const nodes = { 'Validate Ingest': [await validated({})] };
  const long = Array.from({ length: 120 }, (_, i) => `Câu số ${i} nói về ngăn xếp và hàng đợi.`).join(' ');
  const pages = Array.from({ length: 6 }, (_, i) => ({ page: i + 1, text: long, ocr: i === 5 }));
  const batches = await run('ingest/chunk-pages.js', { input: { statusCode: 200, body: { success: true, pages,
    pageCount: 6, ocrPages: 1, characters: long.length * 6 } }, nodes });
  const all = batches.flatMap(batch => batch.batch);
  assert.ok(batches.length > 1 && batches.every(batch => batch.batch.length <= 16));
  assert.ok(all.every(chunk => chunk.text.length <= 1200));
  assert.deepEqual([...new Set(all.map(chunk => chunk.page))], [1, 2, 3, 4, 5, 6]);
  assert.ok(all.filter(chunk => chunk.page === 6).every(chunk => chunk.ocr));
  assert.deepEqual(all.map(chunk => chunk.index), all.map((_, i) => i));
  const first = all.filter(chunk => chunk.page === 1);
  assert.ok(first[1].text.startsWith(first[0].text.slice(-150).trim().slice(0, 20)) || first[0].text.includes(first[1].text.slice(0, 30)),
    'Đoạn sau chồng lấn phần cuối đoạn trước');
  assert.equal(batches[0].stats.ocrPages, 1);
  const empty = (await run('ingest/chunk-pages.js', { input: { statusCode: 200, body: { success: true, pages: [{ page: 1, text: '  ' }] } }, nodes }))[0];
  assert.equal(empty.error.code, 'NO_TEXT');
});

test('build-points: mã điểm cố định, kiểm tra đủ embedding', async () => {
  const request = await validated({});
  const batches = [{ ok: true, batch: [{ index: 0, page: 1, ocr: false, text: 'a' }, { index: 1, page: 2, ocr: true, text: 'b' }],
    stats: { pages: 2, ocrPages: 1, characters: 2, truncated: false } }];
  const nodes = { 'Validate Ingest': [request], 'Chunk Pages': batches };
  const ok = (await run('ingest/build-points.js', { input: [{ json: { statusCode: 200, body: { embeddings: [[1, 0, 0], [0, 1, 0]] } } }], nodes }))[0];
  assert.equal(ok.points.length, 2);
  assert.equal(ok.size, 3);
  assert.match(ok.points[0].id, /^[0-9a-f]{8}-[0-9a-f]{4}-5[0-9a-f]{3}-a[0-9a-f]{3}-[0-9a-f]{12}$/);
  assert.notEqual(ok.points[0].id, ok.points[1].id);
  const again = (await run('ingest/build-points.js', { input: [{ json: { statusCode: 200, body: { embeddings: [[1, 0, 0], [0, 1, 0]] } } }], nodes }))[0];
  assert.equal(again.points[0].id, ok.points[0].id, 'Nạp lại ghi đè đúng điểm cũ');
  assert.deepEqual(ok.points[1].payload.metadata, { source_type: 'document', source_id: 5, document_id: 5, page: 2, chunk: 1,
    ocr: true, title: 'Giáo trình CTDL', subject: 'CTDL', file_name: 'Giáo trình.pdf', embedding_model: 'bge-m3:latest' });
  const short = (await run('ingest/build-points.js', { input: [{ json: { statusCode: 200, body: { embeddings: [[1, 0, 0]] } } }], nodes }))[0];
  assert.equal(short.statusCode, 503);
  const missing = (await run('ingest/build-points.js', { input: [{ json: { statusCode: 404, body: {} } }], nodes }))[0];
  assert.equal(missing.error.code, 'EMBED_MODEL_NOT_FOUND');
});

test('check-collection, finish-index, finish-remove', async () => {
  const request = await validated({});
  const points = { ok: true, points: [], size: 1024, chunks: 3, pages: 2, ocrPages: 1, characters: 99, truncated: false };
  const nodes = { 'Validate Ingest': [request], 'Build Points': [points] };
  assert.equal((await run('ingest/check-collection.js', { input: { statusCode: 404 }, nodes }))[0].create, true);
  const mismatch = (await run('ingest/check-collection.js', { input: { statusCode: 200,
    body: { result: { config: { params: { vectors: { size: 768, distance: 'Cosine' } } } } } }, nodes }))[0];
  assert.equal(mismatch.error.code, 'VECTOR_SIZE_MISMATCH');
  const same = (await run('ingest/check-collection.js', { input: { statusCode: 200,
    body: { result: { config: { params: { vectors: { size: 1024 } } } } } }, nodes }))[0];
  assert.deepEqual(same, { ok: true, create: false, size: 1024 });

  const finishNodes = { ...nodes, 'Delete Old Vectors': [{ statusCode: 200 }] };
  const done = (await run('ingest/finish-index.js', { input: [{ json: { statusCode: 200 } }, { json: { statusCode: 200 } }], nodes: finishNodes }))[0];
  assert.deepEqual(done, { statusCode: 200, response: { success: true, correlationId: 'i-1', documentId: 5, chunks: 3,
    pages: 2, ocrPages: 1, characters: 99, truncated: false } });
  const failed = (await run('ingest/finish-index.js', { input: [{ json: { statusCode: 200 } }, { json: { statusCode: 500 } }], nodes: finishNodes }))[0];
  assert.equal(failed.response.error.code, 'QDRANT_UPSERT_FAILED');
  const created = (await run('ingest/finish-index.js', { input: [{ json: { statusCode: 200 } }],
    nodes: { ...finishNodes, 'Create Collection': [{ statusCode: 400 }] } }))[0];
  assert.equal(created.response.error.code, 'QDRANT_CREATE_FAILED');

  const removeNodes = { 'Validate Ingest': [await validated({ action: 'remove' })] };
  assert.equal((await run('ingest/finish-remove.js', { input: { statusCode: 404 }, nodes: removeNodes }))[0].response.removed, true);
  assert.equal((await run('ingest/finish-remove.js', { input: { statusCode: 500 }, nodes: removeNodes }))[0].statusCode, 503);
  const split = await run('ingest/split-upserts.js', { nodes: { 'Build Points': [{ points: Array.from({ length: 130 }, (_, i) => ({ id: i })) }] } });
  assert.deepEqual(split.map(batch => batch.points.length), [64, 64, 2]);
});
