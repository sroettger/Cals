// Direct Google Gemini OpenAI-compatible Chat Completions client (multimodal + JSON mode).
// Defaults to Google AI Studio's official OpenAI-compatible endpoint using the GEMINI_API_KEY
// Edge Function secret, with optional AI_BASE_URL / AI_API_KEY / AI_MODEL overrides.
//
// Privacy: image bytes are only ever placed in the outgoing request body. Nothing in this module
// logs request payloads; use redactForLog() if a payload ever needs to be printed.

const DEFAULT_AI_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
export const DEFAULT_AI_MODEL = "gemini-3.5-flash";
export const GEMINI_FALLBACK_MODELS = [
  "gemini-3.5-flash",
  "gemini-3.5-flash-lite",
  "gemini-3.1-flash-lite",
] as const;

const DEPRECATED_GEMINI_MODELS = new Set([
  "gemini-2.5-flash",
  "gemini-2.5-pro",
  "gemini-3-flash-preview",
  "gemini-2.0-flash",
  "gemini-2.0-flash-lite",
]);

export type ChatContentPart =
  | { type: "text"; text: string }
  | { type: "image_url"; image_url: { url: string } };

export type ChatMessage = {
  role: "system" | "user" | "assistant";
  content: string | ChatContentPart[];
};

export class AiError extends Error {
  status: number;
  constructor(message: string, status: number) {
    super(message);
    this.name = "AiError";
    this.status = status;
  }
}

export function getAiApiKey(): string {
  const key = Deno.env.get("GEMINI_API_KEY")?.trim() || Deno.env.get("AI_API_KEY")?.trim();
  if (!key) {
    throw new AiError("GEMINI_API_KEY is not configured in Supabase Edge Function secrets", 500);
  }
  return key;
}

export function resolveAiModel(requested?: string): string {
  const override = Deno.env.get("AI_MODEL")?.trim();
  if (override) return override;
  if (!requested) return DEFAULT_AI_MODEL;
  const stripped = requested.replace(/^google\//i, "").trim();
  if (!stripped || DEPRECATED_GEMINI_MODELS.has(stripped)) return DEFAULT_AI_MODEL;
  return stripped;
}

export function extractAiErrorDetail(rawBody: string, status: number): string {
  const trimmed = rawBody.trim();
  if (!trimmed) return `HTTP ${status}`;
  try {
    const parsed = JSON.parse(trimmed) as {
      error?: { message?: string; status?: string } | string;
      message?: string;
    };
    if (typeof parsed.error === "string") return `${status}: ${parsed.error}`.slice(0, 220);
    if (parsed.error && typeof parsed.error === "object" && parsed.error.message) {
      return `${status}: ${parsed.error.message}`.slice(0, 220);
    }
    if (typeof parsed.message === "string") return `${status}: ${parsed.message}`.slice(0, 220);
  } catch {
    // Non-JSON upstream error
  }
  return `${status}: ${trimmed.slice(0, 200)}`;
}

function isPermanentAuthFailure(status: number, bodyText: string): boolean {
  if (status === 401 || status === 402) return true;
  if (status === 400 || status === 403) {
    const lower = bodyText.toLowerCase();
    return lower.includes("api_key_invalid") || lower.includes("api key not valid");
  }
  return false;
}

/** Builds an OpenAI-compatible image part from raw JPEG base64 (no data: prefix). */
export function jpegImagePart(base64: string): ChatContentPart {
  return { type: "image_url", image_url: { url: `data:image/jpeg;base64,${base64}` } };
}

/** Deep-copies a payload replacing any data: URLs / long base64 blobs so it is safe to log. */
export function redactForLog(val: unknown): unknown {
  if (typeof val === "string") {
    if (val.startsWith("data:")) return `[redacted data url, ${val.length} chars]`;
    if (val.length > 512 && /^[A-Za-z0-9+/=\s]+$/.test(val)) return `[redacted base64, ${val.length} chars]`;
    return val;
  }
  if (Array.isArray(val)) return val.map(redactForLog);
  if (val && typeof val === "object") {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(val as Record<string, unknown>)) out[k] = redactForLog(v);
    return out;
  }
  return val;
}

export async function callAiChatCompletions(
  payload: Record<string, unknown>,
  explicitApiKey?: string,
  fetchImpl: typeof fetch = fetch,
): Promise<Response> {
  const apiKey = explicitApiKey || getAiApiKey();
  const endpoint = Deno.env.get("AI_BASE_URL")?.trim() || DEFAULT_AI_URL;
  const primaryModel = resolveAiModel(typeof payload.model === "string" ? payload.model : undefined);
  const isGeminiEndpoint = endpoint.includes("generativelanguage.googleapis.com");
  const hasExplicitModelEnv = Boolean(Deno.env.get("AI_MODEL")?.trim());

  const candidateModels =
    isGeminiEndpoint && !hasExplicitModelEnv
      ? Array.from(new Set([primaryModel, ...GEMINI_FALLBACK_MODELS]))
      : [primaryModel];

  let lastResponse: Response | null = null;
  for (let i = 0; i < candidateModels.length; i++) {
    const model = candidateModels[i];
    const resp = await fetchImpl(endpoint, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${apiKey}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ ...payload, model }),
    });

    if (resp.ok || i === candidateModels.length - 1) {
      return resp;
    }

    const errText = await resp.text();
    const rebuilt = () =>
      new Response(errText, { status: resp.status, statusText: resp.statusText, headers: resp.headers });

    if (isPermanentAuthFailure(resp.status, errText)) {
      return rebuilt();
    }

    if (
      resp.status === 429 ||
      resp.status === 404 ||
      resp.status === 403 ||
      resp.status === 400 ||
      resp.status >= 500
    ) {
      console.warn(
        `Gemini model '${model}' returned ${resp.status} (${extractAiErrorDetail(errText, resp.status)}); falling back to '${candidateModels[i + 1]}'`,
      );
      lastResponse = rebuilt();
      continue;
    }

    return rebuilt();
  }

  return lastResponse as Response;
}

/**
 * Robustly extracts a JSON object from a model reply: strips ```json fences, leading prose,
 * and trailing commentary. Returns null when no object can be parsed.
 */
export function extractJsonObject(text: unknown): Record<string, unknown> | null {
  if (typeof text !== "string") return null;
  let s = text.trim();
  if (!s) return null;

  const fence = /```(?:json|JSON)?\s*([\s\S]*?)```/.exec(s);
  if (fence?.[1]) s = fence[1].trim();

  const tryParse = (candidate: string): Record<string, unknown> | null => {
    try {
      const parsed = JSON.parse(candidate);
      if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
        return parsed as Record<string, unknown>;
      }
      if (Array.isArray(parsed) && parsed[0] && typeof parsed[0] === "object") {
        return parsed[0] as Record<string, unknown>;
      }
    } catch {
      // fall through
    }
    return null;
  };

  const direct = tryParse(s);
  if (direct) return direct;

  const start = s.indexOf("{");
  const end = s.lastIndexOf("}");
  if (start >= 0 && end > start) {
    const sliced = s.slice(start, end + 1);
    const parsed = tryParse(sliced);
    if (parsed) return parsed;
    // Tolerate trailing commas, a common LLM JSON defect.
    return tryParse(sliced.replace(/,\s*([}\]])/g, "$1"));
  }
  return null;
}

export interface JsonCompletionOptions {
  system: string;
  userText: string;
  imageBase64?: string | null;
  imagesBase64?: string[] | null;
  temperature?: number;
  maxTokens?: number;
  model?: string;
  fetchImpl?: typeof fetch;
  apiKey?: string;
}

/**
 * Sends a (optionally multimodal, single- or multi-image) JSON-mode chat completion and returns the parsed object.
 * Uses max_tokens >= 8192 and reasoning_effort = "low" on Gemini 3.x thinking models so hidden
 * thinking tokens never starve or truncate the JSON output, and retries once on a fallback model
 * if the first reply is still unparseable.
 */
export async function requestJsonCompletion(opts: JsonCompletionOptions): Promise<Record<string, unknown>> {
  const userContent: ChatContentPart[] = [{ type: "text", text: opts.userText }];
  const images = opts.imagesBase64 && opts.imagesBase64.length > 0
    ? opts.imagesBase64
    : opts.imageBase64
    ? [opts.imageBase64]
    : [];
  for (const img of images) {
    if (img) userContent.push(jpegImagePart(img));
  }

  const messages: ChatMessage[] = [
    { role: "system", content: opts.system },
    { role: "user", content: userContent },
  ];

  const endpoint = Deno.env.get("AI_BASE_URL")?.trim() || DEFAULT_AI_URL;
  const isGeminiEndpoint = endpoint.includes("generativelanguage.googleapis.com");
  const effectiveMaxTokens = Math.max(opts.maxTokens ?? 8192, 8192);

  const attemptOnce = async (modelOverride?: string, tempOverride?: number) => {
    const reqPayload: Record<string, unknown> = {
      model: modelOverride ?? opts.model,
      messages,
      temperature: tempOverride ?? opts.temperature ?? 0.2,
      max_tokens: effectiveMaxTokens,
      response_format: { type: "json_object" },
    };
    if (isGeminiEndpoint) {
      reqPayload.reasoning_effort = "low";
    }

    const resp = await callAiChatCompletions(
      reqPayload,
      opts.apiKey,
      opts.fetchImpl ?? fetch,
    );

    const bodyText = await resp.text();
    if (!resp.ok) {
      const detail = extractAiErrorDetail(bodyText, resp.status);
      console.error(`Gemini request failed: ${detail}`);
      const message =
        resp.status === 402
          ? "Gemini API credits are depleted — top up at ai.studio/projects or update GEMINI_API_KEY"
          : resp.status === 429
          ? "AI is busy right now, please retry shortly"
          : "AI analysis failed";
      throw new AiError(message, resp.status === 429 ? 429 : 502);
    }

    let content: unknown = null;
    let finishReason: unknown = null;
    try {
      const parsed = JSON.parse(bodyText) as {
        choices?: Array<{ finish_reason?: unknown; message?: { content?: unknown } }>;
      };
      finishReason = parsed.choices?.[0]?.finish_reason;
      content = parsed.choices?.[0]?.message?.content;
      if (Array.isArray(content)) {
        content = content
          .map((p) => (p && typeof p === "object" && "text" in p ? String((p as { text: unknown }).text) : ""))
          .join("");
      }
    } catch {
      content = null;
    }

    return { obj: extractJsonObject(content), content, finishReason };
  };

  const first = await attemptOnce();
  if (first.obj) return first.obj;

  console.warn("Primary Gemini reply was not valid JSON; retrying once with fallback model", {
    finishReason: first.finishReason,
    chars: typeof first.content === "string" ? first.content.length : 0,
  });

  const fallbackModel = GEMINI_FALLBACK_MODELS[1];
  const second = await attemptOnce(fallbackModel, 0.1);
  if (second.obj) return second.obj;

  console.error("Gemini reply was not valid JSON after retry", {
    finishReason: second.finishReason,
    chars: typeof second.content === "string" ? second.content.length : 0,
  });
  throw new AiError("AI returned an unreadable answer, please retry", 502);
}
