import { describe, expect, it } from "vitest";
import { safeInternalPath, withQueryParam } from "./UrlUtils";

describe("safeInternalPath", () => {
  it("preserves internal paths with query state", () => {
    expect(
      safeInternalPath("/analyzers/types/profile/mapping?revision=2"),
    ).toBe("/analyzers/types/profile/mapping?revision=2");
  });

  it("rejects protocol-relative and absolute return targets", () => {
    expect(safeInternalPath("//evil.example", "/analyzers/types")).toBe(
      "/analyzers/types",
    );
    expect(safeInternalPath("/\\evil.example", "/analyzers/types")).toBe(
      "/analyzers/types",
    );
    expect(safeInternalPath("https://evil.example", "/analyzers/types")).toBe(
      "/analyzers/types",
    );
  });
});

describe("withQueryParam", () => {
  it("adds the parameter after any existing query", () => {
    expect(withQueryParam("/rest/types", "bridgeId", "2")).toBe(
      "/rest/types?bridgeId=2",
    );
    expect(withQueryParam("/rest/types/a?revision=3", "bridgeId", "2")).toBe(
      "/rest/types/a?revision=3&bridgeId=2",
    );
  });

  it("leaves the address alone when there is no value", () => {
    expect(withQueryParam("/rest/types", "bridgeId", null)).toBe("/rest/types");
    expect(withQueryParam("/rest/types", "bridgeId", "")).toBe("/rest/types");
  });
});
