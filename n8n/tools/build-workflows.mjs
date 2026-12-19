// Tạo workflow n8n v3 (JSON để import) từ mã nguồn các Code node trong n8n/code.
//   node n8n/tools/build-workflows.mjs          -> ghi n8n/workflows/studyconnect-v3-*.json
//   node n8n/tools/build-workflows.mjs --check  -> báo lỗi nếu JSON đã lưu khác với mã nguồn
// Không chứa credential: sau khi import, chọn credential Header Auth cho các node ghi trong README.
import { readFileSync, writeFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const code = path => readFileSync(join(ROOT, 'code', path), 'utf8').replace(/\r\n/g, '\n').trim();

/** Mã Code node: thêm cấu hình chung cho node kiểm tra đầu vào, thêm hàm fail() khi script dùng tới. */
export function script(path) {
  let body = code(path);
  const parts = [];
  if (path.endsWith('validate.js')) parts.push(code('shared/config.js'));
  if (/\bfail\(/.test(body) && !/const fail =/.test(body)) parts.push(code('shared/fail.js'));
  parts.push(body);
  return parts.join('\n\n');
}

const uuid = seed => {
  const hex = createHash('sha256').update(seed).digest('hex');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-4${hex.slice(13, 16)}-8${hex.slice(17, 20)}-${hex.slice(20, 32)}`;
};

const SERVER_AUTH = { authentication: 'genericCredentialType', genericAuthType: 'httpHeaderAuth' };
const FULL = timeout => ({ response: { response: { fullResponse: true, neverError: true } }, timeout });
const cfg = (node, key) => `$('${node}').first().json.config.${key}`;

function codeNode(name, path) {
  return { name, type: 'n8n-nodes-base.code', typeVersion: 2, parameters: { jsCode: script(path) } };
}

function ifNode(name, expression) {
  return {
    name, type: 'n8n-nodes-base.if', typeVersion: 2.4,
    parameters: {
      conditions: {
        options: { caseSensitive: true, leftValue: '', typeValidation: 'strict', version: 4 },
        conditions: [{
          id: uuid(`${name}:condition`), leftValue: `={{ ${expression} }}`, rightValue: '',
          operator: { type: 'boolean', operation: 'true', singleValue: true }
        }],
        combinator: 'and'
      },
      options: {}
    }
  };
}

function http(name, method, url, { body, auth = false, timeout = 30000, headers, file = false, multipart = false } = {}) {
  const parameters = { method, url: `=${url}` };
  if (auth) Object.assign(parameters, SERVER_AUTH);
  if (headers) {
    parameters.sendHeaders = true;
    parameters.headerParameters = { parameters: Object.entries(headers).map(([n, v]) => ({ name: n, value: `={{ ${v} }}` })) };
  }
  if (body) Object.assign(parameters, { sendBody: true, specifyBody: 'json', jsonBody: `={{ ${body} }}` });
  if (multipart) {
    Object.assign(parameters, {
      sendBody: true, contentType: 'multipart-form-data',
      bodyParameters: { parameters: [{ parameterType: 'formBinaryData', name: 'file', inputDataFieldName: 'data' }] }
    });
  }
  parameters.options = file ? { response: { response: { responseFormat: 'file' } }, timeout } : FULL(timeout);
  const node = { name, type: 'n8n-nodes-base.httpRequest', typeVersion: 4.5, parameters };
  if (file) node.onError = 'continueRegularOutput';
  return node;
}

function webhook(path) {
  return {
    name: 'Webhook', type: 'n8n-nodes-base.webhook', typeVersion: 2.2, webhookId: uuid(path),
    parameters: { httpMethod: 'POST', path, authentication: 'headerAuth', responseMode: 'responseNode', options: {} }
  };
}

function respond() {
  return {
    name: 'Respond', type: 'n8n-nodes-base.respondToWebhook', typeVersion: 1.5,
    parameters: {
      respondWith: 'json', responseBody: '={{ JSON.stringify($json.response) }}',
      options: { responseCode: '={{ $json.statusCode }}' }
    }
  };
}

/** Ghép node + nối dây. links: [from, to, outputIndex] (IF: 0 = đúng, 1 = sai). */
function workflow(name, layout, links, tag) {
  const nodes = layout.map(([node, x, y]) => ({ id: uuid(`${name}:${node.name}`), position: [x, y], ...node }));
  const names = new Set(nodes.map(node => node.name));
  const connections = {};
  for (const [from, to, output = 0] of links) {
    if (!names.has(from) || !names.has(to)) throw new Error(`Nối sai: ${from} -> ${to}`);
    const outputs = (connections[from] ??= { main: [] }).main;
    while (outputs.length <= output) outputs.push([]);
    outputs[output].push({ node: to, type: 'main', index: 0 });
  }
  return {
    name, nodes, pinData: {}, connections, active: false,
    settings: { executionOrder: 'v1', binaryMode: 'separate', saveDataSuccessExecution: 'none' },
    meta: { templateCredsSetupCompleted: false },
    tags: [{ name: tag }]
  };
}

export function chatWorkflow() {
  const V = 'Validate Request';
  const nodes = [
    [webhook('studyconnect/ai/v3/chat'), 0, 300],
    [codeNode(V, 'chat/validate.js'), 220, 300],
    [ifNode('Valid?', '$json.ok'), 440, 300],
    [http('Authorize Grant', 'POST', `{{ ${cfg(V, 'serverUrl')} }}/internal/ai/rag/authorize`,
      { body: `{ grantToken: $('${V}').first().json.grantToken }`, auth: true, timeout: 10000 }), 660, 200],
    [codeNode('Plan Route', 'chat/plan.js'), 880, 200],
    [ifNode('Authorized?', '$json.ok'), 1100, 200],
    [ifNode('Read Whole File?', "$json.route === 'file'"), 1320, 100],
    [http('Fetch File', 'GET', "{{ $('Plan Route').first().json.fileUrl }}", { auth: true, file: true, timeout: 60000,
      headers: { 'X-StudyConnect-AI-Grant': `$('${V}').first().json.grantToken` } }), 1540, -100],
    [codeNode('Prepare File', 'chat/prepare-file.js'), 1760, -100],
    [ifNode('File Ready?', '$json.ok'), 1980, -100],
    [ifNode('Use Vision?', '$json.vision === true'), 2200, -200],
    [http('Extract Text', 'POST', `{{ ${cfg(V, 'extractorUrl')} }}/extract`, { multipart: true, timeout: 300000 }), 2420, -100],
    [codeNode('Read Extraction', 'chat/read-extraction.js'), 2640, -100],
    [ifNode('Text Ready?', '$json.ok'), 2860, -100],
    [ifNode('Search Documents?', "['document', 'search'].includes($json.route)"), 1540, 300],
    [http('Embed Question', 'POST', `{{ ${cfg(V, 'ollamaUrl')} }}/api/embed`,
      { body: `{ model: ${cfg(V, 'embeddingModel')}, input: $('${V}').first().json.question, keep_alive: '30m' }`, timeout: 60000 }), 1760, 400],
    [http('Search Qdrant', 'POST', `{{ ${cfg(V, 'qdrantUrl')} }}/collections/{{ ${cfg(V, 'collection')} }}/points/query`,
      { body: `{ query: $('Embed Question').first().json.body?.embeddings?.[0] ?? [], limit: ${cfg(V, 'topK')} * 3, ` +
          `score_threshold: ${cfg(V, 'minScore')}, with_payload: true, with_vector: false, filter: $('Plan Route').first().json.qdrantFilter }`,
        timeout: 15000 }), 1980, 400],
    [codeNode('Collect Candidates', 'chat/collect-candidates.js'), 2200, 400],
    [ifNode('Candidates Ready?', '$json.ok'), 2420, 400],
    [http('Filter Sources', 'POST', `{{ ${cfg(V, 'serverUrl')} }}/internal/ai/rag/filter`,
      { body: `{ grantToken: $('${V}').first().json.grantToken, candidates: $json.candidates }`, auth: true, timeout: 10000 }), 2640, 300],
    [codeNode('Build Context', 'chat/build-context.js'), 2860, 300],
    [ifNode('Context Ready?', '$json.ok && !$json.direct && !$json.fallbackFile'), 3080, 300],
    [ifNode('Read Document Instead?', '$json.fallbackFile === true'), 3300, 500],
    [codeNode('Build Messages', 'chat/build-messages.js'), 3300, 100],
    [http('Generate Answer', 'POST', `{{ ${cfg(V, 'ollamaUrl')} }}/api/chat`,
      { body: `{ model: $json.model, messages: $json.messages, stream: false, keep_alive: '30m', ` +
          `options: { temperature: 0.3, num_ctx: ${cfg(V, 'numCtx')} } }`, timeout: 300000 }), 3520, 100],
    [codeNode('Format Answer', 'chat/format-answer.js'), 3740, 100],
    [codeNode('Early Reply', 'chat/early-reply.js'), 3520, 700],
    [respond(), 3960, 300]
  ];
  const links = [
    ['Webhook', V], [V, 'Valid?'], ['Valid?', 'Authorize Grant', 0], ['Valid?', 'Early Reply', 1],
    ['Authorize Grant', 'Plan Route'], ['Plan Route', 'Authorized?'],
    ['Authorized?', 'Read Whole File?', 0], ['Authorized?', 'Early Reply', 1],
    ['Read Whole File?', 'Fetch File', 0], ['Read Whole File?', 'Search Documents?', 1],
    ['Fetch File', 'Prepare File'], ['Prepare File', 'File Ready?'],
    ['File Ready?', 'Use Vision?', 0], ['File Ready?', 'Early Reply', 1],
    ['Use Vision?', 'Build Messages', 0], ['Use Vision?', 'Extract Text', 1],
    ['Extract Text', 'Read Extraction'], ['Read Extraction', 'Text Ready?'],
    ['Text Ready?', 'Build Messages', 0], ['Text Ready?', 'Early Reply', 1],
    ['Search Documents?', 'Embed Question', 0], ['Search Documents?', 'Build Messages', 1],
    ['Embed Question', 'Search Qdrant'], ['Search Qdrant', 'Collect Candidates'], ['Collect Candidates', 'Candidates Ready?'],
    ['Candidates Ready?', 'Filter Sources', 0], ['Candidates Ready?', 'Early Reply', 1],
    ['Filter Sources', 'Build Context'], ['Build Context', 'Context Ready?'],
    ['Context Ready?', 'Build Messages', 0], ['Context Ready?', 'Read Document Instead?', 1],
    ['Read Document Instead?', 'Fetch File', 0], ['Read Document Instead?', 'Early Reply', 1],
    ['Build Messages', 'Generate Answer'], ['Generate Answer', 'Format Answer'], ['Format Answer', 'Respond'],
    ['Early Reply', 'Respond']
  ];
  return workflow('StudyConnect - 02 - Nexora Chat & RAG (v3)', nodes, links, 'studyconnect-v3');
}

export function ingestWorkflow() {
  const V = 'Validate Ingest';
  const docFilter = `{ must: [ { key: 'metadata.source_type', match: { value: 'document' } }, ` +
    `{ key: 'metadata.source_id', match: { value: $('${V}').first().json.documentId } } ] }`;
  const collectionUrl = `{{ ${cfg(V, 'qdrantUrl')} }}/collections/{{ ${cfg(V, 'collection')} }}`;
  const nodes = [
    [webhook('studyconnect/ai/v3/documents/ingest'), 0, 300],
    [codeNode(V, 'ingest/validate.js'), 220, 300],
    [ifNode('Valid?', '$json.ok'), 440, 300],
    [ifNode('Remove Index?', "$json.action === 'remove'"), 660, 200],
    [http('Remove Vectors', 'POST', `${collectionUrl}/points/delete?wait=true`, { body: `{ filter: ${docFilter} }`, timeout: 30000 }), 880, 0],
    [codeNode('Finish Remove', 'ingest/finish-remove.js'), 1100, 0],
    [http('Authorize Grant', 'POST', `{{ ${cfg(V, 'serverUrl')} }}/internal/ai/rag/authorize`,
      { body: `{ grantToken: $('${V}').first().json.grantToken }`, auth: true, timeout: 10000 }), 880, 300],
    [codeNode('Check Grant', 'ingest/check-grant.js'), 1100, 300],
    [ifNode('Grant Valid?', '$json.ok'), 1320, 300],
    [http('Fetch Document', 'GET', '{{ $json.contentUrl }}', { auth: true, file: true, timeout: 120000,
      headers: { 'X-StudyConnect-AI-Grant': `$('${V}').first().json.grantToken` } }), 1540, 200],
    [codeNode('Prepare Document', 'ingest/prepare-document.js'), 1760, 200],
    [ifNode('Document Ready?', '$json.ok'), 1980, 200],
    [http('Extract Text', 'POST', `{{ ${cfg(V, 'extractorUrl')} }}/extract`, { multipart: true, timeout: 600000 }), 2200, 100],
    [codeNode('Chunk Pages', 'ingest/chunk-pages.js'), 2420, 100],
    [ifNode('Chunks Ready?', '$json.ok'), 2640, 100],
    [http('Embed Chunks', 'POST', `{{ ${cfg(V, 'ollamaUrl')} }}/api/embed`,
      { body: `{ model: ${cfg(V, 'embeddingModel')}, input: $json.batch.map(chunk => chunk.text), keep_alive: '10m' }`, timeout: 300000 }), 2860, 0],
    [codeNode('Build Points', 'ingest/build-points.js'), 3080, 0],
    [ifNode('Points Ready?', '$json.ok'), 3300, 0],
    [http('Get Collection', 'GET', collectionUrl, { timeout: 15000 }), 3520, -100],
    [codeNode('Check Collection', 'ingest/check-collection.js'), 3740, -100],
    [ifNode('Collection Ok?', '$json.ok'), 3960, -100],
    [ifNode('Create Collection?', '$json.create === true'), 4180, -200],
    [http('Create Collection', 'PUT', collectionUrl,
      { body: `{ vectors: { size: $json.size, distance: 'Cosine' } }`, timeout: 30000 }), 4400, -300],
    [http('Delete Old Vectors', 'POST', `${collectionUrl}/points/delete?wait=true`, { body: `{ filter: ${docFilter} }`, timeout: 60000 }), 4620, -200],
    [codeNode('Split Upserts', 'ingest/split-upserts.js'), 4840, -200],
    [http('Upsert Points', 'PUT', `${collectionUrl}/points?wait=true`, { body: '{ points: $json.points }', timeout: 120000 }), 5060, -200],
    [codeNode('Finish Index', 'ingest/finish-index.js'), 5280, -200],
    [codeNode('Early Reply', 'ingest/early-reply.js'), 4180, 500],
    [respond(), 5500, 200]
  ];
  const links = [
    ['Webhook', V], [V, 'Valid?'], ['Valid?', 'Remove Index?', 0], ['Valid?', 'Early Reply', 1],
    ['Remove Index?', 'Remove Vectors', 0], ['Remove Index?', 'Authorize Grant', 1],
    ['Remove Vectors', 'Finish Remove'], ['Finish Remove', 'Respond'],
    ['Authorize Grant', 'Check Grant'], ['Check Grant', 'Grant Valid?'],
    ['Grant Valid?', 'Fetch Document', 0], ['Grant Valid?', 'Early Reply', 1],
    ['Fetch Document', 'Prepare Document'], ['Prepare Document', 'Document Ready?'],
    ['Document Ready?', 'Extract Text', 0], ['Document Ready?', 'Early Reply', 1],
    ['Extract Text', 'Chunk Pages'], ['Chunk Pages', 'Chunks Ready?'],
    ['Chunks Ready?', 'Embed Chunks', 0], ['Chunks Ready?', 'Early Reply', 1],
    ['Embed Chunks', 'Build Points'], ['Build Points', 'Points Ready?'],
    ['Points Ready?', 'Get Collection', 0], ['Points Ready?', 'Early Reply', 1],
    ['Get Collection', 'Check Collection'], ['Check Collection', 'Collection Ok?'],
    ['Collection Ok?', 'Create Collection?', 0], ['Collection Ok?', 'Early Reply', 1],
    ['Create Collection?', 'Create Collection', 0], ['Create Collection?', 'Delete Old Vectors', 1],
    ['Create Collection', 'Delete Old Vectors'], ['Delete Old Vectors', 'Split Upserts'],
    ['Split Upserts', 'Upsert Points'], ['Upsert Points', 'Finish Index'], ['Finish Index', 'Respond'],
    ['Early Reply', 'Respond']
  ];
  return workflow('StudyConnect - 01 - Document Ingestion & OCR (v3)', nodes, links, 'studyconnect-v3');
}

export const OUTPUTS = {
  'studyconnect-v3-chat.json': chatWorkflow,
  'studyconnect-v3-document-ingestion.json': ingestWorkflow
};

const serialize = value => JSON.stringify(value, null, 2) + '\n';

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const check = process.argv.includes('--check');
  let stale = 0;
  for (const [file, build] of Object.entries(OUTPUTS)) {
    const target = join(ROOT, 'workflows', file);
    const text = serialize(build());
    if (check) {
      let saved = '';
      try { saved = readFileSync(target, 'utf8').replace(/\r\n/g, '\n'); } catch { saved = ''; }
      if (saved !== text) { stale++; console.error(`${file}: khác mã nguồn, chạy lại build-workflows.mjs`); }
    } else {
      writeFileSync(target, text);
      console.log(`Đã ghi workflows/${file}`);
    }
  }
  if (stale) process.exit(1);
}
