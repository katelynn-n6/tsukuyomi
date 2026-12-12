// Tsukuyomi explain endpoint. The app POSTs a subtitle line (plus the
// word being studied) and gets back a structured grammar breakdown.
// The model key never leaves the Worker; the app only knows this URL.

interface Env {
  // Typed as any: avoids a workers-types dependency for this prototype.
  AI: any;
  MODEL?: string;
  // Optional shared secret: wrangler secret put KEY.
  KEY?: string;
}

interface Body {
  sentence: string;
  word?: string;
  base?: string;
  reading?: string;
  gloss?: string;
  // /digest requests carry the full subtitle script instead.
  script?: string;
  // /explain requests may carry the cached per-video digest.
  context?: string;
  // /explain requests may carry the paired official English line.
  en?: string;
  // /explain requests may carry up to two preceding JP lines.
  previous?: string;
  // /explain requests may carry the app's tokenization of the line.
  tokens?: string;
  // /digest requests may carry the full English script too.
  en_script?: string;
  // Optional per-request model override (benchmarking).
  model?: string;
}

const HEADERS = {
  "content-type": "application/json",
  "access-control-allow-origin": "*",
  "access-control-allow-headers": "content-type,x-key",
};

function reply(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: HEADERS });
}

function buildMessages(b: Body, model: string) {
  const target = b.word
    ? `The learner is studying the word 「${b.word}」` +
      (b.base && b.base !== b.word ? ` (dictionary form ${b.base})` : "") +
      (b.reading ? `, reading ${b.reading}` : "") +
      (b.gloss ? `, dictionary gloss: ${b.gloss}` : "") +
      "."
    : "No specific target word this time.";

  const context = b.context?.trim()
    ? `Episode context (background; do not re-translate it): ${b.context}\n\n`
    : "";
  const enLine = b.en?.trim()
    ? `Official English subtitle for this line (reference; your own ` +
      `translation may be more literal): ${b.en}\n\n`
    : "";
  const previous = b.previous?.trim()
    ? `Recent earlier lines (context only, do not translate):\n${b.previous}\n\n`
    : "";
  const tokens = b.tokens?.trim()
    ? `The companion app segmented the line as: ${b.tokens}\n` +
      `(one reference reading; verify set phrases before trusting it)\n\n`
    : "";

  const messages = [
    {
      role: "system",
      content:
        "You are a Japanese tutor for an intermediate immersion learner. " +
        "Reply with a single JSON object and nothing else: no markdown " +
        'fences, no commentary. Shape: {"translation": string, ' +
        '"word_role": string, "grammar": [{"point": string, ' +
        '"explain": string}]}. translation: natural English translation ' +
        "of the line, one sentence only. word_role: one short sentence " +
        "on how the target word is used in this line; empty string if " +
        "there is no target word. grammar: at most 3 entries, prefer 2, " +
        "only constructions that actually matter for understanding " +
        "this line; point names the pattern (Japanese where natural), " +
        "explain gives plain-English nuance a dictionary won't, in one " +
        "sentence — two only when the nuance demands it. When a run of " +
        "characters is ambiguous, test alternate " +
        "segmentations before committing — e.g. とっておきの 'kept in " +
        "reserve' vs. Xにとって 'for X' — and keep the parse consistent " +
        "with the speaker and the preceding lines. If two parses stay " +
        "defensible, pick the more likely one and briefly name the " +
        "alternative in a grammar note. When a speaker refers to " +
        "themselves with この＋name, phrase the translation from their " +
        "viewpoint, not as a plan aimed at them.",
    },
    { role: "user", content: `${context}${previous}${enLine}${tokens}Sentence: 「${b.sentence}」\n${target}` },
  ];
  return messages;
}

function digestMessages(b: Body) {
  const en = b.en_script?.trim()
    ? `\n\nOfficial English script for the same episode (use it for name ` +
      `romanizations and plot grounding):\n${b.en_script}`
    : "";
  return [
    {
      role: "system",
      content:
        "You read the subtitles of one Japanese video episode. Reply " +
        "with a single JSON object and nothing else: {\"premise\": string, " +
        "\"characters\": [{\"name\": string, \"note\": string}], " +
        "\"style\": string}. premise: what is happening, at most two " +
        "sentences. characters: up to eight recurring names with one " +
        "short note each (who they are, how they speak). style: one " +
        "sentence on register, dialect, or tone that matters for " +
        "understanding the lines.",
    },
    { role: "user", content: `Subtitle script:\n${b.script}${en}` },
  ];
}

// Models sometimes wrap JSON in fences or a <think/> block; find the
// outermost braces and parse what is inside.
function parseJson(text: string): object | null {
  const cleaned = text.replace(/<think[\s\S]*?<\/think>/g, "");
  const start = cleaned.indexOf("{");
  const end = cleaned.lastIndexOf("}");
  if (start === -1 || end <= start) return null;
  try {
    return JSON.parse(cleaned.slice(start, end + 1));
  } catch {
    return null;
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") return new Response(null, { headers: HEADERS });
    if (request.method !== "POST") return reply({ error: "POST only" }, 405);
    if (env.KEY && request.headers.get("x-key") !== env.KEY) {
      return reply({ error: "bad key" }, 401);
    }

    const body = (await request.json().catch(() => null)) as Body | null;
    const digest = new URL(request.url).pathname.endsWith("/digest");
    if (digest ? !body?.script?.trim() : !body?.sentence?.trim()) {
      return reply({ error: "missing script or sentence" }, 400);
    }

    const model = digest
      ? env.DIGEST_MODEL ?? env.MODEL ?? "@cf/qwen/qwen3.8-27b"
      : ((body?.model as string | undefined)?.trim() ||
        env.MODEL ||
        "@cf/qwen/qwen3.8-27b");
    try {
      const result = (await env.AI.run(model, {
        messages: digest ? digestMessages(body) : buildMessages(body, model),
        // qwen3.8 burns reasoning tokens before the content; leave room.
        max_tokens: 4000,
        // xhigh reasoning is the model default and far too slow for
        // line-by-line requests; low is plenty for grammar breakdowns.
        ...(model.includes("qwen") ? { reasoning_effort: "low" } : {}),
      })) as Record<string, any>;
      // Some models reply {response}, newer ones use OpenAI-style
      // choices[0].message.content. Accept both.
      const text =
        (result.response as string | undefined) ??
        result.choices?.[0]?.message?.content ??
        "";
      const payload = parseJson(text);
      if (!payload) return reply({ error: "unparseable model output" }, 502);
      return reply(payload);
    } catch (err) {
      return reply({ error: String(err) }, 502);
    }
  },
};
