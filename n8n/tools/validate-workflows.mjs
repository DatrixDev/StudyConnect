// Kiểm tra các workflow trong n8n/workflows trước khi import:
//   - JSON hợp lệ, tên node không trùng, mọi dây nối trỏ tới node có thật;
//   - mã Code node biên dịch được và mọi $('Tên node') đều tồn tại;
//   - không chứa credential id, token, mật khẩu hay khóa API;
//   - đường dẫn webhook không trùng nhau;
//   - workflow v3 khớp với mã nguồn trong n8n/code (build-workflows.mjs).
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { OUTPUTS } from './build-workflows.mjs';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
const SECRETS = [
  [/aig_[A-Za-z0-9_-]{10,}/, 'grant token'],
  [/Bearer\s+[A-Za-z0-9._-]{16,}/, 'Bearer token'],
  [/"(password|passwd|secret|apiKey|api_key)"\s*:\s*"[^"]+"/i, 'mật khẩu/khóa'],
  [/sk-[A-Za-z0-9]{20,}/, 'khóa API'],
  [/eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}/, 'JWT']
];

export function validate(file, text) {
  const errors = [];
  const warnings = [];
  let workflow;
  try {
    workflow = JSON.parse(text);
  } catch (error) {
    return { errors: [`JSON lỗi: ${error.message}`], warnings, webhooks: [] };
  }
  for (const [pattern, label] of SECRETS) if (pattern.test(text)) errors.push(`Có vẻ chứa ${label}`);
  const names = new Set();
  const webhooks = [];
  for (const node of workflow.nodes ?? []) {
    if (names.has(node.name)) errors.push(`Trùng tên node "${node.name}"`);
    names.add(node.name);
    if (node.credentials) {
      for (const [type, value] of Object.entries(node.credentials)) {
        const message = `Node "${node.name}" gắn credential ${type}${value?.id ? ` (id ${value.id})` : ''}`;
        (file.includes('-v3-') ? errors : warnings).push(message);
      }
    }
    if (node.type === 'n8n-nodes-base.webhook') webhooks.push(node.parameters?.path);
  }
  for (const node of workflow.nodes ?? []) {
    if (node.type !== 'n8n-nodes-base.code') continue;
    const source = node.parameters?.jsCode ?? '';
    try {
      new AsyncFunction('$', '$input', '$env', source);
    } catch (error) {
      errors.push(`Code node "${node.name}" không biên dịch được: ${error.message}`);
    }
    for (const match of source.matchAll(/\$\('([^']+)'\)/g)) {
      if (!names.has(match[1])) errors.push(`Code node "${node.name}" tham chiếu node không tồn tại "${match[1]}"`);
    }
  }
  for (const node of workflow.nodes ?? []) {
    const params = JSON.stringify(node.parameters ?? {});
    if (node.type === 'n8n-nodes-base.code') continue;
    for (const match of params.matchAll(/\$\('([^']+)'\)/g)) {
      if (!names.has(match[1])) errors.push(`Node "${node.name}" tham chiếu node không tồn tại "${match[1]}"`);
    }
  }
  for (const [from, value] of Object.entries(workflow.connections ?? {})) {
    if (!names.has(from)) errors.push(`Dây nối từ node không tồn tại "${from}"`);
    for (const outputs of Object.values(value)) {
      for (const output of outputs ?? []) {
        for (const link of output ?? []) if (!names.has(link.node)) errors.push(`Dây nối tới node không tồn tại "${link.node}"`);
      }
    }
  }
  return { errors, warnings, webhooks };
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const folder = join(ROOT, 'workflows');
  let failed = 0;
  const seen = new Map();
  for (const file of readdirSync(folder).filter(name => name.endsWith('.json')).sort()) {
    const text = readFileSync(join(folder, file), 'utf8');
    const { errors, warnings, webhooks } = validate(file, text);
    for (const path of webhooks) {
      if (seen.has(path)) errors.push(`Webhook "${path}" trùng với ${seen.get(path)}`);
      seen.set(path, file);
    }
    if (OUTPUTS[file]) {
      const expected = JSON.stringify(OUTPUTS[file](), null, 2) + '\n';
      if (text.replace(/\r\n/g, '\n') !== expected) errors.push('Khác mã nguồn trong n8n/code: chạy node n8n/tools/build-workflows.mjs');
    }
    for (const warning of warnings) console.log(`  ! ${file}: ${warning}`);
    if (errors.length) {
      failed++;
      for (const error of errors) console.error(`  x ${file}: ${error}`);
    } else {
      console.log(`  ok ${file}`);
    }
  }
  process.exit(failed ? 1 : 0);
}
