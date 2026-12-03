/**
 * MusicFree 插件宿主（对齐 MusicFreeDesktop 的 sandbox 思路）
 * - vm 执行 module.exports 插件
 * - require 白名单：axios(用 fetch 实现) / he / qs / crypto-js 等
 * - stdin/stdout JSON 行协议：{id, op, ...} → {id, ok, data|error}
 *
 * 无 npm 依赖：Node 18+ 自带 fetch；crypto 用 node:crypto。
 */
'use strict';

const vm = require('vm');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

// ---------------------------------------------------------------- axios (fetch)

function axiosFactory() {
  async function request(config) {
    let method = (config.method || 'get').toUpperCase();
    let url = config.url || '';
    const headers = Object.assign({}, config.headers || {});
    let body;
    let data = config.data;

    // QQ 桌面搜索 musicu.fcg 常被风控空列表；改走公开 soso 并回填插件结构
    if (
      url.includes('u.y.qq.com/cgi-bin/musicu.fcg') &&
      data &&
      typeof data === 'object' &&
      JSON.stringify(data).includes('DoSearchForQQMusicDesktop')
    ) {
      const param = (data.req_1 && data.req_1.param) || {};
      const q = encodeURIComponent(param.query || '');
      const p = param.page_num || 1;
      const n = param.num_per_page || 20;
      const sosoUrl =
        'https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=' +
        p +
        '&n=' +
        n +
        '&w=' +
        q +
        '&cr=1&catZhida=1';
      const resp = await fetch(sosoUrl, {
        headers: {
          Referer: 'https://y.qq.com/',
          'User-Agent':
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
        },
      });
      const sj = await resp.json();
      const song = (sj.data && sj.data.song) || {};
      const wrapped = {
        req_1: {
          code: 0,
          data: {
            meta: { sum: song.totalnum || 0, curpage: p },
            body: { song: { list: song.list || [] } },
          },
        },
      };
      return {
        status: resp.status,
        statusText: resp.statusText,
        data: wrapped,
        headers: {},
        config,
        request: {},
      };
    }

    if (config.params) {
      const usp = new URLSearchParams();
      for (const [k, v] of Object.entries(config.params)) {
        if (v !== undefined && v !== null && v !== '') usp.append(k, String(v));
      }
      const q = usp.toString();
      if (q) url += (url.includes('?') ? '&' : '?') + q;
    }

    if (data !== undefined && data !== null && method !== 'GET' && method !== 'HEAD') {
      if (typeof data === 'string') {
        body = data;
      } else {
        body = JSON.stringify(data);
        if (!Object.keys(headers).some((k) => k.toLowerCase() === 'content-type')) {
          headers['Content-Type'] = 'application/json;charset=UTF-8';
        }
      }
    }

    const init = { method, headers, body, redirect: 'follow' };
    const resp = await fetch(url, init);
    const text = await resp.text();
    let parsed;
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = text;
    }
    const respHeaders = {};
    resp.headers.forEach((v, k) => {
      respHeaders[k] = v;
    });
    const result = {
      status: resp.status,
      statusText: resp.statusText,
      data: parsed,
      headers: respHeaders,
      config,
      request: {},
    };
    if (resp.status >= 400) {
      const err = new Error('Request failed with status code ' + resp.status);
      err.response = result;
      err.config = config;
      throw err;
    }
    return result;
  }

  const fn = (config) => request(config);
  fn.request = request;
  fn.get = (url, cfg) => request(Object.assign({}, cfg, { url, method: 'get' }));
  fn.post = (url, data, cfg) => request(Object.assign({}, cfg, { url, method: 'post', data }));
  fn.put = (url, data, cfg) => request(Object.assign({}, cfg, { url, method: 'put', data }));
  fn.delete = (url, cfg) => request(Object.assign({}, cfg, { url, method: 'delete' }));
  fn.head = (url, cfg) => request(Object.assign({}, cfg, { url, method: 'head' }));
  fn.patch = (url, data, cfg) => request(Object.assign({}, cfg, { url, method: 'patch', data }));
  fn.defaults = { timeout: 2000, headers: {} };
  fn.isAxiosError = (e) => !!(e && e.isAxiosError);
  return fn;
}

// ---------------------------------------------------------------- 轻量模块

function heModule() {
  const decode = (s) =>
    String(s)
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"')
      .replace(/&#0*39;/g, "'")
      .replace(/&apos;/g, "'")
      .replace(/&nbsp;/g, ' ')
      .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
      .replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)))
      .replace(/&amp;/g, '&');
  const encode = (s) =>
    String(s)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  return { decode, encode, default: { decode, encode } };
}

function qsModule() {
  const stringify = (obj) => {
    if (obj == null) return '';
    if (typeof obj === 'string') return obj;
    const usp = new URLSearchParams();
    const walk = (o, prefix) => {
      if (o == null) return;
      if (typeof o !== 'object') {
        usp.append(prefix, String(o));
        return;
      }
      if (Array.isArray(o)) {
        o.forEach((v, i) => walk(v, prefix ? `${prefix}[${i}]` : String(i)));
        return;
      }
      for (const [k, v] of Object.entries(o)) walk(v, prefix ? `${prefix}[${k}]` : k);
    };
    walk(obj, '');
    return usp.toString();
  };
  const parse = (s) => {
    const out = {};
    if (!s) return out;
    new URLSearchParams(String(s)).forEach((v, k) => {
      out[k] = v;
    });
    return out;
  };
  return { stringify, parse, default: { stringify, parse } };
}

function cryptoJsModule() {
  const wordArrayFromBuf = (buf) => {
    const hex = Buffer.from(buf).toString('hex');
    return {
      sigBytes: buf.length,
      words: hex,
      toString(enc) {
        const name = enc && enc.name ? String(enc.name) : String(enc || 'Hex');
        if (/utf/i.test(name)) return Buffer.from(buf).toString('utf8');
        if (/base64/i.test(name)) return Buffer.from(buf).toString('base64');
        if (/latin/i.test(name)) return Buffer.from(buf).toString('latin1');
        return hex;
      },
    };
  };
  const hash = (algo, msg) =>
    wordArrayFromBuf(crypto.createHash(algo).update(String(msg), 'utf8').digest());
  const enc = {
    Hex: { name: 'Hex' },
    Utf8: { name: 'Utf8' },
    UTF8: { name: 'Utf8' },
    Latin1: { name: 'Latin1' },
    Base64: {
      name: 'Base64',
      parse(s) {
        return wordArrayFromBuf(Buffer.from(String(s), 'base64'));
      },
      stringify(wa) {
        if (wa && wa.words && typeof wa.words === 'string') {
          return Buffer.from(wa.words, 'hex').toString('base64');
        }
        return '';
      },
    },
  };
  const api = {
    MD5: (m) => hash('md5', m),
    SHA1: (m) => hash('sha1', m),
    SHA256: (m) => hash('sha256', m),
    SHA512: (m) => hash('sha512', m),
    enc,
    AES: {
      encrypt(msg, key) {
        const k = Buffer.from(String(key), 'utf8').subarray(0, 16).padEnd(16, '\0');
        const cipher = crypto.createCipheriv('aes-128-ecb', k, null);
        const out = Buffer.concat([cipher.update(String(msg), 'utf8'), cipher.final()]);
        return { toString: () => out.toString('hex') };
      },
    },
    default: null,
  };
  api.default = api;
  return api;
}

function dayjsModule() {
  const wrap = (ms) => ({
    valueOf: () => ms,
    unix: () => Math.floor(ms / 1000),
    format: (p) => {
      const d = new Date(ms);
      const pad = (n) => String(n).padStart(2, '0');
      return String(p || 'YYYY-MM-DD')
        .replace('YYYY', String(d.getFullYear()))
        .replace('MM', pad(d.getMonth() + 1))
        .replace('DD', pad(d.getDate()))
        .replace('HH', pad(d.getHours()))
        .replace('mm', pad(d.getMinutes()))
        .replace('ss', pad(d.getSeconds()));
    },
  });
  const dayjs = (input) => {
    if (typeof input === 'number') return wrap(input < 1e12 ? input * 1000 : input);
    if (input instanceof Date) return wrap(input.getTime());
    if (input == null) return wrap(Date.now());
    const t = Date.parse(input);
    return wrap(Number.isNaN(t) ? Date.now() : t);
  };
  dayjs.unix = (s) => wrap(Number(s) * 1000);
  dayjs.now = () => wrap(Date.now());
  dayjs.default = dayjs;
  return dayjs;
}

function bigIntegerModule() {
  const bigInt = (v) => BigInt(v == null ? 0 : v);
  bigInt.default = bigInt;
  return bigInt;
}

function createRequire() {
  const cache = {};
  return function _require(id) {
    if (cache[id]) return cache[id];
    let mod;
    switch (id) {
      case 'axios':
        mod = axiosFactory();
        break;
      case 'he':
        mod = heModule();
        break;
      case 'qs':
        mod = qsModule();
        break;
      case 'crypto-js':
        mod = cryptoJsModule();
        break;
      case 'dayjs':
        mod = dayjsModule();
        break;
      case 'big-integer':
        mod = bigIntegerModule();
        break;
      case 'cheerio':
      case 'webdav':
      case '@musicfree/storage':
      case 'musicfree/storage':
        mod = { default: {}, getItem: () => null, setItem: () => {}, removeItem: () => {} };
        break;
      default:
        throw new Error('Module "' + id + '" is not available in plugin sandbox');
    }
    if (mod && typeof mod === 'object' && !mod.default) mod.default = mod;
    cache[id] = mod;
    return mod;
  };
}

// ---------------------------------------------------------------- 插件执行

function executePlugin(code, pluginPath) {
  const moduleExports = {};
  const moduleObj = { exports: moduleExports, loaded: false };
  const _require = createRequire();
  const env = {
    getUserVariables: () => ({}),
    userVariables: {},
    os: process.platform,
    appVersion: '2.4.7-dango',
    lang: 'zh-CN',
  };
  const _process = {
    platform: process.platform,
    version: '2.4.7-dango',
    env,
  };
  const sandbox = {
    module: moduleObj,
    exports: moduleExports,
    require: _require,
    __musicfree_require: _require,
    console: {
      log: (...a) => console.error('[plugin]', ...a),
      warn: (...a) => console.error('[plugin:warn]', ...a),
      error: (...a) => console.error('[plugin:error]', ...a),
      info: (...a) => console.error('[plugin]', ...a),
      debug: () => {},
      trace: () => {},
    },
    env,
    process: _process,
    setTimeout,
    clearTimeout,
    setInterval,
    clearInterval,
    Promise,
    URL,
    URLSearchParams,
    TextEncoder,
    TextDecoder,
    encodeURIComponent,
    decodeURIComponent,
    encodeURI,
    decodeURI,
    escape,
    unescape,
    btoa: (s) => Buffer.from(String(s), 'binary').toString('base64'),
    atob: (s) => Buffer.from(String(s), 'base64').toString('binary'),
    Buffer,
    JSON,
    Math,
    Number,
    String,
    Boolean,
    Array,
    Object,
    Date,
    RegExp,
    Error,
    TypeError,
    RangeError,
    SyntaxError,
    Map,
    Set,
    WeakMap,
    WeakSet,
    Symbol,
    parseInt,
    parseFloat,
    isNaN,
    isFinite,
    NaN,
    Infinity,
    undefined,
  };
  sandbox.globalThis = sandbox;
  sandbox.global = sandbox;
  sandbox.window = sandbox;
  sandbox.self = sandbox;

  const context = vm.createContext(sandbox, { name: 'musicfree-plugin' });
  const script = new vm.Script(code, { filename: pluginPath || 'plugin.js' });
  script.runInContext(context, { timeout: 15000 });

  let instance = moduleObj.exports;
  if (instance && instance.default) instance = instance.default;
  if (!instance || typeof instance !== 'object' || !instance.platform) {
    throw new Error('Plugin has no platform defined (not a MusicFree plugin?)');
  }
  return { instance, context };
}

// ---------------------------------------------------------------- JSON-RPC

function send(obj) {
  process.stdout.write(JSON.stringify(obj) + '\n');
}

function pickPluginUrl(jsonText) {
  const data = JSON.parse(jsonText);
  const list = Array.isArray(data) ? data : data.plugins || [];
  for (const p of list) {
    const u = p && (p.url || p.srcUrl || p.src);
    if (typeof u === 'string' && u) return u;
  }
  return null;
}

async function download(url) {
  const resp = await fetch(url, {
    headers: { 'User-Agent': 'Mozilla/5.0', Referer: 'https://musicfree.catcat.work/' },
    redirect: 'follow',
  });
  if (!resp.ok) throw new Error('Download failed HTTP ' + resp.status + ' ' + url);
  return await resp.text();
}

async function handle(msg) {
  const op = msg.op;
  if (op === 'load') {
    let code = msg.code;
    let source = msg.source || 'memory';
    if (!code && msg.path) {
      if (/^https?:/i.test(msg.path)) {
        let text = await download(msg.path);
        // plugins.json 订阅
        const head = text.trim().slice(0, 200);
        if (msg.path.endsWith('.json') || head.startsWith('[') || head.includes('"plugins"')) {
          const nextUrl = pickPluginUrl(text);
          if (!nextUrl) throw new Error('No plugin url in plugins.json');
          text = await download(nextUrl);
          source = nextUrl;
        }
        code = text;
      } else {
        code = fs.readFileSync(msg.path, 'utf8');
        source = msg.path;
      }
    }
    if (!code) throw new Error('No plugin code');
    const { instance } = executePlugin(code, source);
    current = { instance, source };
    return {
      platform: instance.platform,
      version: instance.version || '',
      source,
      methods: Object.keys(instance).filter((k) => typeof instance[k] === 'function'),
    };
  }
  if (op === 'status') {
    if (!current) throw new Error('No plugin loaded');
    return {
      platform: current.instance.platform,
      source: current.source,
      methods: Object.keys(current.instance).filter((k) => typeof current.instance[k] === 'function'),
    };
  }
  if (!current) throw new Error('No plugin loaded');
  const method = msg.method;
  const fn = current.instance[method];
  if (typeof fn !== 'function') throw new Error('Method not implemented: ' + method);
  const result = await fn.apply(current.instance, msg.args || []);
  return result === undefined ? null : result;
}

let current = null;
let buf = '';
process.stdin.setEncoding('utf8');
process.stdin.on('data', (chunk) => {
  buf += chunk;
  let idx;
  while ((idx = buf.indexOf('\n')) >= 0) {
    let line = buf.slice(0, idx).trim();
    buf = buf.slice(idx + 1);
    if (!line) continue;
    let msg;
    try {
      // Java 侧用 Base64 传 JSON，避免 Windows 管道编码问题
      if (/^[A-Za-z0-9+/=]+$/.test(line) && line.length > 8) {
        msg = JSON.parse(Buffer.from(line, 'base64').toString('utf8'));
      } else {
        msg = JSON.parse(line);
      }
    } catch (e) {
      send({ id: null, ok: false, error: 'Invalid JSON: ' + e.message });
      continue;
    }
    Promise.resolve()
      .then(() => handle(msg))
      .then((data) => send({ id: msg.id, ok: true, data }))
      .catch((e) =>
        send({ id: msg.id, ok: false, error: (e && e.message) || String(e) }),
      );
  }
});
process.stdin.on('end', () => process.exit(0));

send({ ok: true, ready: true, pid: process.pid });
