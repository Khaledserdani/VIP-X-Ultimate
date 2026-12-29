const FREE_MODEL = "gemini-3.1-flash-lite";

const RATE_LIMIT_WINDOW_MS = 60_000;
const RATE_LIMIT_MAX_REQUESTS = 10;
const RATE_LIMIT_MAX_TRACKED_IPS = 5_000;

/**
 * Best-effort, per-isolate IP limiter.
 * Cloudflare may run several isolates/instances, so this is not a global quota.
 * The map is bounded and expired entries are periodically removed.
 */
export function createIpRateLimiter({
  now = () => Date.now(),
  windowMs = RATE_LIMIT_WINDOW_MS,
  maxPerWindow = RATE_LIMIT_MAX_REQUESTS,
  maxTracked = RATE_LIMIT_MAX_TRACKED_IPS
} = {}) {
  if (!Number.isFinite(windowMs) || windowMs <= 0) throw new TypeError("windowMs must be positive");
  if (!Number.isInteger(maxPerWindow) || maxPerWindow < 1) throw new TypeError("maxPerWindow must be a positive integer");
  if (!Number.isInteger(maxTracked) || maxTracked < 1) throw new TypeError("maxTracked must be a positive integer");

  const buckets = new Map();
  let calls = 0;

  const pruneExpired = (currentTime) => {
    for (const [ip, bucket] of buckets) {
      if (currentTime - bucket.windowStart >= windowMs || currentTime < bucket.windowStart) {
        buckets.delete(ip);
      }
    }
  };

  return (ipAddress) => {
    const currentTime = now();
    const ip = String(ipAddress || "unknown").slice(0, 128);
    calls += 1;

    if (calls % 256 === 0 || buckets.size >= maxTracked) {
      pruneExpired(currentTime);
    }

    let bucket = buckets.get(ip);
    if (bucket && (currentTime < bucket.windowStart || currentTime - bucket.windowStart >= windowMs)) {
      buckets.delete(ip);
      bucket = undefined;
    }

    if (!bucket) {
      if (buckets.size >= maxTracked) {
        return { limited: true, retryAfterSeconds: Math.max(1, Math.ceil(windowMs / 1000)), capacityLimited: true };
      }
      bucket = { windowStart: currentTime, count: 0 };
      buckets.set(ip, bucket);
    }

    if (bucket.count >= maxPerWindow) {
      const remainingMs = Math.max(0, windowMs - (currentTime - bucket.windowStart));
      return {
        limited: true,
        retryAfterSeconds: Math.max(1, Math.ceil(remainingMs / 1000)),
        capacityLimited: false
      };
    }

    bucket.count += 1;
    return { limited: false, remaining: maxPerWindow - bucket.count };
  };
}

const rateLimitIp = createIpRateLimiter();

export default {
  async fetch(request, env) {
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "POST, OPTIONS",
      "Access-Control-Allow-Headers": "Authorization, Content-Type"
    };
    if (request.method === "OPTIONS") return new Response(null, { headers: cors });
    const json = (data, status = 200, extraHeaders = {}) => new Response(JSON.stringify(data), {
      status,
      headers: { ...cors, ...extraHeaders, "Content-Type": "application/json; charset=utf-8" }
    });

    if (new URL(request.url).pathname !== "/api/chat" || request.method !== "POST") {
      return json({ error: "Not found" }, 404);
    }

    // Cloudflare supplies this header. Do not trust X-Forwarded-For from clients.
    // The limit is intentionally checked before token validation to slow token guessing.
    const clientIp = request.headers.get("CF-Connecting-IP") || "unknown";
    const limit = rateLimitIp(clientIp);
    if (limit.limited) {
      return json(
        { error: "طلبات كثيرة؛ انتظر قليلاً ثم حاول مجدداً." },
        429,
        { "Retry-After": String(limit.retryAfterSeconds) }
      );
    }

    if (!env.APP_ACCESS_TOKEN || !env.GEMINI_API_KEY) {
      return json({ error: "يلزم إعداد GEMINI_API_KEY وAPP_ACCESS_TOKEN في أسرار Worker." }, 503);
    }
    if (request.headers.get("Authorization") !== `Bearer ${env.APP_ACCESS_TOKEN}`) {
      return json({ error: "Unauthorized" }, 401);
    }

    try {
      const body = await request.json();
      const message = String(body.message || "").trim();
      if (!message || message.length > 8000) return json({ error: "Invalid message" }, 400);

      const history = Array.isArray(body.history)
        ? body.history.slice(-12).map(item => ({
            role: item.role === "assistant" ? "model" : "user",
            parts: [{ text: String(item.content || "").slice(0, 4000) }]
          })).filter(item => item.parts[0].text.trim().length > 0)
        : [];
      history.push({ role: "user", parts: [{ text: message }] });

      // Fixed to a model listed in Google's free tier. No paid-provider fallback exists.
      const upstream = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${FREE_MODEL}:generateContent`,
        {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            "x-goog-api-key": env.GEMINI_API_KEY
          },
          body: JSON.stringify({
            systemInstruction: {
              parts: [{
                text: "You are VIP X Ultimate's Arabic-first assistant. Be accurate, safe, concise, and clear. Never claim to unlock paid features in third-party apps. If uncertain, say so."
              }]
            },
            contents: history,
            generationConfig: { temperature: 0.4, maxOutputTokens: 2048 }
          })
        }
      );

      const data = await upstream.json().catch(() => ({}));
      if (!upstream.ok) {
        const status = upstream.status === 429 ? 429 : 502;
        return json({
          error: upstream.status === 429
            ? "وصلنا إلى حد الاستخدام المجاني حالياً. لا توجد أي محاولة للتحويل إلى خدمة مدفوعة؛ جرّب لاحقاً."
            : "تعذر الاتصال بخدمة Gemini المجانية. لم يتم استخدام أي مزوّد مدفوع."
        }, status);
      }

      const reply = (data.candidates?.[0]?.content?.parts || [])
        .map(part => part.text || "")
        .join("")
        .trim();
      if (!reply) return json({ error: "لم تصل إجابة نصية من الخدمة المجانية." }, 502);
      return json({ reply, provider: "Gemini Free Tier", model: FREE_MODEL });
    } catch (_) {
      return json({ error: "فشل الاتصال. بقيت الوظائف المحلية متاحة ولم يُستدعَ أي مزوّد مدفوع." }, 500);
    }
  }
};
