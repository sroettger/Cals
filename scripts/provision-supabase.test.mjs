// Run with: node --test scripts/
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  applyMigrationsViaApi,
  DEFAULT_REDIRECT_URLS,
  formatOutputs,
  listPendingMigrations,
  pickProject,
  resolveOrCreateProject,
  setEdgeFunctionSecrets,
} from "./provision-supabase.mjs";

function mockFetch(routes, calls) {
  return async (url, init = {}) => {
    const u = String(url).replace(/^https:\/\/api\.supabase\.com\/v1/, "");
    const method = init.method || "GET";
    calls.push({ method, path: u, body: init.body ? JSON.parse(init.body) : null });
    const handler = routes[`${method} ${u}`] ?? routes[`${method} *`];
    const result = typeof handler === "function" ? handler(init) : handler;
    if (result === undefined) return new Response("not found", { status: 404 });
    return new Response(JSON.stringify(result), { status: 200 });
  };
}

test("pickProject prefers a project named Cals, else the single active project", () => {
  assert.equal(
    pickProject([
      { id: "a", name: "Tatani", status: "ACTIVE_HEALTHY" },
      { id: "b", name: "Cals", status: "ACTIVE_HEALTHY" },
    ]).id,
    "b",
  );
  assert.equal(pickProject([{ id: "x", name: "Other", status: "ACTIVE_HEALTHY" }]).id, "x");
  assert.equal(
    pickProject([
      { id: "x", name: "Other", status: "ACTIVE_HEALTHY" },
      { id: "y", name: "Another", status: "ACTIVE_HEALTHY" },
    ]),
    null,
  );
  assert.equal(pickProject([{ id: "c", name: "cals", status: "REMOVED" }]), null);
});

test("resolveOrCreateProject resolves URL and anon key", async () => {
  const calls = [];
  const fetchImpl = mockFetch(
    {
      "GET /projects": [{ id: "proj123", name: "Cals", status: "ACTIVE_HEALTHY" }],
      "GET /projects/proj123/api-keys": [
        { name: "service_role", api_key: "secret" },
        { name: "anon", api_key: "anon-key" },
      ],
    },
    calls,
  );
  const r = await resolveOrCreateProject({ token: "t", fetchImpl });
  assert.deepEqual(r, { projectId: "proj123", supabaseUrl: "https://proj123.supabase.co", supabaseAnonKey: "anon-key" });
});

test("resolveOrCreateProject creates a 'Cals' project in provision mode", async () => {
  const calls = [];
  const fetchImpl = mockFetch(
    {
      "GET /projects": [],
      "GET /organizations": [{ id: "org1" }],
      "POST /projects": { id: "newproj" },
      "GET /projects/newproj": { status: "ACTIVE_HEALTHY" },
      "GET /projects/newproj/api-keys": [{ type: "publishable", api_key: "pub" }],
    },
    calls,
  );
  const r = await resolveOrCreateProject({ token: "t", autoCreate: true, fetchImpl, sleep: async () => {} });
  assert.equal(r.projectId, "newproj");
  assert.equal(r.supabaseAnonKey, "pub");
  const create = calls.find((c) => c.method === "POST" && c.path === "/projects");
  assert.equal(create.body.name, "Cals");
  assert.equal(create.body.organization_id, "org1");
});

test("listPendingMigrations sorts and skips applied versions", () => {
  const pending = listPendingMigrations(
    ["20261207000000_b.sql", "README.md", "20261206000000_initial_cals_schema.sql", "20261201000000_old.sql"],
    ["20261201000000"],
  );
  assert.deepEqual(
    pending.map((p) => p.file),
    ["20261206000000_initial_cals_schema.sql", "20261207000000_b.sql"],
  );
  assert.equal(pending[0].name, "initial_cals_schema");
});

test("applyMigrationsViaApi applies pending migrations and patches Cals auth redirects", async () => {
  const calls = [];
  const fetchImpl = mockFetch(
    {
      "POST /projects/p/database/query": (init) => {
        const q = JSON.parse(init.body).query;
        if (q.includes("SELECT version FROM")) return [{ version: "20261201000000" }];
        return [];
      },
      "PATCH /projects/p/config/auth": {},
    },
    calls,
  );
  const applied = await applyMigrationsViaApi({
    token: "t",
    projectId: "p",
    migrationsDir: "/fake",
    fetchImpl,
    readDir: () => ["20261201000000_old.sql", "20261206000000_initial_cals_schema.sql"],
    readFile: (p) => `-- ${p}\nSELECT 1;`,
  });
  assert.deepEqual(applied, ["20261206000000_initial_cals_schema.sql"]);
  const auth = calls.find((c) => c.method === "PATCH");
  assert.equal(auth.body.uri_allow_list, DEFAULT_REDIRECT_URLS);
  assert.ok(auth.body.uri_allow_list.includes("cals://auth-callback"));
  assert.ok(calls.some((c) => c.body?.query?.includes("INSERT INTO supabase_migrations.schema_migrations")));
});

test("setEdgeFunctionSecrets sends only non-empty secrets", async () => {
  const calls = [];
  const fetchImpl = mockFetch({ "POST /projects/p/secrets": {} }, calls);
  assert.deepEqual(await setEdgeFunctionSecrets({ token: "t", projectId: "p", secrets: { GEMINI_API_KEY: "" }, fetchImpl }), []);
  assert.equal(calls.length, 0);
  const names = await setEdgeFunctionSecrets({
    token: "t",
    projectId: "p",
    secrets: { GEMINI_API_KEY: " abc ", EMPTY: "" },
    fetchImpl,
  });
  assert.deepEqual(names, ["GEMINI_API_KEY"]);
  assert.deepEqual(calls[0].body, [{ name: "GEMINI_API_KEY", value: "abc" }]);
});

test("formatOutputs writes GITHUB_OUTPUT lines without newlines", () => {
  assert.equal(
    formatOutputs({ supabase_url: "https://x.supabase.co", supabase_anon_key: "a\nb" }),
    "supabase_url=https://x.supabase.co\nsupabase_anon_key=ab",
  );
});
