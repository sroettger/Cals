// Run with: deno test --allow-env supabase/functions/_shared/
import { assert, assertEquals, assertRejects } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { AiError, DEFAULT_AI_MODEL, requestJsonCompletion } from "./ai.ts";

type Captured = { url: string; body: Record<string, unknown> };

function mockFetch(responses: Array<{ status: number; body: unknown }>, captured: Captured[]): typeof fetch {
  let i = 0;
  return ((url: string | URL | Request, init?: RequestInit) => {
    captured.push({ url: String(url), body: JSON.parse(String(init?.body ?? "{}")) });
    const r = responses[Math.min(i++, responses.length - 1)];
    return Promise.resolve(
      new Response(typeof r.body === "string" ? r.body : JSON.stringify(r.body), { status: r.status }),
    );
  }) as typeof fetch;
}

const okReply = (content: string) => ({ choices: [{ message: { content } }] });

Deno.test("requestJsonCompletion sends multimodal JSON-mode request and parses fenced JSON", async () => {
  const captured: Captured[] = [];
  const out = await requestJsonCompletion({
    system: "sys",
    userText: "describe",
    imageBase64: "/9j/AAAA",
    apiKey: "test-key",
    fetchImpl: mockFetch([{ status: 200, body: okReply('```json\n{"title":"Toast"}\n```') }], captured),
  });
  assertEquals(out, { title: "Toast" });
  assertEquals(captured.length, 1);
  assert(captured[0].url.includes("generativelanguage.googleapis.com/v1beta/openai/chat/completions"));
  const body = captured[0].body as {
    model: string;
    response_format: { type: string };
    messages: Array<{ role: string; content: unknown }>;
  };
  assertEquals(body.model, DEFAULT_AI_MODEL);
  assertEquals(body.response_format, { type: "json_object" });
  const userParts = body.messages[1].content as Array<{ type: string; image_url?: { url: string } }>;
  assertEquals(userParts[1].type, "image_url");
  assertEquals(userParts[1].image_url?.url, "data:image/jpeg;base64,/9j/AAAA");
});

Deno.test("requestJsonCompletion falls back to the next Gemini model on 404/429", async () => {
  const captured: Captured[] = [];
  const out = await requestJsonCompletion({
    system: "s",
    userText: "u",
    apiKey: "k",
    fetchImpl: mockFetch(
      [
        { status: 404, body: { error: { message: "model not found" } } },
        { status: 200, body: okReply('{"ok":true}') },
      ],
      captured,
    ),
  });
  assertEquals(out, { ok: true });
  assertEquals(captured.length, 2);
  assert(captured[0].body.model !== captured[1].body.model);
});

Deno.test("requestJsonCompletion maps upstream failures and garbage to AiError", async () => {
  const err = await assertRejects(
    () =>
      requestJsonCompletion({
        system: "s",
        userText: "u",
        apiKey: "k",
        fetchImpl: mockFetch([{ status: 401, body: "bad key" }], []),
      }),
    AiError,
  );
  assertEquals((err as AiError).status, 502);

  const err2 = await assertRejects(
    () =>
      requestJsonCompletion({
        system: "s",
        userText: "u",
        apiKey: "k",
        fetchImpl: mockFetch([{ status: 200, body: okReply("I cannot help with that.") }], []),
      }),
    AiError,
  );
  assertEquals((err2 as AiError).status, 502);
});

Deno.test("requestJsonCompletion sets reasoning_effort=low, max_tokens>=8192, and retries truncated JSON", async () => {
  const captured: Captured[] = [];
  const out = await requestJsonCompletion({
    system: "s",
    userText: "u",
    maxTokens: 2048,
    apiKey: "k",
    fetchImpl: mockFetch(
      [
        { status: 200, body: { choices: [{ finish_reason: "length", message: { content: '{"title":"Overnight Oa' } }] } },
        { status: 200, body: okReply('{"title":"Overnight Oats"}') },
      ],
      captured,
    ),
  });
  assertEquals(out, { title: "Overnight Oats" });
  assertEquals(captured.length, 2);
  assertEquals(captured[0].body.reasoning_effort, "low");
  assertEquals(captured[0].body.max_tokens, 8192);
});

Deno.test("requestJsonCompletion attaches all images in imagesBase64 in order", async () => {
  const captured: Captured[] = [];
  const out = await requestJsonCompletion({
    system: "sys",
    userText: "analyze 3 photos",
    imagesBase64: ["/9j/ONE=", "/9j/TWO=", "/9j/THREE="],
    apiKey: "test-key",
    fetchImpl: mockFetch([{ status: 200, body: okReply('{"title":"Full Lunch"}') }], captured),
  });
  assertEquals(out, { title: "Full Lunch" });
  const body = captured[0].body as { messages: Array<{ content: unknown }> };
  const userParts = body.messages[1].content as Array<{ type: string; image_url?: { url: string } }>;
  assertEquals(userParts.length, 4);
  assertEquals(userParts[0].type, "text");
  assertEquals(userParts[1].image_url?.url, "data:image/jpeg;base64,/9j/ONE=");
  assertEquals(userParts[2].image_url?.url, "data:image/jpeg;base64,/9j/TWO=");
  assertEquals(userParts[3].image_url?.url, "data:image/jpeg;base64,/9j/THREE=");
});
