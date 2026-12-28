const ADMIN_NATIONAL_CODE = '6160069306';
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const UPDATE_MANIFEST_URLS = [
  'https://raw.githubusercontent.com/ahmadipcstore-bit/scan-answer/main/update.json',
  'https://cdn.jsdelivr.net/gh/ahmadipcstore-bit/scan-answer@main/update.json',
];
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
  };
}

function publicModel(row) {
  return {
    id: String(row.id),
    label: String(row.label || ''),
    baseUrl: String(row.base_url || ''),
    model: String(row.model || ''),
    systemPrompt: String(row.system_prompt || ''),
    enabled: Number(row.enabled) === 1,
    hasApiKey: !!String(row.api_key_enc || ''),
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

async function handleLogin(request, env) {
  try {
    const body = await readJson(request);
    const code = normalizeCode(body.nationalCode);
    if (!isValidCode(code)) return fail('کد ملی باید ۱۰ رقم باشد.', 400);

    if (code === ADMIN_NATIONAL_CODE) {
      const pin = String(body.pin ?? '').trim();
      if (!pin) return fail('رمز مدیر را وارد کنید.', 400);
      if (!env.ADMIN_PIN || !safeEqual(pin, env.ADMIN_PIN)) {
        return fail('رمز مدیر نادرست است.', 401);
      }
      const token = await createSession(env, ADMIN_NATIONAL_CODE, true);
      const session = {
        nationalCode: ADMIN_NATIONAL_CODE,
        name: '',
        quotaTotal: -1,
        quotaRemaining: -1,
        isAdmin: true,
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
    return ok({ session: sessionFromAuth(auth) });
  } catch (err) {
    const parsed = parseHttpError(err, 401);
    return fail(parsed.message, parsed.status);
  }
}

async function handleAsk(request, env) {
  try {
    const auth = await requireAuth(request, env);
    const body = await readJson(request);
    const text = String(body.text ?? '').trim();
    if (!text) return fail('متن سؤال خالی است.', 400);
    if (text.length > 8000) return fail('متن سؤال بیش از حد طولانی است.', 400);

    if (!auth.isAdmin) {
      const remaining = Number(auth.user.quota_total) - Number(auth.user.used);
      if (remaining <= 0) return fail('سهمیه شما تمام شده است.', 403);
    }

    const rows = await env.DB.prepare(
      'SELECT * FROM models WHERE enabled = 1 ORDER BY position ASC, created_at ASC'
    ).all();
    const models = rows.results || [];
    if (models.length === 0) {
      if (auth.isAdmin) return fail('هنوز هیچ مدلی اضافه یا فعال نشده است.', 503);
      return fail('هنوز هیچ سرویسی توسط مدیر فعال نشده است. لطفاً با مدیر تماس بگیرید.', 503);
    }

    const systemPrompt = await getSystemPrompt(env);
    let answer = '';
    let lastError = null;
    // The Android client waits at most 30 seconds for any server request, so
    // finish model attempts well inside that window (leaving room for network
    // latency) and let the client show the low-internet warning if needed.
    const deadline = Date.now() + 24_000;
    for (const model of models) {
      const remainingMs = deadline - Date.now();
      if (remainingMs < 2500) {
        lastError = lastError || new Error('مهلت پاسخ‌گویی سرویس به پایان رسید.');
        break;
      }
      try {
        answer = await askModel(env, model, text, systemPrompt, Math.min(13_000, remainingMs));
        if (answer) break;
      } catch (err) {
        lastError = err;
        console.warn('Model failed:', model.id, err && err.message ? err.message : err);
      }
    }
    if (!answer) {
      if (auth.isAdmin) {
        const detail = lastError && lastError.message ? lastError.message : 'نامشخص';
        return fail(`هیچ‌کدام از مدل‌های فعال پاسخ ندادند. آخرین خطا: ${detail}`, 502);
      }
      return fail(
        'سرویس پاسخ‌گویی در حال حاضر در دسترس نیست. لطفاً بعداً تلاش کنید یا با مدیر تماس بگیرید.',
        502
      );
    }

    let remaining = -1;
    if (!auth.isAdmin) {
      const now = Date.now();
      const update = await env.DB.prepare(
        'UPDATE users SET used = used + 1, updated_at = ? WHERE code = ? AND used < quota_total'
      )
        .bind(now, auth.nationalCode)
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
    return ok({ answer, quotaRemaining: remaining });
  } catch (err) {
    const parsed = parseHttpError(err, 500);
    return fail(parsed.message, parsed.status);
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

async function askModel(env, modelRow, text, prompt, timeoutMs = 13_000) {
  const base = String(modelRow.base_url || '').trim().replace(/\/+$/, '');
  if (!base) throw new Error('آدرس سرویس تنظیم نشده است.');
  const endpoint = base.endsWith('/chat/completions') ? base : `${base}/chat/completions`;
  const modelName = String(modelRow.model || '').trim();
  if (!modelName) throw new Error('شناسهٔ مدل تنظیم نشده است.');
  const apiKey = await decryptSecret(env, modelRow.api_key_enc || '');
  const effectivePrompt = String(prompt || '').trim() || DEFAULT_SYSTEM_PROMPT;

  const payload = {
    model: modelName,
    messages: [
      { role: 'system', content: effectivePrompt },
      { role: 'user', content: `متن سؤال استخراج‌شده از سند:\n${text.trim()}` },
    ],
    temperature: 0.2,
  };
  const headers = {
    'Content-Type': 'application/json; charset=utf-8',
    'Accept': 'application/json',
  };
  if (apiKey) headers.Authorization = `Bearer ${apiKey}`;

  let response;
  try {
    response = await fetch(endpoint, {
      method: 'POST',
      headers,
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(timeoutMs),
    });
  } catch (err) {
    if (err && (err.name === 'TimeoutError' || err.name === 'AbortError')) {
      throw new Error('زمان پاسخ سرویس به پایان رسید.');
    }
    throw new Error('اتصال به سرویس پاسخ‌گویی ناموفق بود.');
  }
  const raw = await response.text();
  if (!response.ok) {
    const detail = raw.replace(/\s+/g, ' ').trim().slice(0, 200);
    throw new Error(`HTTP ${response.status}${detail ? `: ${detail}` : ''}`);
  }
  let data;
  try {
    data = JSON.parse(raw);
  } catch (_) {
    throw new Error('پاسخ سرویس نامعتبر بود.');
  }
  const content =
    data && data.choices && data.choices[0] && data.choices[0].message
      ? data.choices[0].message.content
      : '';
  const answer = typeof content === 'string' ? content.trim() : '';
  if (!answer) throw new Error('پاسخ خالی از سرویس دریافت شد.');
  return answer;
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
          'SELECT code, name, quota_total, used FROM users ORDER BY created_at DESC, code ASC'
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
        return ok({ systemPrompt });
      }
      if (parts.length === 1 && method === 'PUT') {
        const body = await readJson(request);
        const systemPrompt = String(body.systemPrompt ?? '').trim();
        if (systemPrompt.length > 6000) {
          return fail('پرامپت سیستم بیش از حد طولانی است.', 400);
        }
        const effective = systemPrompt || DEFAULT_SYSTEM_PROMPT;
        const now = Date.now();
        await env.DB.prepare(
          "INSERT INTO settings (key, value, updated_at) VALUES ('system_prompt', ?, ?) " +
            'ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at'
        )
          .bind(effective, now)
          .run();
        return ok({ systemPrompt: effective });
      }
    }

    if (section === 'models') {
      if (parts.length === 1 && method === 'GET') {
        const rows = await env.DB.prepare(
          'SELECT * FROM models ORDER BY position ASC, created_at ASC'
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
          'INSERT INTO models (id, label, base_url, api_key_enc, model, system_prompt, enabled, position, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
        )
          .bind(
            id,
            fields.label,
            fields.baseUrl,
            enc,
            fields.model,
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
              'INSERT INTO models (id, label, base_url, api_key_enc, model, system_prompt, enabled, position, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
            ).bind(id, itemLabel, baseUrl, enc, model, '', 1, startPos + i, now + i, now + i)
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
          'UPDATE models SET label = ?, base_url = ?, api_key_enc = ?, model = ?, system_prompt = ?, enabled = ?, updated_at = ? WHERE id = ?'
        )
          .bind(
            fields.label,
            fields.baseUrl,
            enc,
            fields.model,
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
        const up = body.up === true;
        if (typeof body.up !== 'boolean') return fail('جهت جابه‌جایی نامعتبر است.', 400);
        const rows = await env.DB.prepare(
          'SELECT id FROM models ORDER BY position ASC, created_at ASC'
        ).all();
        const list = rows.results || [];
        const index = list.findIndex((row) => row.id === id);
        if (index < 0) return fail('مدل پیدا نشد.', 404);
        const target = up ? index - 1 : index + 1;
        if (target >= 0 && target < list.length) {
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
  let enabled = true;
  if (typeof body.enabled === 'boolean') enabled = body.enabled;
  else if (existing) enabled = Number(existing.enabled) === 1;
  return { label, baseUrl, model, systemPrompt, enabled };
}
