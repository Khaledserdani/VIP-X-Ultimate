import test from "node:test";
import assert from "node:assert/strict";
import worker, { createIpRateLimiter } from "./worker.js";

test("allows ten requests per IP and rejects the eleventh", () => {
  let time = 1_000;
  const limit = createIpRateLimiter({ now: () => time });
  for (let i = 0; i < 10; i += 1) {
    assert.equal(limit("192.0.2.10").limited, false);
  }
  const blocked = limit("192.0.2.10");
  assert.equal(blocked.limited, true);
  assert.equal(blocked.retryAfterSeconds, 60);
  time += 60_000;
  assert.equal(limit("192.0.2.10").limited, false);
});

test("tracks IP addresses independently", () => {
  const limit = createIpRateLimiter({ now: () => 5_000, maxPerWindow: 1 });
  assert.equal(limit("192.0.2.1").limited, false);
  assert.equal(limit("192.0.2.2").limited, false);
  assert.equal(limit("192.0.2.1").limited, true);
});

test("prunes expired entries when the bounded map reaches capacity", () => {
  let time = 0;
  const limit = createIpRateLimiter({ now: () => time, windowMs: 1_000, maxPerWindow: 1, maxTracked: 2 });
  assert.equal(limit("192.0.2.1").limited, false);
  assert.equal(limit("192.0.2.2").limited, false);
  assert.equal(limit("192.0.2.3").capacityLimited, true);
  time = 1_001;
  assert.equal(limit("192.0.2.3").limited, false);
});

test("rate limits before authorization to slow token guessing", async () => {
  const env = { APP_ACCESS_TOKEN: "expected-token", GEMINI_API_KEY: "test-key" };
  const makeRequest = () => new Request("https://vipx.example/api/chat", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Authorization": "Bearer wrong-token",
      "CF-Connecting-IP": "198.51.100.77"
    },
    body: JSON.stringify({ message: "test" })
  });

  for (let i = 0; i < 10; i += 1) {
    const response = await worker.fetch(makeRequest(), env);
    assert.equal(response.status, 401);
  }
  const blocked = await worker.fetch(makeRequest(), env);
  assert.equal(blocked.status, 429);
  assert.ok(Number(blocked.headers.get("Retry-After")) >= 1);
  assert.match((await blocked.json()).error, /طلبات كثيرة/);
});

test("keeps preflight and unrelated paths outside the rate limiter", async () => {
  const preflight = await worker.fetch(new Request("https://vipx.example/api/chat", { method: "OPTIONS" }), {});
  assert.equal(preflight.status, 200);
  const missing = await worker.fetch(new Request("https://vipx.example/other", { method: "POST" }), {});
  assert.equal(missing.status, 404);
});
