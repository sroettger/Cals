// Proactive nutrition coach: close today's macro gap, plan from a fridge/menu photo, or answer a question.
// Images are forwarded transiently to Gemini and are never stored or logged server-side.
import { corsHeaders, jsonResponse, requireAuthUser } from "../_shared/auth.ts";
import { AiError, requestJsonCompletion } from "../_shared/ai.ts";
import { buildCoachPrompt, normalizeCoachAdvice, parseCoachAdviseRequest } from "../_shared/nutrition.ts";

const MAX_BODY_BYTES = 9 * 1024 * 1024;

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405);
  }

  const auth = await requireAuthUser(req);
  if (auth instanceof Response) return auth;

  const contentLength = Number(req.headers.get("content-length") ?? "0");
  if (contentLength > MAX_BODY_BYTES) {
    return jsonResponse({ error: "Image too large (max 6 MB)" }, 413);
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return jsonResponse({ error: "Invalid JSON body" }, 400);
  }

  const parsed = parseCoachAdviseRequest(body);
  if (!parsed.ok) return jsonResponse({ error: parsed.error }, parsed.status);
  const request = parsed.value;

  const started = Date.now();
  try {
    const prompt = buildCoachPrompt(request);
    const raw = await requestJsonCompletion({
      system: prompt.system,
      userText: prompt.user,
      imageBase64: request.image_base64,
      temperature: 0.4,
      maxTokens: 8192,
    });
    const result = normalizeCoachAdvice(raw);
    console.log(`coach-advise ok mode=${request.mode} options=${result.options.length} ms=${Date.now() - started}`);
    return jsonResponse(result);
  } catch (err) {
    if (err instanceof AiError) {
      return jsonResponse({ error: err.message }, err.status);
    }
    console.error("coach-advise error:", err instanceof Error ? err.message : "unknown");
    return jsonResponse({ error: "Coach advice failed" }, 500);
  }
});
