import { beforeEach, expect, it, vi } from "vitest";
import {
  deleteAnalyzerTypeDraft,
  listAnalyzerTypeDrafts,
  updateAnalyzerTypeDraft,
} from "./analyzerService";

beforeEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
  localStorage.setItem("CSRF", "test-csrf");
});

it("sends the complete profile through the authenticated OE2 draft endpoint", async () => {
  const profile = {
    profileMeta: { id: "site.test" },
    configDefaults: { extractionOverrides: { arbitrary: "retained" } },
  };
  vi.spyOn(globalThis, "fetch").mockResolvedValue({
    ok: true,
    json: async () => ({ draftId: "draft/one", profile, validationIssues: [] }),
  } as Response);
  const result = await new Promise((resolve) =>
    updateAnalyzerTypeDraft("draft/one", profile, resolve),
  );
  expect(fetch).toHaveBeenCalledWith(
    expect.stringContaining("/rest/analyzer-types/drafts/draft%2Fone"),
    {
      credentials: "include",
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
        "X-CSRF-Token": "test-csrf",
      },
      body: JSON.stringify({ profile }),
    },
  );
  expect(result).toEqual({
    draftId: "draft/one",
    profile,
    validationIssues: [],
  });
});

it("preserves an unsuccessful HTTP status even if the server sends no JSON error", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue({
    ok: false,
    status: 503,
    statusText: "Unavailable",
    json: async () => {
      throw new Error("not JSON");
    },
  } as unknown as Response);
  const result = await new Promise((resolve) =>
    updateAnalyzerTypeDraft("draft-1", {}, resolve),
  );
  expect(result).toEqual({
    status: 503,
    statusCode: 503,
    statusText: "Unavailable",
  });
});

it("asks the OE2 draft list, encoding the search", async () => {
  const drafts: unknown[] = [];
  vi.spyOn(globalThis, "fetch").mockResolvedValue({
    ok: true,
    status: 200,
    headers: new Headers({ "content-type": "application/json" }),
    json: async () => drafts,
  } as Response);
  const result = await new Promise((resolve) =>
    listAnalyzerTypeDrafts("Sysmex XN&1", resolve),
  );
  expect(String((fetch as any).mock.calls[0][0])).toContain(
    "/rest/analyzer-types/drafts?search=Sysmex%20XN%261",
  );
  expect(result).toEqual(drafts);
});

it("discards a draft with an authenticated DELETE and reports success without a body", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue({
    ok: true,
    status: 204,
    json: async () => {
      throw new Error("no body");
    },
  } as unknown as Response);
  const result = await new Promise((resolve) =>
    deleteAnalyzerTypeDraft("draft/one", resolve),
  );
  expect(fetch).toHaveBeenCalledWith(
    expect.stringContaining("/rest/analyzer-types/drafts/draft%2Fone"),
    {
      credentials: "include",
      method: "DELETE",
      headers: { "X-CSRF-Token": "test-csrf" },
    },
  );
  expect(result).toEqual({ discarded: true });
});

it("reports a refused discard with the server's error", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue({
    ok: false,
    status: 404,
    json: async () => ({ error: "Unknown draft" }),
  } as Response);
  const result = await new Promise((resolve) =>
    deleteAnalyzerTypeDraft("gone", resolve),
  );
  expect(result).toEqual({
    discarded: false,
    error: "Unknown draft",
    statusCode: 404,
  });
});

it("discards a draft on the chosen Bridge", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue({ ok: true } as Response);
  await new Promise((resolve) =>
    deleteAnalyzerTypeDraft("draft-1", resolve, "2"),
  );
  expect(fetch).toHaveBeenCalledWith(
    expect.stringContaining("/rest/analyzer-types/drafts/draft-1?bridgeId=2"),
    expect.objectContaining({ method: "DELETE" }),
  );
});
