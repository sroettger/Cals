#!/usr/bin/env node
// Zero-password Supabase project resolver & migration runner using the official Management API.
// Allows CI workflows to auto-create/discover the "Cals" project, apply all SQL migrations,
// configure Auth redirect URLs, sync the GEMINI_API_KEY Edge Function secret, and resolve
// SUPABASE_URL + SUPABASE_ANON_KEY from a single SUPABASE_ACCESS_TOKEN secret.
//
// Modes:
//   --resolve    (default) discover the project and write supabase_url / supabase_anon_key to GITHUB_OUTPUT
//   --provision  discover or create the project, apply migrations, patch auth config, set secrets

import { appendFileSync, readdirSync, readFileSync } from "node:fs";
import { randomUUID } from "node:crypto";
import path from "node:path";

const API_BASE = process.env.SUPABASE_API_BASE || "https://api.supabase.com/v1";

export const PROJECT_NAME = "Cals";
export const PROJECT_MATCH = "cals";
export const DEFAULT_SITE_URL = "https://sroettger.github.io/Cals/";
export const DEFAULT_REDIRECT_URLS = "https://sroettger.github.io/Cals/**,cals://auth-callback";

export async function apiRequest(endpoint, token, options = {}, fetchImpl = fetch) {
  const resp = await fetchImpl(`${API_BASE}${endpoint}`, {
    ...options,
    headers: {
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
      ...(options.headers || {}),
    },
  });
  const text = await resp.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = text;
  }
  if (!resp.ok) {
    throw new Error(`Supabase API ${options.method || "GET"} ${endpoint} failed [${resp.status}]: ${text.slice(0, 400)}`);
  }
  return data;
}

/** Picks the Cals project from a project list: name match first, otherwise the single active project. */
export function pickProject(projects) {
  const active = (Array.isArray(projects) ? projects : []).filter(
    (p) => p?.id && !["REMOVED", "GOING_DOWN", "INACTIVE"].includes(String(p.status || "")),
  );
  const named = active.find((p) => String(p.name || "").toLowerCase().includes(PROJECT_MATCH));
  const fallbackSingle = active.length === 1 ? active[0] : null;
  return named || fallbackSingle || null;
}

export async function resolveOrCreateProject({
  token,
  explicitProjectId,
  autoCreate = false,
  fetchImpl = fetch,
  sleep = (ms) => new Promise((r) => setTimeout(r, ms)),
}) {
  let projectId = explicitProjectId?.trim() || "";

  if (!projectId) {
    const projects = await apiRequest("/projects", token, {}, fetchImpl);
    const chosen = pickProject(projects);

    if (chosen) {
      projectId = chosen.id;
    } else if (autoCreate) {
      const orgs = await apiRequest("/organizations", token, {}, fetchImpl);
      if (!Array.isArray(orgs) || orgs.length === 0) {
        throw new Error("No Supabase organization found on this account; create an organization once at https://supabase.com/dashboard");
      }
      const dbPass = `${randomUUID().replace(/-/g, "")}Aa1!`;
      const created = await apiRequest(
        "/projects",
        token,
        {
          method: "POST",
          body: JSON.stringify({
            organization_id: orgs[0].id,
            name: PROJECT_NAME,
            region: process.env.SUPABASE_REGION || "us-east-1",
            db_pass: dbPass,
          }),
        },
        fetchImpl,
      );
      projectId = created.id;
      console.log(`Created new Supabase project '${PROJECT_NAME}' (${projectId}). Waiting for database readiness...`);
      for (let attempt = 0; attempt < 40; attempt++) {
        const info = await apiRequest(`/projects/${projectId}`, token, {}, fetchImpl);
        if (info?.status === "ACTIVE_HEALTHY") break;
        await sleep(5000);
      }
    } else {
      throw new Error(`Could not find a '${PROJECT_NAME}' Supabase project; run Deploy Supabase workflow first or set SUPABASE_PROJECT_ID.`);
    }
  }

  const keys = await apiRequest(`/projects/${projectId}/api-keys`, token, {}, fetchImpl);
  const keyList = Array.isArray(keys) ? keys : [];
  const anonEntry =
    keyList.find((k) => k?.name === "anon" && k?.api_key) ||
    keyList.find((k) => (k?.type === "publishable" || k?.name === "publishable") && k?.api_key);

  if (!anonEntry?.api_key) {
    throw new Error(`Could not resolve public anon/publishable key for project ${projectId}`);
  }

  return {
    projectId,
    supabaseUrl: `https://${projectId}.supabase.co`,
    supabaseAnonKey: anonEntry.api_key,
  };
}

/** Returns sorted pending migrations ({ file, version, name }) not yet present in `appliedVersions`. */
export function listPendingMigrations(files, appliedVersions) {
  const applied = new Set([...(appliedVersions || [])].map(String));
  return [...files]
    .filter((f) => f.endsWith(".sql"))
    .sort()
    .map((file) => {
      const match = /^(\d+)_?(.*)\.sql$/.exec(file);
      return match ? { file, version: match[1], name: match[2] || file } : null;
    })
    .filter((m) => m && !applied.has(m.version));
}

export async function applyMigrationsViaApi({
  token,
  projectId,
  migrationsDir,
  siteUrl = DEFAULT_SITE_URL,
  redirectUrls = DEFAULT_REDIRECT_URLS,
  fetchImpl = fetch,
  readDir = readdirSync,
  readFile = (p) => readFileSync(p, "utf8"),
}) {
  const runSql = async (query) =>
    await apiRequest(
      `/projects/${projectId}/database/query`,
      token,
      { method: "POST", body: JSON.stringify({ query }) },
      fetchImpl,
    );

  await runSql(`
    CREATE SCHEMA IF NOT EXISTS supabase_migrations;
    CREATE TABLE IF NOT EXISTS supabase_migrations.schema_migrations (
      version text PRIMARY KEY,
      statements text[],
      name text
    );
  `);

  const rows = await runSql(`SELECT version FROM supabase_migrations.schema_migrations;`);
  const appliedVersions = (Array.isArray(rows) ? rows : []).map((r) => String(r.version));
  const pending = listPendingMigrations(readDir(migrationsDir), appliedVersions);
  if (pending.length === 0) {
    console.log("All migrations already applied.");
  }

  for (const { file, version, name } of pending) {
    console.log(`Applying migration ${file}...`);
    const sql = readFile(path.join(migrationsDir, file));
    await runSql(sql);
    const safeVersion = version.replace(/'/g, "''");
    const safeName = name.replace(/'/g, "''");
    await runSql(
      `INSERT INTO supabase_migrations.schema_migrations (version, name) VALUES ('${safeVersion}', '${safeName}') ON CONFLICT (version) DO NOTHING;`,
    );
  }

  // Configure Auth redirect URLs + auto-confirm signups so bot/Robo signups never bounce default SMTP
  try {
    await apiRequest(
      `/projects/${projectId}/config/auth`,
      token,
      {
        method: "PATCH",
        body: JSON.stringify({
          site_url: siteUrl,
          uri_allow_list: redirectUrls,
          mailer_autoconfirm: true,
        }),
      },
      fetchImpl,
    );
    console.log("Configured Supabase Auth Site URL, Redirect URLs, and mailer_autoconfirm=true.");
  } catch (err) {
    console.warn("Note: skipped automatic Auth URL patch:", err instanceof Error ? err.message : err);
  }

  return pending.map((m) => m.file);
}

/** Sets Edge Function secrets (only non-empty values). Never logs secret values. */
export async function setEdgeFunctionSecrets({ token, projectId, secrets, fetchImpl = fetch }) {
  const entries = Object.entries(secrets || {})
    .filter(([, v]) => typeof v === "string" && v.trim().length > 0)
    .map(([name, value]) => ({ name, value: value.trim() }));
  if (entries.length === 0) {
    console.log("No Edge Function secrets provided; skipping secret sync.");
    return [];
  }
  await apiRequest(
    `/projects/${projectId}/secrets`,
    token,
    { method: "POST", body: JSON.stringify(entries) },
    fetchImpl,
  );
  const names = entries.map((e) => e.name);
  console.log(`Synced Edge Function secrets: ${names.join(", ")}`);
  return names;
}

/** Non-sensitive aggregate report (row counts only, zero PII). */
export async function reportSchemaHealth({ token, projectId, fetchImpl = fetch }) {
  try {
    const rows = await apiRequest(
      `/projects/${projectId}/database/query`,
      token,
      {
        method: "POST",
        body: JSON.stringify({
          query: `
            SELECT
              (SELECT count(*)::int FROM public.user_profiles) AS user_profiles_count,
              (SELECT count(*)::int FROM public.meal_logs) AS meal_logs_count,
              (SELECT count(*)::int FROM public.daily_checkins) AS daily_checkins_count,
              (SELECT count(*)::int FROM public.favorite_meals) AS favorite_meals_count,
              (SELECT bool_and(c.relrowsecurity) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                 WHERE n.nspname = 'public' AND c.relname IN ('user_profiles','meal_logs','daily_checkins','favorite_meals')) AS rls_enabled;
          `,
        }),
      },
      fetchImpl,
    );
    if (Array.isArray(rows) && rows[0]) {
      console.log("Schema health summary:", JSON.stringify(rows[0]));
    }
  } catch (err) {
    console.warn("Schema health summary skipped:", err instanceof Error ? err.message : err);
  }
}

async function main() {
  const mode = process.argv[2] || "--resolve";
  const token = process.env.SUPABASE_ACCESS_TOKEN?.trim();
  const explicitProjectId = process.env.SUPABASE_PROJECT_ID?.trim();
  const explicitUrl = process.env.SUPABASE_URL?.trim();
  const explicitAnonKey = process.env.SUPABASE_ANON_KEY?.trim();

  if (mode === "--resolve" && explicitUrl && explicitAnonKey) {
    writeOutputs({
      configured: "true",
      project_id: explicitProjectId || "",
      supabase_url: explicitUrl,
      supabase_anon_key: explicitAnonKey,
    });
    return;
  }

  if (!token) {
    console.log("SUPABASE_ACCESS_TOKEN not set; skipping automatic Supabase resolution.");
    writeOutputs({
      configured: "false",
      project_id: explicitProjectId || "",
      supabase_url: explicitUrl || "https://placeholder.supabase.co",
      supabase_anon_key: explicitAnonKey || "public-anon-placeholder-key",
    });
    return;
  }

  const resolved = await resolveOrCreateProject({
    token,
    explicitProjectId,
    autoCreate: mode === "--provision",
  });

  if (mode === "--provision") {
    const migrationsDir = path.resolve(process.cwd(), "supabase/migrations");
    await applyMigrationsViaApi({
      token,
      projectId: resolved.projectId,
      migrationsDir,
    });
    await setEdgeFunctionSecrets({
      token,
      projectId: resolved.projectId,
      secrets: { GEMINI_API_KEY: process.env.GEMINI_API_KEY || "" },
    });
    await reportSchemaHealth({ token, projectId: resolved.projectId });
  }

  writeOutputs({
    configured: "true",
    project_id: resolved.projectId,
    supabase_url: explicitUrl || resolved.supabaseUrl,
    supabase_anon_key: explicitAnonKey || resolved.supabaseAnonKey,
  });
}

export function formatOutputs(values) {
  return Object.entries(values)
    .map(([k, v]) => `${k}=${String(v).replace(/[\r\n]/g, "")}`)
    .join("\n");
}

function writeOutputs(values) {
  const outPath = process.env.GITHUB_OUTPUT;
  if (!outPath) {
    console.log(JSON.stringify({ ...values, supabase_anon_key: values.supabase_anon_key ? "[set]" : "" }));
    return;
  }
  appendFileSync(outPath, `${formatOutputs(values)}\n`, "utf8");
}

if (import.meta.url === `file://${process.argv[1]}`) {
  main().catch((err) => {
    console.error(err);
    process.exit(1);
  });
}
