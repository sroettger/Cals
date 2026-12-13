// Analyze a meal from a photo, nutrition label, or text description with Gemini.
// The image is forwarded transiently to Gemini and is never stored or logged server-side.
import { corsHeaders, jsonResponse, requireAuthUser } from "../_shared/auth.ts";
import { AiError, requestJsonCompletion } from "../_shared/ai.ts";
import { buildMealPrompt, normalizeMealAnalysis, parseAnalyzeMealRequest } from "../_shared/nutrition.ts";

// Up to 5 photos (<= 12 MB raw / ~16 MB base64) plus JSON context headroom.
const MAX_BODY_BYTES = 18 * 1024 * 1024;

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
    return jsonResponse({ error: "Images too large (max 12 MB total)" }, 413);
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return jsonResponse({ error: "Invalid JSON body" }, 400);
  }

  const parsed = parseAnalyzeMealRequest(body);
  if (!parsed.ok) return jsonResponse({ error: parsed.error }, parsed.status);
  const request = parsed.value;

  const started = Date.now();
  try {
    const prompt = buildMealPrompt(request);
    const raw = await requestJsonCompletion({
      system: prompt.system,
      userText: prompt.user,
      imagesBase64: request.images_base64,
      temperature: 0.2,
      maxTokens: 8192,
    });
    const result = normalizeMealAnalysis(raw, {
      allowedCatalogKeys: request.catalog_keys,
      fallbackMealType: request.meal_type,
      localTime: request.local_time,
    });
    console.log(
      `analyze-meal ok mode=${request.mode} images=${request.images_base64.length} items=${result.items.length} chips=${result.chips.length} ms=${Date.now() - started}`,
    );
    return jsonResponse(result);
  } catch (err) {
    if (err instanceof AiError) {
      return jsonResponse({ error: err.message }, err.status);
    }
    console.error("analyze-meal error:", err instanceof Error ? err.message : "unknown");
    return jsonResponse({ error: "Meal analysis failed" }, 500);
  }
});
