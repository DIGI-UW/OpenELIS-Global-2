import { describe, expect, it } from "vitest";
import {
  EMPTY_PLACEMENT,
  isEmptyPlacement,
  placementPreview,
  placementProblem,
} from "./qcPlacement";

const lead = {
  ...EMPTY_PLACEMENT,
  blanksAtStart: 1,
  controlsAtStart: ["LOW", "NORMAL"],
  controlsAtEnd: ["NORMAL"],
  duplicateEvery: 10,
};

describe("placementPreview", () => {
  it("counts a forty-sample batch the way the server lays it out", () => {
    expect(placementPreview(lead, 40)).toEqual({
      blanks: 1,
      controls: 3,
      duplicates: 4,
      positions: 48,
    });
  });

  it("places repeating blanks and controls between samples, never after the last", () => {
    expect(
      placementPreview(
        {
          ...EMPTY_PLACEMENT,
          blankEvery: 2,
          controlEvery: 3,
          controlEveryLevel: "HIGH",
        },
        6,
      ),
    ).toEqual({ blanks: 2, controls: 1, duplicates: 0, positions: 9 });
  });

  it("places no repeating control without its level", () => {
    const rules = { ...EMPTY_PLACEMENT, controlEvery: 2 };
    expect(isEmptyPlacement(rules)).toBe(true);
    expect(placementPreview(rules, 40).positions).toBe(0);
  });

  it("plans nothing for empty rules", () => {
    expect(isEmptyPlacement(EMPTY_PLACEMENT)).toBe(true);
    expect(placementPreview(EMPTY_PLACEMENT, 40).positions).toBe(0);
  });
});

describe("placementProblem", () => {
  it("accepts empty and sensible rules", () => {
    expect(placementProblem(EMPTY_PLACEMENT)).toBeNull();
    expect(placementProblem(lead)).toBeNull();
  });

  it("refuses counts and intervals out of range", () => {
    expect(placementProblem({ ...lead, blanksAtStart: 21 })).toBe(
      "error.testCatalog.qc.placement.blanksAtStart",
    );
    expect(placementProblem({ ...lead, duplicateEvery: 0 })).toBe(
      "error.testCatalog.qc.placement.every",
    );
    expect(placementProblem({ ...lead, blankEvery: 2.5 })).toBe(
      "error.testCatalog.qc.placement.every",
    );
  });

  it("needs both the level and the interval of a repeating control", () => {
    expect(placementProblem({ ...lead, controlEvery: 5 })).toBe(
      "error.testCatalog.qc.placement.repeatingControl",
    );
    expect(placementProblem({ ...lead, controlEveryLevel: "LOW" })).toBe(
      "error.testCatalog.qc.placement.repeatingControl",
    );
  });
});
