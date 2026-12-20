// Chạy mã Code node như n8n: $input, $('Tên node'), $env, this.helpers.
import { script } from '../tools/build-workflows.mjs';

const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
const BLOCKED_ENV = new Proxy({}, { get() { throw new Error('access to env vars denied'); } });

export const item = (json, binary) => (binary ? { json, binary } : { json });

/**
 * @param path   tệp trong n8n/code
 * @param input  danh sách item đầu vào (hoặc một object json)
 * @param nodes  { 'Tên node': [item...] } các node đã chạy trước đó
 */
export async function run(path, { input = [], nodes = {}, env = BLOCKED_ENV, binaries = {} } = {}) {
  const items = Array.isArray(input) ? input : [item(input)];
  const $ = name => {
    const ran = Object.prototype.hasOwnProperty.call(nodes, name);
    const list = (nodes[name] ?? []).map(value => (value && value.json ? value : item(value)));
    return {
      isExecuted: ran,
      first: () => {
        if (!ran) throw new Error(`Node '${name}' chưa chạy`);
        return list[0];
      },
      all: () => {
        if (!ran) throw new Error(`Node '${name}' chưa chạy`);
        return list;
      }
    };
  };
  const $input = { first: () => items[0], all: () => items };
  const helpers = { getBinaryDataBuffer: async (index, key) => binaries[`${index}:${key}`] ?? Buffer.alloc(0) };
  const fn = new AsyncFunction('$', '$input', '$env', script(path));
  const result = await fn.call({ helpers }, $, $input, env);
  return result.map(value => value.json);
}

export const GRANT = 'aig_abcdefghijklmnop1234';
