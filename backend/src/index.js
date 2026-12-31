const ADMIN_NATIONAL_CODE = '6160069306';
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const UPDATE_MANIFEST_URLS = [
  'https://raw.githubusercontent.com/ahmadipcstore-bit/scan-answer/main/update.json',
  'https://cdn.jsdelivr.net/gh/ahmadipcstore-bit/scan-answer@main/update.json',
];
const CACHE_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const INPUT_MODE_OCR = 'ocr';
const INPUT_MODE_VISION = 'vision';
const INPUT_MODE_BOTH = 'both';
const DEFAULT_TIMEOUT_SECONDS = 30;
const MIN_TIMEOUT_SECONDS = 10;
const MAX_TIMEOUT_SECONDS = 120;
const MODEL_KIND_ONLINE = 'online';
const MODEL_KIND_LOCAL = 'local';
const DEFAULT_IMAGE_MAX_KB = 150;
const MIN_IMAGE_MAX_KB = 20;
const MAX_IMAGE_MAX_KB = 2048;
const DEFAULT_IMAGE_COMPRESS_PERCENT = 80;
const MIN_IMAGE_COMPRESS_PERCENT = 0;
const MAX_IMAGE_COMPRESS_PERCENT = 95;
const DEFAULT_THEME = 'classic';
const VALID_THEMES = ['classic', 'midnight', 'minimal', 'royal'];
const VISION_QUESTION_PLACEHOLDER = 'تصویر سؤال';
const VISION_INSTRUCTION = 'سؤال و گزینه‌ها در تصویر زیر مشخص است. پاسخ را طبق دستورالعمل بده.';
const MAX_IMAGE_BASE64_CHARS = 9_000_000;
const SAMPLE_PROMPT_QUESTION =
  'سؤال تست چهارگزینه‌ای:\n' +
  'کدام نرم‌افزار برای ویرایش تصویر است؟\n' +
  '۱) فتوشاپ\n۲) اکسل\n۳) ورد\n۴) پاورپوینت';
const DEFAULT_SYSTEM_PROMPT =
  'برات یه سوال میفرستم از حوضه طراحی چهره ، طراحی با نرم افزار، کامپیوتر، فتوشاپ، ایلوستریتور، ورد ، اکسل و هر برنامه اداری و تخصصی طراحی دیگه ، ' +
  'سوال به صورت چهار گزینه ای هستش اما ممکنه حروف اضافه و غلط املایی زیادی داشته باشه ، سعی کن خودت پیش‌بینی کنی که چه چیزی اشتباه نوشته شده ، ' +
  'از بین گزینه های موجود، بهترین و منطقی‌ترین جواب رو برگردون ، لازم نیست توضیحی درباره سوال یا جواب بدی ، فقط قالب جوابت اینجوری باشه مثال «گزینه ۴ : لپ تاپ»';

const CORS_HEADERS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'Authorization, Content-Type',
  'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE, OPTIONS',
};

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === 'OPTIONS') {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }
    try {
      if (!url.pathname.startsWith('/api/')) {
        return ok({ name: 'scan-answer-api', status: 'ok' });
      }
      const path = url.pathname.slice(5);
      if (path === 'health' && request.method === 'GET') {
        return ok({ status: 'ok', time: Date.now() });
      }
      if (path === 'login' && request.method === 'POST') {
        return await handleLogin(request, env);
      }
      if (path === 'logout' && request.method === 'POST') {
        return await handleLogout(request, env);
      }
      if (path === 'me' && request.method === 'GET') {
        return await handleMe(request, env);
      }
      if (path === 'ask' && request.method === 'POST') {
        return await handleAsk(request, env);
      }
      if (path === 'history' && request.method === 'GET') {
        return await handleHistory(request, env);
      }
      if (path === 'update' && request.method === 'GET') {
        return await handleUpdate(request);
      }
      if (path === 'download' && request.method === 'GET') {
        return await handleDownload(request);
      }
      if (path.startsWith('admin/')) {
        return await handleAdmin(request, env, path.slice(6));
      }
      return fail('مسیر درخواستی پیدا نشد.', 404);
    } catch (err) {
      console.error('Unhandled error:', err && err.stack ? err.stack : err);
      return fail('خطای داخلی سرور رخ داد.', 500);
    }
  },
};

function ok(data = {}, status = 200) {
  return json({ ok: true, ...data }, status);
}

function fail(error, status = 400) {
  return json({ ok: false, error }, status);
}

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      ...CORS_HEADERS,
    },
  });
}

async function readJson(request) {
  try {
    const text = await request.text();
    if (!text) return {};
    const data = JSON.parse(text);
    return data && typeof data === 'object' ? data : {};
  } catch (_) {
    throw new HttpError('بدنهٔ درخواست نامعتبر است.', 400);
  }
}

class HttpError extends Error {
  constructor(message, status = 400) {
    super(message);
    this.status = status;
  }
}

class AiError extends Error {
  constructor(message, kind = 'error', statusCode = 0, retryAfterMs = 0) {
    super(message);
    this.kind = kind;
    this.statusCode = statusCode;
    this.retryAfterMs = retryAfterMs;
  }
}

function parseHttpError(err, fallbackStatus = 500) {
  if (err instanceof HttpError) return { message: err.message, status: err.status };
  return { message: fallbackStatus >= 500 ? 'خطای داخلی سرور رخ داد.' : (err && err.message) || 'خطا', status: fallbackStatus };
}

function toHex(bytes) {
  let out = '';
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, '0');
  }
  return out;
}

function bytesToBase64(bytes) {
  let binary = '';
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary);
}

function base64ToBytes(value) {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function randomHex(byteLength = 32) {
  const bytes = new Uint8Array(byteLength);
  crypto.getRandomValues(bytes);
  return toHex(bytes);
}

async function sha256Hex(value) {
  const data = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest('SHA-256', data);
  return toHex(new Uint8Array(digest));
}

function safeEqual(a, b) {
  const x = String(a ?? '');
  const y = String(b ?? '');
  let diff = x.length ^ y.length;
  const len = Math.max(x.length, y.length);
  for (let i = 0; i < len; i++) {
    diff |= (x.charCodeAt(i) || 0) ^ (y.charCodeAt(i) || 0);
  }
  return diff === 0;
}

async function getEncryptionKey(env) {
  const raw = String(env.TOKEN_ENC_KEY || '').trim();
  if (!raw) throw new Error('TOKEN_ENC_KEY secret is missing');
  const bytes = base64ToBytes(raw);
  if (bytes.length !== 32) throw new Error('TOKEN_ENC_KEY must be 32 bytes (base64)');
  return crypto.subtle.importKey('raw', bytes, { name: 'AES-GCM' }, false, ['encrypt', 'decrypt']);
}

async function encryptSecret(env, plainText) {
  const text = String(plainText ?? '');
  if (!text) return '';
  const key = await getEncryptionKey(env);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const cipher = await crypto.subtle.encrypt(
    { name: 'AES-GCM', iv },
    key,
    new TextEncoder().encode(text)
  );
  return `v1:${bytesToBase64(iv)}:${bytesToBase64(new Uint8Array(cipher))}`;
}

async function decryptSecret(env, stored) {
  const value = String(stored ?? '');
  if (!value) return '';
  const parts = value.split(':');
  if (parts.length !== 3 || parts[0] !== 'v1') throw new Error('Stored secret format is invalid');
  const key = await getEncryptionKey(env);
  const iv = base64ToBytes(parts[1]);
  const cipher = base64ToBytes(parts[2]);
  const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv }, key, cipher);
  return new TextDecoder().decode(plain);
}

function normalizeCode(value) {
  return String(value ?? '').trim();
}

function isValidCode(code) {
  return /^\d{10}$/.test(code);
}

function normalizeUser(row) {
  const quotaTotal = Math.max(0, Number(row.quota_total) || 0);
  const used = Math.min(quotaTotal, Math.max(0, Number(row.used) || 0));
  return {
    code: String(row.code),
    name: String(row.name || ''),
    quotaTotal,
    quotaRemaining: Math.max(0, quotaTotal - used),
    questionCount: Math.max(0, Number(row.question_count) || 0),
    lastUsedAt: Math.max(0, Number(row.last_question_at) || 0),
  };
}

function publicModel(row) {
  return {
    id: String(row.id),
    label: String(row.label || ''),
    baseUrl: String(row.base_url || ''),
    model: String(row.model || ''),
    kind: normalizeModelKind(row.kind),
    systemPrompt: String(row.system_prompt || ''),
    enabled: Number(row.enabled) === 1,
    hasApiKey: !!String(row.api_key_enc || ''),
    lastStatus: String(row.last_status || ''),
    lastError: String(row.last_error || ''),
    lastLatencyMs: Math.max(0, Number(row.last_latency_ms) || 0),
    lastTestedAt: Math.max(0, Number(row.last_tested_at) || 0),
    lastUsedAt: Math.max(0, Number(row.last_used_at) || 0),
    cooldownUntil: Math.max(0, Number(row.cooldown_until) || 0),
    useCount: Math.max(0, Number(row.use_count) || 0),
    failCount: Math.max(0, Number(row.fail_count) || 0),
  };
}

function sessionFromAuth(auth) {
  if (auth.isAdmin) {
    return {
      nationalCode: ADMIN_NATIONAL_CODE,
      name: '',
      quotaTotal: -1,
      quotaRemaining: -1,
      isAdmin: true,
    };
  }
  const user = normalizeUser(auth.user);
  return {
    nationalCode: user.code,
    name: user.name,
    quotaTotal: user.quotaTotal,
    quotaRemaining: user.quotaRemaining,
    isAdmin: false,
  };
}

async function createSession(env, nationalCode, isAdmin) {
  const token = randomHex(32);
  const tokenHash = await sha256Hex(token);
  const now = Date.now();
  const expiresAt = now + SESSION_TTL_MS;
  await env.DB.prepare('DELETE FROM sessions WHERE expires_at < ?').bind(now).run();
  await env.DB.prepare(
    'INSERT INTO sessions (token_hash, national_code, is_admin, expires_at, created_at) VALUES (?, ?, ?, ?, ?)'
  )
    .bind(tokenHash, nationalCode, isAdmin ? 1 : 0, expiresAt, now)
    .run();
  return token;
}

async function getAuth(request, env) {
  const header = request.headers.get('Authorization') || '';
  if (!header.startsWith('Bearer ')) return null;
  const token = header.slice(7).trim();
  if (!token || token.length < 20) return null;
  const tokenHash = await sha256Hex(token);
  const session = await env.DB.prepare(
    'SELECT national_code, is_admin, expires_at FROM sessions WHERE token_hash = ?'
  )
    .bind(tokenHash)
    .first();
  if (!session) return null;
  if (Number(session.expires_at) < Date.now()) {
    await env.DB.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(tokenHash).run();
    return null;
  }
  if (Number(session.is_admin) === 1) {
    if (session.national_code !== ADMIN_NATIONAL_CODE) return null;
    return {
      tokenHash,
      nationalCode: ADMIN_NATIONAL_CODE,
      isAdmin: true,
      user: null,
    };
  }
  if (session.national_code === ADMIN_NATIONAL_CODE) return null;
  const user = await env.DB.prepare(
    'SELECT code, name, quota_total, used FROM users WHERE code = ?'
  )
    .bind(session.national_code)
    .first();
  if (!user) return null;
  return {
    tokenHash,
    nationalCode: String(user.code),
    isAdmin: false,
    user,
  };
}

async function requireAuth(request, env) {
  const auth = await getAuth(request, env);
  if (!auth) throw new HttpError('نشست شما منقضی شده است. لطفاً دوباره وارد شوید.', 401);
  return auth;
}

async function requireAdmin(request, env) {
  const auth = await requireAuth(request, env);
  if (!auth.isAdmin) throw new HttpError('دسترسی فقط برای مدیر مجاز است.', 403);
  return auth;
}

function normalizeInputMode(value) {
  const mode = String(value ?? '').trim().toLowerCase();
  if (mode === INPUT_MODE_VISION) return INPUT_MODE_VISION;
  if (mode === INPUT_MODE_BOTH) return INPUT_MODE_BOTH;
  if (mode === INPUT_MODE_OCR) return INPUT_MODE_OCR;
  return '';
}

async function getInputMode(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'input_mode'"
    ).first();
    const mode = normalizeInputMode(row && row.value);
    if (mode) return mode;
  } catch (_) {
    // The settings table may not exist yet on older databases.
  }
  return INPUT_MODE_OCR;
}

function normalizeTheme(value) {
  const theme = String(value ?? '').trim().toLowerCase();
  return VALID_THEMES.includes(theme) ? theme : '';
}

async function getTheme(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'theme'"
    ).first();
    const theme = normalizeTheme(row && row.value);
    if (theme) return theme;
  } catch (_) {
    // The settings table may not exist yet on older databases.
  }
  return DEFAULT_THEME;
}

function normalizeModelKind(value) {
  const kind = String(value ?? '').trim().toLowerCase();
  return kind === MODEL_KIND_LOCAL ? MODEL_KIND_LOCAL : MODEL_KIND_ONLINE;
}

function isLocalModel(row) {
  return normalizeModelKind(row && row.kind) === MODEL_KIND_LOCAL;
}

function normalizeImageMaxKb(value) {
  if (value === null || value === undefined || value === '') return null;
  const n = Number(value);
  if (!Number.isFinite(n)) return null;
  const rounded = Math.round(n);
  if (rounded < MIN_IMAGE_MAX_KB || rounded > MAX_IMAGE_MAX_KB) return null;
  return rounded;
}

async function getImageMaxKb(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'image_max_kb'"
    ).first();
    const parsed = normalizeImageMaxKb(row && row.value);
    if (parsed) return parsed;
  } catch (_) {
    // The settings table may not exist yet on older databases.
  }
  return DEFAULT_IMAGE_MAX_KB;
}

function normalizeImageCompressPercent(value) {
  if (value === null || value === undefined || value === '') return null;
  const n = Number(value);
  if (!Number.isFinite(n)) return null;
  const rounded = Math.round(n);
  if (rounded < MIN_IMAGE_COMPRESS_PERCENT || rounded > MAX_IMAGE_COMPRESS_PERCENT) return null;
  return rounded;
}

async function getImageCompressPercent(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'image_compress_percent'"
    ).first();
    const parsed = normalizeImageCompressPercent(row && row.value);
    if (parsed !== null) return parsed;
  } catch (_) {
    // The settings table may not exist yet on older databases.
  }
  return DEFAULT_IMAGE_COMPRESS_PERCENT;
}

function normalizeTimeoutSeconds(value) {
  if (value === null || value === undefined || value === '') return null;
  const n = Number(value);
  if (!Number.isFinite(n)) return null;
  const rounded = Math.round(n);
  if (rounded < MIN_TIMEOUT_SECONDS || rounded > MAX_TIMEOUT_SECONDS) return null;
  return rounded;
}

async function getTimeoutSeconds(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'timeout_seconds'"
    ).first();
    const parsed = normalizeTimeoutSeconds(row && row.value);
    if (parsed) return parsed;
  } catch (_) {
    // The settings table may not exist yet on older databases.
  }
  return DEFAULT_TIMEOUT_SECONDS;
}

async function putSetting(env, key, value, now) {
  await env.DB.prepare(
    'INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?) ' +
      'ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at'
  )
    .bind(key, value, now)
    .run();
}

async function verifyAdminPin(env, pin) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'admin_pin_verifier'"
    ).first();
    const stored = String((row && row.value) || '');
    if (stored) {
      const idx = stored.indexOf(':');
      if (idx > 0) {
        const salt = stored.slice(0, idx);
        const hash = stored.slice(idx + 1);
        const actual = await sha256Hex(`${salt}:${pin}`);
        return safeEqual(actual, hash);
      }
    }
  } catch (_) {
    // Fall back to the environment secret when the settings table is unavailable.
  }
  return !!env.ADMIN_PIN && safeEqual(pin, env.ADMIN_PIN);
}

async function handleLogin(request, env) {
  try {
    const body = await readJson(request);
    const code = normalizeCode(body.nationalCode);
    if (!isValidCode(code)) return fail('کد ملی باید ۱۰ رقم باشد.', 400);
    const inputMode = await getInputMode(env);
    const theme = await getTheme(env);
    const timeoutSeconds = await getTimeoutSeconds(env);
    const imageMaxKb = await getImageMaxKb(env);
    const imageCompressPercent = await getImageCompressPercent(env);

    if (code === ADMIN_NATIONAL_CODE) {
      const pin = String(body.pin ?? '').trim();
      if (!pin) return fail('رمز مدیر را وارد کنید.', 400);
      if (!(await verifyAdminPin(env, pin))) {
        return fail('رمز مدیر نادرست است.', 401);
      }
      const token = await createSession(env, ADMIN_NATIONAL_CODE, true);
      const session = {
        nationalCode: ADMIN_NATIONAL_CODE,
        name: '',
        quotaTotal: -1,
        quotaRemaining: -1,
        isAdmin: true,
        inputMode,
        theme,
        timeoutSeconds,
        imageMaxKb,
        imageCompressPercent,
      };
      return ok({ token, session });
    }

    const user = await env.DB.prepare(
      'SELECT code, name, quota_total, used FROM users WHERE code = ?'
    )
      .bind(code)
      .first();
    if (!user) return fail('این کد ملی در سیستم ثبت نشده است.', 404);
    const token = await createSession(env, code, false);
    const session = {
      nationalCode: String(user.code),
      name: String(user.name || ''),
      quotaTotal: Math.max(0, Number(user.quota_total) || 0),
      quotaRemaining: Math.max(0, Number(user.quota_total) - Number(user.used)),
      isAdmin: false,
      inputMode,
      theme,
      timeoutSeconds,
      imageMaxKb,
      imageCompressPercent,
    };
    return ok({ token, session });
  } catch (err) {
    const parsed = parseHttpError(err, 400);
    return fail(parsed.message, parsed.status);
  }
}

async function handleLogout(request, env) {
  try {
    const header = request.headers.get('Authorization') || '';
    if (header.startsWith('Bearer ')) {
      const token = header.slice(7).trim();
      if (token) {
        const tokenHash = await sha256Hex(token);
        await env.DB.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(tokenHash).run();
      }
    }
    return ok();
  } catch (err) {
    return fail('خروج ناموفق بود.', 500);
  }
}

async function handleMe(request, env) {
  try {
    const auth = await requireAuth(request, env);
    const inputMode = await getInputMode(env);
    const theme = await getTheme(env);
    const timeoutSeconds = await getTimeoutSeconds(env);
    const imageMaxKb = await getImageMaxKb(env);
    const imageCompressPercent = await getImageCompressPercent(env);
    return ok({
      session: {
        ...sessionFromAuth(auth),
        inputMode,
        theme,
        timeoutSeconds,
        imageMaxKb,
        imageCompressPercent,
      },
    });
  } catch (err) {
    const parsed = parseHttpError(err, 401);
    return fail(parsed.message, parsed.status);
  }
}

async function handleHistory(request, env) {
  try {
    const auth = await requireAuth(request, env);
    const url = new URL(request.url);
    const q = String(url.searchParams.get('q') || '').trim();
    const limit = clampLimit(url.searchParams.get('limit'), 60, 100);
    const like = `%${q}%`;
    const rows = q
      ? await env.DB.prepare(
          'SELECT id, code, question, answer, cached, model_label, created_at FROM questions WHERE code = ? AND (question LIKE ? OR answer LIKE ?) ORDER BY created_at DESC LIMIT ?'
        )
          .bind(auth.nationalCode, like, like, limit)
          .all()
      : await env.DB.prepare(
          'SELECT id, code, question, answer, cached, model_label, created_at FROM questions WHERE code = ? ORDER BY created_at DESC LIMIT ?'
        )
          .bind(auth.nationalCode, limit)
          .all();
    return ok({ questions: (rows.results || []).map(publicQuestion) });
  } catch (err) {
    const parsed = parseHttpError(err, 500);
    return fail(parsed.message, parsed.status);
  }
}

function clampLimit(raw, fallback, max) {
  const n = Number(raw);
  if (!Number.isFinite(n) || n <= 0) return fallback;
  return Math.min(max, Math.floor(n));
}

function publicQuestion(row) {
  return {
    id: String(row.id),
    code: String(row.code || ''),
    name: String(row.name || ''),
    question: String(row.question || ''),
    answer: String(row.answer || ''),
    cached: Number(row.cached) === 1,
    modelLabel: String(row.model_label || ''),
    createdAt: Number(row.created_at) || 0,
  };
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function normalizeQuestion(text) {
  return String(text || '')
    .replace(/[\u064A\u0649]/g, 'ی')
    .replace(/\u0643/g, 'ک')
    .replace(/[\u200C\u200E\u200F]/g, ' ')
    .replace(/[\u064B-\u065F\u0670]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

function parseRetryAfterMs(headerValue, rawBody) {
  let ms = 0;
  const header = String(headerValue || '').trim();
  if (header) {
    const sec = Number(header);
    if (Number.isFinite(sec) && sec > 0) ms = sec * 1000;
    else {
      const when = Date.parse(header);
      if (Number.isFinite(when)) ms = Math.max(0, when - Date.now());
    }
  }
  if (!ms && rawBody) {
    const body = String(rawBody);
    const minMatch = body.match(/(\d+)\s*(?:min|mins|minute|minutes)\b/i);
    const secMatch = body.match(/(\d+)\s*(?:s\b|sec|secs|second|seconds)\b/i) ||
      body.match(/in\s+(\d+)\s*(?:["']|$)/i);
    const retryField = body.match(/["']retry_after["']\s*:\s*(\d+)/i);
    if (retryField) ms = Number(retryField[1]) * 1000;
    else if (minMatch || secMatch) {
      ms = ((minMatch ? Number(minMatch[1]) : 0) * 60 + (secMatch ? Number(secMatch[1]) : 0)) * 1000;
    }
  }
  if (ms > 0) ms = Math.min(ms, 30 * 60 * 1000);
  return ms;
}

function cooldownForAiError(err) {
  if (!err) return 30_000;
  if (err.kind === 'rate_limit') {
    return Math.min(30 * 60 * 1000, Math.max(5_000, Number(err.retryAfterMs) || 60_000));
  }
  if (err.kind === 'auth') return 10 * 60 * 1000;
  return 30_000;
}

async function updateModelSuccess(env, modelId, latencyMs, isTest = false) {
  const now = Date.now();
  try {
    if (isTest) {
      await env.DB.prepare(
        'UPDATE models SET cooldown_until = 0, last_status = ?, last_error = ?, last_latency_ms = ?, last_tested_at = ?, use_count = use_count + 1 WHERE id = ?'
      )
        .bind('ok', '', latencyMs, now, modelId)
        .run();
    } else {
      await env.DB.prepare(
        'UPDATE models SET cooldown_until = 0, last_status = ?, last_error = ?, last_latency_ms = ?, last_used_at = ?, use_count = use_count + 1 WHERE id = ?'
      )
        .bind('ok', '', latencyMs, now, modelId)
        .run();
    }
  } catch (err) {
    console.warn('updateModelSuccess failed:', err && err.message ? err.message : err);
  }
}

async function updateModelFailure(env, modelId, err, latencyMs, isTest = false, modelKind = MODEL_KIND_ONLINE) {
  const now = Date.now();
  const kind = (err && err.kind) || 'error';
  const message = String((err && err.message) || 'خطای نامشخص').slice(0, 300);
  // Local models are never put on cooldown: if they recover a moment later,
  // the very next request should immediately use them again.
  const cooldownUntil = normalizeModelKind(modelKind) === MODEL_KIND_LOCAL
    ? 0
    : now + cooldownForAiError(err);
  try {
    if (isTest) {
      await env.DB.prepare(
        'UPDATE models SET cooldown_until = ?, last_status = ?, last_error = ?, last_latency_ms = ?, last_tested_at = ?, fail_count = fail_count + 1 WHERE id = ?'
      )
        .bind(cooldownUntil, kind, message, latencyMs, now, modelId)
        .run();
    } else {
      await env.DB.prepare(
        'UPDATE models SET cooldown_until = ?, last_status = ?, last_error = ?, last_latency_ms = ?, last_used_at = ?, fail_count = fail_count + 1 WHERE id = ?'
      )
        .bind(cooldownUntil, kind, message, latencyMs, now, modelId)
        .run();
    }
  } catch (e) {
    console.warn('updateModelFailure failed:', e && e.message ? e.message : e);
  }
}

function parseImagePayload(body) {
  let raw = String(body.imageBase64 ?? body.imageDataUrl ?? '').trim();
  let mime = String(body.imageMime ?? '').trim().toLowerCase();
  if (!raw) return null;
  if (raw.startsWith('data:')) {
    const idx = raw.indexOf('base64,');
    if (idx < 0) throw new HttpError('فرمت تصویر نامعتبر است.', 400);
    const header = raw.slice(5, idx);
    raw = raw.slice(idx + 7);
    if (!mime) mime = header.split(';')[0].trim().toLowerCase();
  }
  raw = raw.replace(/\s+/g, '');
  if (!mime) mime = 'image/jpeg';
  if (mime === 'image/jpg') mime = 'image/jpeg';
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(mime)) {
    throw new HttpError('فرمت تصویر پشتیبانی نمی‌شود.', 400);
  }
  if (raw.length > MAX_IMAGE_BASE64_CHARS) {
    throw new HttpError('تصویر سؤال بیش از حد بزرگ است.', 413);
  }
  if (raw.length < 100 || raw.length % 4 !== 0 || !/^[A-Za-z0-9+/]+={0,2}$/.test(raw)) {
    throw new HttpError('تصویر سؤال نامعتبر است.', 400);
  }
  return { base64: raw, mime };
}

async function handleAsk(request, env) {
  try {
    const auth = await requireAuth(request, env);
    const body = await readJson(request);
    const image = parseImagePayload(body);
    const text = String(body.text ?? '').trim();
    if (!image && !text) return fail('متن سؤال خالی است.', 400);
    if (!image && text.length > 8000) return fail('متن سؤال بیش از حد طولانی است.', 400);
    const historyQuestion = text || (image ? VISION_QUESTION_PLACEHOLDER : '');

    if (!auth.isAdmin) {
      const remaining = Number(auth.user.quota_total) - Number(auth.user.used);
      if (remaining <= 0) return fail('سهمیه شما تمام شده است.', 403);
    }

    const modelsRows = await env.DB.prepare(
      'SELECT * FROM models WHERE enabled = 1 ORDER BY position ASC, created_at ASC'
    ).all();
    const models = modelsRows.results || [];
    if (models.length === 0) {
      if (auth.isAdmin) return fail('هنوز هیچ مدلی اضافه یا فعال نشده است.', 503);
      return fail('هنوز هیچ سرویسی توسط مدیر فعال نشده است. لطفاً با مدیر تماس بگیرید.', 503);
    }

    const now = Date.now();
    if (!image) {
      const cacheKey = await sha256Hex(normalizeQuestion(text));
      const cached = await env.DB.prepare(
        'SELECT * FROM answer_cache WHERE key = ? AND created_at >= ?'
      )
        .bind(cacheKey, now - CACHE_TTL_MS)
        .first();
      if (cached && cached.answer) {
        const cachedAnswer = String(cached.answer);
        let cachedRemaining = -1;
        if (!auth.isAdmin) {
          cachedRemaining = Math.max(0, Number(auth.user.quota_total) - Number(auth.user.used));
        }
        await recordQuestion(env, auth.nationalCode, text, cachedAnswer, 'cache', true);
        return ok({ answer: cachedAnswer, quotaRemaining: cachedRemaining, cached: true });
      }
    }

    const readyModels = models.filter(
      (m) => isLocalModel(m) || Number(m.cooldown_until || 0) <= now
    );
    if (readyModels.length === 0) {
      const nextAt = Math.min(...models.map((m) => Number(m.cooldown_until || 0)));
      const waitSec = Math.max(1, Math.ceil((nextAt - now) / 1000));
      if (auth.isAdmin) {
        return fail(`همهٔ مدل‌های فعال موقتاً در محدودیت هستند. زودترین مدل حدود ${waitSec} ثانیه دیگر آماده می‌شود.`, 503);
      }
      return fail('سرویس کمی شلوغ است. لطفاً چند لحظه بعد دوباره تلاش کنید.', 502);
    }

    const systemPrompt = await getSystemPrompt(env);
    const timeoutSeconds = await getTimeoutSeconds(env);
    const totalBudgetMs = Math.max(5000, timeoutSeconds * 1000 - 600);
    const perModelBudgetMs = Math.max(4000, Math.floor(totalBudgetMs * 0.6));
    let answer = '';
    let usedModel = null;
    let lastError = null;
    let lastModelWasLocal = false;
    const deadline = Date.now() + totalBudgetMs;
    outer: for (const model of readyModels) {
      const local = isLocalModel(model);
      const maxAttempts = local ? 1 : 2;
      for (let attempt = 0; attempt < maxAttempts; attempt++) {
        let timeoutMs = 0;
        if (!local) {
          const remainingMs = deadline - Date.now();
          if (remainingMs < 2000) {
            lastError = lastError || new AiError('مهلت پاسخ‌گویی سرویس به پایان رسید.', 'timeout');
            // Still give any later local model its chance with no time limit.
            continue outer;
          }
          timeoutMs = Math.max(1500, Math.min(remainingMs - 250, perModelBudgetMs));
        }
        const startedAt = Date.now();
        try {
          answer = await callModel(env, model, text, systemPrompt, {
            timeoutMs,
            imageBase64: image ? image.base64 : '',
            imageMime: image ? image.mime : 'image/jpeg',
          });
          usedModel = model;
          await updateModelSuccess(env, model.id, Date.now() - startedAt);
          if (answer) break outer;
        } catch (err) {
          const latency = Date.now() - startedAt;
          lastError = err;
          lastModelWasLocal = local;
          await updateModelFailure(env, model.id, err, latency, false, model.kind);
          console.warn('Model failed:', model.id, err && err.message ? err.message : err);
          const waitMs = Number(err && err.retryAfterMs) || 0;
          if (
            !local &&
            attempt === 0 &&
            err &&
            err.kind === 'rate_limit' &&
            waitMs > 0 &&
            waitMs <= deadline - Date.now() - 2000
          ) {
            await sleep(waitMs);
            continue;
          }
          break;
        }
      }
    }
    if (!answer) {
      const kind = lastError && lastError.kind;
      const timedOut = kind === 'timeout' || (!lastModelWasLocal && Date.now() >= deadline - 600);
      if (auth.isAdmin) {
        const detail = lastError && lastError.message ? lastError.message : 'نامشخص';
        return fail(
          `هیچ‌کدام از مدل‌های فعال پاسخ ندادند. آخرین خطا: ${detail}`,
          timedOut ? 504 : 502
        );
      }
      if (timedOut) {
        return fail('زمان انتظار پاسخ به پایان رسید. لطفاً دوباره تلاش کنید.', 504);
      }
      if (kind === 'rate_limit') {
        return fail('سرویس کمی شلوغ است. لطفاً چند لحظه بعد دوباره تلاش کنید.', 502);
      }
      return fail('سرویس پاسخ‌گویی در حال حاضر در دسترس نیست. لطفاً بعداً تلاش کنید یا با مدیر تماس بگیرید.', 502);
    }

    let remaining = -1;
    if (!auth.isAdmin) {
      const now2 = Date.now();
      const update = await env.DB.prepare(
        'UPDATE users SET used = used + 1, updated_at = ? WHERE code = ? AND used < quota_total'
      )
        .bind(now2, auth.nationalCode)
        .run();
      if (!update.success || !update.meta || update.meta.changes === 0) {
        return fail('سهمیه شما تمام شده است.', 403);
      }
      const fresh = await env.DB.prepare(
        'SELECT quota_total, used FROM users WHERE code = ?'
      )
        .bind(auth.nationalCode)
        .first();
      remaining = Math.max(0, Number(fresh.quota_total) - Number(fresh.used));
    }
    await recordQuestion(env, auth.nationalCode, historyQuestion, answer, (usedModel && usedModel.label) || '', false);
    if (!image) {
      try {
        const cacheKey = await sha256Hex(normalizeQuestion(text));
        await env.DB.prepare(
          'INSERT INTO answer_cache (key, question, answer, model_label, created_at) VALUES (?, ?, ?, ?, ?) ' +
            'ON CONFLICT(key) DO UPDATE SET answer = excluded.answer, model_label = excluded.model_label, created_at = excluded.created_at'
        )
          .bind(cacheKey, normalizeQuestion(text), answer, (usedModel && usedModel.label) || '', Date.now())
          .run();
      } catch (err) {
        console.warn('cache write failed:', err && err.message ? err.message : err);
      }
    }
    return ok({ answer, quotaRemaining: remaining, cached: false });
  } catch (err) {
    const parsed = parseHttpError(err, 500);
    return fail(parsed.message, parsed.status);
  }
}

async function recordQuestion(env, code, question, answer, modelLabel, cached) {
  try {
    await env.DB.prepare(
      'INSERT INTO questions (id, code, question, answer, cached, model_label, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)'
    )
      .bind(crypto.randomUUID(), code, question, answer, cached ? 1 : 0, modelLabel || '', Date.now())
      .run();
  } catch (err) {
    console.warn('question history write failed:', err && err.message ? err.message : err);
  }
}

async function getSystemPrompt(env) {
  try {
    const row = await env.DB.prepare(
      "SELECT value FROM settings WHERE key = 'system_prompt'"
    ).first();
    const stored = String((row && row.value) || '').trim();
    if (stored) return stored;
  } catch (err) {
    // The settings table may not exist yet on older databases.
  }
  return DEFAULT_SYSTEM_PROMPT;
}

async function callModel(env, modelRow, text, prompt, options = {}) {
  const timeoutMs = options.timeoutMs === 0
    ? 0
    : Math.max(1000, Number(options.timeoutMs) || 13_000);
  const base = String(modelRow.base_url || '').trim().replace(/\/+$/, '');
  if (!base) throw new AiError('آدرس سرویس تنظیم نشده است.', 'error');
  const endpoint = base.endsWith('/chat/completions') ? base : `${base}/chat/completions`;
  const modelName = String(modelRow.model || '').trim();
  if (!modelName) throw new AiError('شناسهٔ مدل تنظیم نشده است.', 'error');
  const apiKey = await decryptSecret(env, modelRow.api_key_enc || '');
  const effectivePrompt = String(prompt || '').trim();
  const messages = [];
  if (effectivePrompt) messages.push({ role: 'system', content: effectivePrompt });
  const imageBase64 = String(options.imageBase64 || '').replace(/\s+/g, '');
  let userContent;
  if (imageBase64) {
    const imageMime = String(options.imageMime || 'image/jpeg');
    const instruction = options.visionInstruction || VISION_INSTRUCTION;
    const ocrText = String(text || '').trim();
    // Combined mode: send the cropped image together with the editable OCR
    // text in a single user message so the model can use both.
    const caption = ocrText
      ? `${instruction}\n\nمتن استخراج‌شده با OCR از تصویر سؤال:\n${ocrText}`
      : instruction;
    userContent = [
      { type: 'text', text: caption },
      { type: 'image_url', image_url: { url: `data:${imageMime};base64,${imageBase64}` } },
    ];
  } else {
    userContent = options.rawUser
      ? text.trim()
      : `متن سؤال استخراج‌شده از سند:\n${text.trim()}`;
  }
  messages.push({ role: 'user', content: userContent });

  const payload = { model: modelName, messages, temperature: 0.2 };
  if (options.maxTokens) payload.max_tokens = options.maxTokens;
  const headers = {
    'Content-Type': 'application/json; charset=utf-8',
    Accept: 'application/json',
  };
  if (apiKey) headers.Authorization = `Bearer ${apiKey}`;

  let response;
  try {
    const requestInit = {
      method: 'POST',
      headers,
      body: JSON.stringify(payload),
    };
    // timeoutMs === 0 means no time limit for this call (used by the admin
    // concurrency test so slow answers are never cut off).
    if (timeoutMs > 0) requestInit.signal = AbortSignal.timeout(timeoutMs);
    response = await fetch(endpoint, requestInit);
  } catch (err) {
    if (err && (err.name === 'TimeoutError' || err.name === 'AbortError')) {
      throw new AiError('زمان پاسخ سرویس به پایان رسید.', 'timeout');
    }
    throw new AiError('اتصال به سرویس پاسخ‌گویی ناموفق بود.', 'network');
  }
  const raw = await response.text();
  if (!response.ok) {
    const detail = raw.replace(/\s+/g, ' ').trim().slice(0, 200);
    const retryAfterMs = parseRetryAfterMs(response.headers.get('Retry-After'), raw);
    let kind = 'error';
    let retryMs = 0;
    if (response.status === 429) {
      kind = 'rate_limit';
      retryMs = retryAfterMs || 60_000;
    } else if (response.status === 401 || response.status === 403) {
      kind = 'auth';
    } else if (response.status === 408 || response.status === 504) {
      kind = 'timeout';
    }
    throw new AiError(`HTTP ${response.status}${detail ? `: ${detail}` : ''}`, kind, response.status, retryMs);
  }
  let data;
  try {
    data = JSON.parse(raw);
  } catch (_) {
    throw new AiError('پاسخ سرویس نامعتبر بود.', 'error');
  }
  const message = data && data.choices && data.choices[0] && data.choices[0].message;
  let content = message ? message.content : '';
  if (Array.isArray(content)) {
    content = content
      .map((part) => (typeof part === 'string' ? part : part && part.text ? part.text : ''))
      .join('');
  }
  const answer = typeof content === 'string' ? content.trim() : '';
  if (!answer) throw new AiError('پاسخ خالی از سرویس دریافت شد.', 'error');
  return answer;
}

async function testModelRow(env, modelRow, mode) {
  const startedAt = Date.now();
  const isTest = true;
  try {
    let answer;
    const local = isLocalModel(modelRow);
    if (mode === 'prompt') {
      const prompt = await getSystemPrompt(env);
      answer = await callModel(env, modelRow, SAMPLE_PROMPT_QUESTION, prompt, {
        timeoutMs: local ? 0 : 15_000,
        maxTokens: 120,
      });
    } else {
      answer = await callModel(env, modelRow, 'فقط کلمهٔ تست را بنویس.', '', {
        timeoutMs: local ? 0 : 12_000,
        maxTokens: 16,
        rawUser: true,
      });
    }
    const latencyMs = Date.now() - startedAt;
    await updateModelSuccess(env, modelRow.id, latencyMs, isTest);
    return { success: true, latencyMs, answer, status: 'ok', error: '', retryAfterMs: 0 };
  } catch (err) {
    const latencyMs = Date.now() - startedAt;
    await updateModelFailure(env, modelRow.id, err, latencyMs, isTest, modelRow.kind);
    return {
      success: false,
      latencyMs,
      answer: '',
      status: (err && err.kind) || 'error',
      error: String((err && err.message) || 'خطای نامشخص'),
      retryAfterMs: Number(err && err.retryAfterMs) || 0,
    };
  }
}

async function fetchUpdateManifest() {
  let lastError = null;
  for (const manifestUrl of UPDATE_MANIFEST_URLS) {
    for (let attempt = 0; attempt < 2; attempt++) {
      try {
        const response = await fetch(`${manifestUrl}?ts=${Date.now()}`, {
          headers: {
            Accept: 'application/json',
            'User-Agent': 'PasokhYar-Update-Gateway',
            'Cache-Control': 'no-cache',
          },
          cf: { cacheTtl: 0, cacheEverything: false },
        });
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        const manifest = await response.json();
        const versionCode = Number(manifest && manifest.versionCode);
        const apkUrl = String((manifest && manifest.apkUrl) || '');
        if (!Number.isFinite(versionCode) || versionCode <= 0 || !apkUrl.startsWith('https://')) {
          throw new Error('Invalid update manifest');
        }
        return manifest;
      } catch (err) {
        lastError = err;
      }
    }
  }
  throw lastError || new Error('Update manifest unavailable');
}

async function handleUpdate(request) {
  try {
    const manifest = await fetchUpdateManifest();
    const origin = new URL(request.url).origin;
    return json(
      {
        versionCode: Number(manifest.versionCode),
        versionName: String(manifest.versionName || manifest.versionCode),
        apkUrl: `${origin}/api/download?vc=${encodeURIComponent(String(manifest.versionCode))}`,
        sha256: String(manifest.sha256 || ''),
        notes: String(manifest.notes || ''),
      },
      200
    );
  } catch (err) {
    console.error('Update manifest error:', err && err.message ? err.message : err);
    return fail('بررسی به‌روزرسانی در حال حاضر ممکن نیست. لطفاً دوباره تلاش کنید.', 502);
  }
}

async function handleDownload(request) {
  try {
    const manifest = await fetchUpdateManifest();
    const requested = new URL(request.url).searchParams.get('vc');
    if (requested && requested !== String(manifest.versionCode)) {
      return fail('نسخهٔ درخواستی با نسخهٔ فعلی هم‌خوانی ندارد.', 409);
    }
    const upstream = await fetch(String(manifest.apkUrl), {
      redirect: 'follow',
      headers: {
        Accept: 'application/octet-stream',
        'User-Agent': 'PasokhYar-Updater',
      },
    });
    if (!upstream.ok || !upstream.body) {
      return fail('دریافت فایل به‌روزرسانی از مخزن ناموفق بود.', 502);
    }
    const headers = new Headers();
    headers.set('Content-Type', 'application/vnd.android.package-archive');
    headers.set(
      'Content-Disposition',
      `attachment; filename="PasokhYar-v${String(manifest.versionName || manifest.versionCode)}.apk"`
    );
    headers.set('Cache-Control', 'no-store');
    if (!upstream.headers.get('Content-Encoding')) {
      const length = upstream.headers.get('Content-Length');
      if (length) headers.set('Content-Length', length);
    }
    return new Response(upstream.body, { status: 200, headers });
  } catch (err) {
    console.error('Update download error:', err && err.message ? err.message : err);
    return fail('دریافت به‌روزرسانی در حال حاضر ممکن نیست. لطفاً دوباره تلاش کنید.', 502);
  }
}

async function handleAdmin(request, env, subPath) {
  try {
    await requireAdmin(request, env);
    const method = request.method;
    const parts = subPath.split('/').filter(Boolean);
    const section = parts[0];

    if (section === 'users') {
      if (parts.length === 1 && method === 'GET') {
        const rows = await env.DB.prepare(
          'SELECT u.code, u.name, u.quota_total, u.used, ' +
            '(SELECT COUNT(*) FROM questions q WHERE q.code = u.code) AS question_count, ' +
            '(SELECT MAX(q.created_at) FROM questions q WHERE q.code = u.code) AS last_question_at ' +
            'FROM users u ORDER BY u.created_at DESC, u.code ASC'
        ).all();
        return ok({ users: (rows.results || []).map(normalizeUser) });
      }
      if (parts.length === 1 && method === 'POST') {
        const body = await readJson(request);
        const code = normalizeCode(body.code);
        const name = String(body.name ?? '').trim();
        const quota = parseQuota(body.quotaTotal, body.remaining);
        if (!isValidCode(code)) return fail('کد ملی باید ۱۰ رقم باشد.', 400);
        if (code === ADMIN_NATIONAL_CODE) return fail('این کد مخصوص مدیر است.', 400);
        const exists = await env.DB.prepare('SELECT code FROM users WHERE code = ?').bind(code).first();
        if (exists) return fail('کاربری با این کد ملی از قبل وجود دارد.', 409);
        const now = Date.now();
        await env.DB.prepare(
          'INSERT INTO users (code, name, quota_total, used, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)'
        )
          .bind(code, name, quota.total, quota.used, now, now)
          .run();
        const created = await env.DB.prepare(
          'SELECT code, name, quota_total, used FROM users WHERE code = ?'
        )
          .bind(code)
          .first();
        return ok({ user: normalizeUser(created) });
      }
      if (parts.length === 2 && method === 'PUT') {
        const originalCode = normalizeCode(decodeURIComponent(parts[1]));
        if (!isValidCode(originalCode)) return fail('کد ملی نامعتبر است.', 400);
        const target = await env.DB.prepare('SELECT code FROM users WHERE code = ?').bind(originalCode).first();
        if (!target) return fail('کاربر پیدا نشد.', 404);
        const body = await readJson(request);
        const newCode = normalizeCode(body.code ?? originalCode);
        const name = String(body.name ?? '').trim();
        const quota = parseQuota(body.quotaTotal, body.remaining);
        if (!isValidCode(newCode)) return fail('کد ملی باید ۱۰ رقم باشد.', 400);
        if (newCode === ADMIN_NATIONAL_CODE) return fail('این کد مخصوص مدیر است.', 400);
        if (newCode !== originalCode) {
          const exists = await env.DB.prepare('SELECT code FROM users WHERE code = ?').bind(newCode).first();
          if (exists) return fail('کاربری با این کد ملی از قبل وجود دارد.', 409);
        }
        const now = Date.now();
        const statements = [
          env.DB.prepare(
            'UPDATE users SET code = ?, name = ?, quota_total = ?, used = ?, updated_at = ? WHERE code = ?'
          ).bind(newCode, name, quota.total, quota.used, now, originalCode),
        ];
        if (newCode !== originalCode) {
          statements.push(
            env.DB.prepare('UPDATE sessions SET national_code = ? WHERE national_code = ? AND is_admin = 0').bind(newCode, originalCode)
          );
        }
        await env.DB.batch(statements);
        const updated = await env.DB.prepare(
          'SELECT code, name, quota_total, used FROM users WHERE code = ?'
        )
          .bind(newCode)
          .first();
        return ok({ user: normalizeUser(updated) });
      }
      if (parts.length === 2 && method === 'DELETE') {
        const code = normalizeCode(decodeURIComponent(parts[1]));
        if (code === ADMIN_NATIONAL_CODE) return fail('حساب مدیر قابل حذف نیست.', 400);
        await env.DB.batch([
          env.DB.prepare('DELETE FROM sessions WHERE national_code = ? AND is_admin = 0').bind(code),
          env.DB.prepare('DELETE FROM users WHERE code = ?').bind(code),
        ]);
        return ok();
      }
    }

    if (section === 'settings') {
      if (parts.length === 1 && method === 'GET') {
        const systemPrompt = await getSystemPrompt(env);
        const inputMode = await getInputMode(env);
        const theme = await getTheme(env);
        const timeoutSeconds = await getTimeoutSeconds(env);
        const imageMaxKb = await getImageMaxKb(env);
        const imageCompressPercent = await getImageCompressPercent(env);
        return ok({ systemPrompt, inputMode, theme, timeoutSeconds, imageMaxKb, imageCompressPercent });
      }
      if (parts.length === 1 && method === 'PUT') {
        const body = await readJson(request);
        const hasPrompt = Object.prototype.hasOwnProperty.call(body, 'systemPrompt');
        const hasMode = Object.prototype.hasOwnProperty.call(body, 'inputMode');
        const hasTheme = Object.prototype.hasOwnProperty.call(body, 'theme');
        const hasTimeout = Object.prototype.hasOwnProperty.call(body, 'timeoutSeconds');
        const hasImageMaxKb = Object.prototype.hasOwnProperty.call(body, 'imageMaxKb');
        const hasImageCompressPercent = Object.prototype.hasOwnProperty.call(body, 'imageCompressPercent');
        if (!hasPrompt && !hasMode && !hasTheme && !hasTimeout && !hasImageMaxKb && !hasImageCompressPercent) {
          return fail('مقداری برای ذخیره ارسال نشده است.', 400);
        }
        let effective = '';
        if (hasPrompt) {
          const systemPrompt = String(body.systemPrompt ?? '').trim();
          if (systemPrompt.length > 6000) {
            return fail('پرامپت سیستم بیش از حد طولانی است.', 400);
          }
          effective = systemPrompt || DEFAULT_SYSTEM_PROMPT;
        }
        let mode = '';
        if (hasMode) {
          mode = normalizeInputMode(body.inputMode);
          if (!mode) return fail('حالت ارسال سؤال نامعتبر است.', 400);
        }
        let theme = '';
        if (hasTheme) {
          theme = normalizeTheme(body.theme);
          if (!theme) return fail('تم انتخاب‌شده نامعتبر است.', 400);
        }
        let timeoutSeconds = null;
        if (hasTimeout) {
          timeoutSeconds = normalizeTimeoutSeconds(body.timeoutSeconds);
          if (!timeoutSeconds) {
            return fail(
              `زمان انتظار باید بین ${MIN_TIMEOUT_SECONDS} تا ${MAX_TIMEOUT_SECONDS} ثانیه باشد.`,
              400
            );
          }
        }
        let imageMaxKb = null;
        if (hasImageMaxKb) {
          imageMaxKb = normalizeImageMaxKb(body.imageMaxKb);
          if (!imageMaxKb) {
            return fail(
              `حداکثر حجم تصویر باید بین ${MIN_IMAGE_MAX_KB} تا ${MAX_IMAGE_MAX_KB} کیلوبایت باشد.`,
              400
            );
          }
        }
        let imageCompressPercent = null;
        if (hasImageCompressPercent) {
          imageCompressPercent = normalizeImageCompressPercent(body.imageCompressPercent);
          if (imageCompressPercent === null) {
            return fail(
              `درصد کاهش حجم تصویر باید بین ${MIN_IMAGE_COMPRESS_PERCENT} تا ${MAX_IMAGE_COMPRESS_PERCENT} باشد.`,
              400
            );
          }
        }
        const now = Date.now();
        if (hasPrompt) await putSetting(env, 'system_prompt', effective, now);
        if (hasMode) await putSetting(env, 'input_mode', mode, now);
        if (hasTheme) await putSetting(env, 'theme', theme, now);
        if (hasTimeout) await putSetting(env, 'timeout_seconds', String(timeoutSeconds), now);
        if (hasImageMaxKb) await putSetting(env, 'image_max_kb', String(imageMaxKb), now);
        if (hasImageCompressPercent) await putSetting(env, 'image_compress_percent', String(imageCompressPercent), now);
        return ok({
          systemPrompt: await getSystemPrompt(env),
          inputMode: await getInputMode(env),
          theme: await getTheme(env),
          timeoutSeconds: await getTimeoutSeconds(env),
          imageMaxKb: await getImageMaxKb(env),
          imageCompressPercent: await getImageCompressPercent(env),
        });
      }
      if (parts.length === 2 && parts[1] === 'pin' && method === 'PUT') {
        const body = await readJson(request);
        const newPin = String(body.newPin ?? '').trim();
        if (!/^\d{4,16}$/.test(newPin)) {
          return fail('رمز جدید باید ۴ تا ۱۶ رقم باشد.', 400);
        }
        const salt = randomHex(16);
        const hash = await sha256Hex(`${salt}:${newPin}`);
        const now = Date.now();
        await env.DB.prepare(
          "INSERT INTO settings (key, value, updated_at) VALUES ('admin_pin_verifier', ?, ?) " +
            'ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at'
        )
          .bind(`${salt}:${hash}`, now)
          .run();
        return ok();
      }
    }

    if (section === 'questions' && parts.length === 1 && method === 'GET') {
      const url = new URL(request.url);
      const code = normalizeCode(url.searchParams.get('code') || '');
      const q = String(url.searchParams.get('q') || '').trim();
      const limit = clampLimit(url.searchParams.get('limit'), 100, 200);
      const like = `%${q}%`;
      const where = [];
      const binds = [];
      if (code) {
        where.push('q.code = ?');
        binds.push(code);
      }
      if (q) {
        where.push("(q.question LIKE ? OR q.answer LIKE ? OR q.code LIKE ? OR COALESCE(u.name, '') LIKE ?)");
        binds.push(like, like, like, like);
      }
      const sql =
        "SELECT q.id, q.code, COALESCE(u.name, '') AS name, q.question, q.answer, q.cached, q.model_label, q.created_at " +
        'FROM questions q LEFT JOIN users u ON u.code = q.code ' +
        (where.length ? `WHERE ${where.join(' AND ')} ` : '') +
        'ORDER BY q.created_at DESC LIMIT ?';
      binds.push(limit);
      const rows = await env.DB.prepare(sql).bind(...binds).all();
      return ok({ questions: (rows.results || []).map(publicQuestion) });
    }

    if (section === 'models') {
      if (parts.length === 2 && parts[1] === 'bulk-action' && method === 'POST') {
        const body = await readJson(request);
        const ids = Array.isArray(body.ids)
          ? [...new Set(body.ids.map((id) => String(id || '').trim()).filter(Boolean))]
          : [];
        const action = String(body.action || '').trim();
        if (ids.length === 0) return fail('هیچ مدلی انتخاب نشده است.', 400);
        if (ids.length > 200) return fail('حداکثر ۲۰۰ مدل در هر عملیات مجاز است.', 400);
        const placeholders = ids.map(() => '?').join(',');
        const now = Date.now();
        if (action === 'delete') {
          await env.DB.prepare(`DELETE FROM models WHERE id IN (${placeholders})`).bind(...ids).run();
          return ok({ affected: ids.length });
        }
        if (action === 'enable' || action === 'disable') {
          await env.DB.prepare(
            `UPDATE models SET enabled = ?, updated_at = ? WHERE id IN (${placeholders})`
          )
            .bind(action === 'enable' ? 1 : 0, now, ...ids)
            .run();
          return ok({ affected: ids.length });
        }
        if (action === 'update') {
          const baseUrl = body.baseUrl !== undefined ? String(body.baseUrl ?? '').trim() : '';
          const model = body.model !== undefined ? String(body.model ?? '').trim() : '';
          if (!baseUrl && !model) return fail('حداقل یک مقدار برای ویرایش گروهی وارد کنید.', 400);
          if (baseUrl && !baseUrl.startsWith('http://') && !baseUrl.startsWith('https://')) {
            return fail('آدرس API باید با http:// یا https:// شروع شود.', 400);
          }
          const sets = [];
          const binds = [];
          if (baseUrl) {
            sets.push('base_url = ?');
            binds.push(baseUrl);
          }
          if (model) {
            sets.push('model = ?');
            binds.push(model);
          }
          sets.push('updated_at = ?');
          binds.push(now);
          await env.DB.prepare(`UPDATE models SET ${sets.join(', ')} WHERE id IN (${placeholders})`)
            .bind(...binds, ...ids)
            .run();
          return ok({ affected: ids.length });
        }
        return fail('عملیات گروهی نامعتبر است.', 400);
      }
      if (parts.length === 3 && parts[2] === 'test' && method === 'POST') {
        const id = decodeURIComponent(parts[1]);
        const row = await env.DB.prepare('SELECT * FROM models WHERE id = ?').bind(id).first();
        if (!row) return fail('مدل پیدا نشد.', 404);
        const body = await readJson(request);
        const mode = body.mode === 'prompt' ? 'prompt' : 'basic';
        const result = await testModelRow(env, row, mode);
        return ok({ result });
      }
      if (parts.length === 3 && parts[2] === 'copy' && method === 'POST') {
        const id = decodeURIComponent(parts[1]);
        const existing = await env.DB.prepare('SELECT * FROM models WHERE id = ?').bind(id).first();
        if (!existing) return fail('مدل پیدا نشد.', 404);
        const body = await readJson(request);
        const apiKey = String(body.apiKey ?? '').trim();
        if (!apiKey) return fail('کلید API جدید را وارد کنید.', 400);
        const label = String(body.label ?? '').trim() || `${String(existing.label || 'مدل')} (کپی)`;
        const enc = await encryptSecret(env, apiKey);
        const maxRow = await env.DB.prepare('SELECT COALESCE(MAX(position), 0) AS maxPos FROM models').first();
        const nextPos = Number(maxRow ? maxRow.maxPos : 0) + 1;
        const newId = crypto.randomUUID();
        const now = Date.now();
        await env.DB.prepare(
          'INSERT INTO models (id, label, base_url, api_key_enc, model, kind, system_prompt, enabled, position, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
        )
          .bind(
            newId,
            label,
            existing.base_url,
            enc,
            existing.model,
            normalizeModelKind(existing.kind),
            '',
            1,
            nextPos,
            now,
            now
          )
          .run();
        const created = await env.DB.prepare('SELECT * FROM models WHERE id = ?').bind(newId).first();
        return ok({ model: publicModel(created) });
      }
      if (parts.length === 1 && method === 'GET') {
        const rows = await env.DB.prepare(
          'SELECT * FROM models ORDER BY enabled DESC, position ASC, created_at ASC'
        ).all();
        return ok({ models: (rows.results || []).map(publicModel) });
      }
      if (parts.length === 1 && method === 'POST') {
        const body = await readJson(request);
        const fields = validateModelFields(body, true);
        const enc = await encryptSecret(env, String(body.apiKey ?? '').trim());
        const maxRow = await env.DB.prepare('SELECT COALESCE(MAX(position), 0) AS maxPos FROM models').first();
        const nextPos = Number(maxRow ? maxRow.maxPos : 0) + 1;
        const id = crypto.randomUUID();
        const now = Date.now();
        await env.DB.prepare(
          'INSERT INTO models (id, label, base_url, api_key_enc, model, kind, system_prompt, enabled, position, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
        )
          .bind(
            id,
            fields.label,
            fields.baseUrl,
            enc,
            fields.model,
            fields.kind,
            fields.systemPrompt,
            fields.enabled ? 1 : 0,
            nextPos,
            now,
            now
          )
          .run();
        const created = await env.DB.prepare('SELECT * FROM models WHERE id = ?').bind(id).first();
        return ok({ model: publicModel(created) });
      }
      if (parts.length === 2 && parts[1] === 'bulk' && method === 'POST') {
        const body = await readJson(request);
        const baseUrl = String(body.baseUrl ?? '').trim();
        const model = String(body.model ?? '').trim();
        const baseLabel = String(body.label ?? '').trim();
        let keysRaw = body.apiKeys;
        if (!Array.isArray(keysRaw)) keysRaw = String(body.apiKeys ?? '').split(/\r?\n/);
        const keys = [...new Set(keysRaw.map((k) => String(k ?? '').trim()).filter(Boolean))];
        if (!baseUrl || (!baseUrl.startsWith('http://') && !baseUrl.startsWith('https://'))) {
          return fail('آدرس API باید با http:// یا https:// شروع شود.', 400);
        }
        if (!model) return fail('شناسهٔ مدل را وارد کنید.', 400);
        if (keys.length === 0) return fail('حداقل یک کلید API وارد کنید.', 400);
        if (keys.length > 50) return fail('حداکثر ۵۰ کلید در هر بار مجاز است.', 400);
        if (keys.some((k) => k.length > 500)) return fail('طول یکی از کلیدها نامعتبر است.', 400);
        const label = baseLabel || model;
        const bulkKind = body.kind !== undefined ? String(body.kind ?? '').trim().toLowerCase() : MODEL_KIND_ONLINE;
        if (bulkKind !== MODEL_KIND_ONLINE && bulkKind !== MODEL_KIND_LOCAL) {
          return fail('نوع مدل باید online یا local باشد.', 400);
        }
        const maxRow = await env.DB.prepare('SELECT COALESCE(MAX(position), 0) AS maxPos FROM models').first();
        const startPos = Number(maxRow ? maxRow.maxPos : 0) + 1;
        const now = Date.now();
        const ids = [];
        const statements = [];
        for (let i = 0; i < keys.length; i++) {
          const id = crypto.randomUUID();
          ids.push(id);
          const enc = await encryptSecret(env, keys[i]);
          const itemLabel = keys.length === 1 ? label : `${label} ${i + 1}`;
          statements.push(
            env.DB.prepare(
              'INSERT INTO models (id, label, base_url, api_key_enc, model, kind, system_prompt, enabled, position, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
            ).bind(id, itemLabel, baseUrl, enc, model, bulkKind, '', 1, startPos + i, now + i, now + i)
          );
        }
        await env.DB.batch(statements);
        const placeholders = ids.map(() => '?').join(',');
        const rows = await env.DB.prepare(
          `SELECT * FROM models WHERE id IN (${placeholders}) ORDER BY position ASC`
        )
          .bind(...ids)
          .all();
        return ok({ models: (rows.results || []).map(publicModel), created: ids.length });
      }
      if (parts.length === 2 && method === 'PUT') {
        const id = decodeURIComponent(parts[1]);
        const existing = await env.DB.prepare('SELECT * FROM models WHERE id = ?').bind(id).first();
        if (!existing) return fail('مدل پیدا نشد.', 404);
        const body = await readJson(request);
        const fields = validateModelFields(body, false, existing);
        let enc = existing.api_key_enc || '';
        const newApiKey = String(body.apiKey ?? '').trim();
        if (newApiKey) enc = await encryptSecret(env, newApiKey);
        if (body.clearApiKey === true) enc = '';
        const now = Date.now();
        await env.DB.prepare(
          'UPDATE models SET label = ?, base_url = ?, api_key_enc = ?, model = ?, kind = ?, system_prompt = ?, enabled = ?, updated_at = ? WHERE id = ?'
        )
          .bind(
            fields.label,
            fields.baseUrl,
            enc,
            fields.model,
            fields.kind,
            fields.systemPrompt,
            fields.enabled ? 1 : 0,
            now,
            id
          )
          .run();
        const updated = await env.DB.prepare('SELECT * FROM models WHERE id = ?').bind(id).first();
        return ok({ model: publicModel(updated) });
      }
      if (parts.length === 2 && method === 'DELETE') {
        const id = decodeURIComponent(parts[1]);
        await env.DB.prepare('DELETE FROM models WHERE id = ?').bind(id).run();
        return ok();
      }
      if (parts.length === 3 && parts[2] === 'move' && method === 'POST') {
        const id = decodeURIComponent(parts[1]);
        const body = await readJson(request);
        const position = String(body.position ?? '').trim().toLowerCase();
        const hasPosition = ['first', 'last', 'up', 'down'].includes(position);
        const hasUp = typeof body.up === 'boolean';
        if (!hasPosition && !hasUp) return fail('جهت جابه‌جایی نامعتبر است.', 400);
        const rows = await env.DB.prepare(
          'SELECT id, enabled FROM models ORDER BY enabled DESC, position ASC, created_at ASC'
        ).all();
        const list = rows.results || [];
        const index = list.findIndex((row) => row.id === id);
        if (index < 0) return fail('مدل پیدا نشد.', 404);
        // Models are grouped automatically: enabled models first, disabled
        // models after. Reordering stays inside the same group.
        const isEnabled = Number(list[index].enabled) === 1;
        let groupStart = index;
        while (
          groupStart > 0 &&
          (Number(list[groupStart - 1].enabled) === 1) === isEnabled
        ) {
          groupStart--;
        }
        let groupEnd = index;
        while (
          groupEnd < list.length - 1 &&
          (Number(list[groupEnd + 1].enabled) === 1) === isEnabled
        ) {
          groupEnd++;
        }
        let target;
        if (position === 'first') target = groupStart;
        else if (position === 'last') target = groupEnd;
        else if (position === 'up') target = index - 1;
        else if (position === 'down') target = index + 1;
        else target = hasUp && body.up === true ? index - 1 : index + 1;
        if (target >= groupStart && target <= groupEnd && target !== index) {
          const item = list.splice(index, 1)[0];
          list.splice(target, 0, item);
          const now = Date.now();
          await env.DB.batch(
            list.map((row, i) =>
              env.DB.prepare('UPDATE models SET position = ?, updated_at = ? WHERE id = ?').bind(i + 1, now, row.id)
            )
          );
        }
        return ok();
      }
    }

    if (section === 'concurrency' && parts.length === 2 && parts[1] === 'ask' && method === 'POST') {
      const body = await readJson(request);
      const image = parseImagePayload(body);
      const text = String(body.text ?? '').trim();
      if (!image && !text) return fail('متن سؤال خالی است.', 400);
      if (!image && text.length > 8000) return fail('متن سؤال بیش از حد طولانی است.', 400);
      const rows = await env.DB.prepare(
        'SELECT * FROM models WHERE enabled = 1 ORDER BY position ASC, created_at ASC'
      ).all();
      const models = rows.results || [];
      if (models.length === 0) {
        return fail('هنوز هیچ مدلی اضافه یا فعال نشده است.', 503);
      }
      const systemPrompt = await getSystemPrompt(env);
      const startedAt = Date.now();
      let answer = '';
      let usedModel = null;
      let lastError = null;
      for (const model of models) {
        try {
          const candidate = await callModel(env, model, text, systemPrompt, {
            // No time limit for the admin concurrency test.
            timeoutMs: 0,
            imageBase64: image ? image.base64 : '',
            imageMime: image ? image.mime : 'image/jpeg',
          });
          if (candidate) {
            answer = candidate;
            usedModel = model;
            break;
          }
        } catch (err) {
          lastError = err;
          console.warn(
            'Concurrency test model failed:',
            model.id,
            err && err.message ? err.message : err
          );
        }
      }
      const latencyMs = Date.now() - startedAt;
      if (!answer || !usedModel) {
        const detail = lastError && lastError.message ? lastError.message : 'نامشخص';
        const timedOut = lastError && lastError.kind === 'timeout';
        return fail(
          `هیچ‌کدام از مدل‌های فعال پاسخ ندادند. آخرین خطا: ${detail}`,
          timedOut ? 504 : 502
        );
      }
      // Concurrency tests are isolated: they do not consume user quota,
      // touch answer cache/history, or change model cooldowns/statistics.
      return ok({
        answer,
        latencyMs,
        modelLabel: String(usedModel.label || ''),
        modelId: String(usedModel.id || ''),
      });
    }

    return fail('مسیر مدیریتی پیدا نشد.', 404);
  } catch (err) {
    const parsed = parseHttpError(err, 500);
    return fail(parsed.message, parsed.status);
  }
}

function parseQuota(totalRaw, remainingRaw) {
  const total = Number(totalRaw);
  const remaining = Number(remainingRaw);
  if (!Number.isInteger(total) || total < 0 || total > 1000000) {
    throw new HttpError('سهمیه کل نامعتبر است.', 400);
  }
  if (!Number.isInteger(remaining) || remaining < 0) {
    throw new HttpError('سهمیه باقی‌مانده نامعتبر است.', 400);
  }
  if (remaining > total) {
    throw new HttpError('سهمیه باقی‌مانده بیشتر از سهمیه کل است.', 400);
  }
  return { total, used: total - remaining };
}

function validateModelFields(body, isCreate, existing) {
  const label = String(body.label ?? (existing ? existing.label : '')).trim();
  const baseUrl = String(body.baseUrl ?? (existing ? existing.base_url : '')).trim();
  const model = String(body.model ?? (existing ? existing.model : '')).trim();
  const systemPrompt = String(body.systemPrompt ?? (existing ? existing.system_prompt : '')).trim();
  if (!label) throw new HttpError('نام نمایشی را وارد کنید.', 400);
  if (!baseUrl || (!baseUrl.startsWith('http://') && !baseUrl.startsWith('https://'))) {
    throw new HttpError('آدرس API باید با http:// یا https:// شروع شود.', 400);
  }
  if (!model) throw new HttpError('شناسهٔ مدل را وارد کنید.', 400);
  let kind = existing ? normalizeModelKind(existing.kind) : MODEL_KIND_ONLINE;
  if (body.kind !== undefined) {
    const rawKind = String(body.kind ?? '').trim().toLowerCase();
    if (rawKind !== MODEL_KIND_ONLINE && rawKind !== MODEL_KIND_LOCAL) {
      throw new HttpError('نوع مدل باید online یا local باشد.', 400);
    }
    kind = rawKind;
  }
  let enabled = true;
  if (typeof body.enabled === 'boolean') enabled = body.enabled;
  else if (existing) enabled = Number(existing.enabled) === 1;
  return { label, baseUrl, model, kind, systemPrompt, enabled };
}
