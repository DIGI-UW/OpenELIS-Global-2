import { describe, expect, it } from "vitest";
import { groupTestParts } from "./ResultParts";

const row = (id, tube, componentId = null) => ({
  id,
  testId: "7",
  sampleGroupingNumber: 1,
  accessionNumber: "ACC-1",
  instrumentSpecimenId: tube,
  componentId,
});

const message = (receipt, ...rows) =>
  rows.map((r) => ({ ...r, deliveryReceiptId: receipt }));

describe("groupTestParts", () => {
  it("gives the same test on two tubes of one order a decision each", () => {
    const { decisionHeadIds, partIds } = groupTestParts([
      row("1", "TUBE-1"),
      row("2", "TUBE-2"),
    ]);

    expect([...decisionHeadIds].sort()).toEqual(["1", "2"]);
    expect(partIds.size).toBe(0);
  });

  it("decides a test's components on its tube with it", () => {
    const { decisionHeadIds, partsByHeadId } = groupTestParts([
      row("1", "TUBE-1"),
      row("2", "TUBE-1", "component-log"),
    ]);

    expect([...decisionHeadIds]).toEqual(["1"]);
    expect(partsByHeadId.get("1").map((part) => part.id)).toEqual(["2"]);
  });

  it("counts a row staged without a tube id as its accession's tube", () => {
    const { decisionHeadIds } = groupTestParts([
      row("1", null),
      row("2", null, "component-log"),
    ]);

    expect([...decisionHeadIds]).toEqual(["1"]);
  });

  // OGC-1667: a reading sent again shows beneath the test with the components
  // its own message carried, not with the first reading's.
  it("shows each reading of a test with the components its message carried", () => {
    const { decisionHeadIds, partsByHeadId, partIds } = groupTestParts([
      ...message("receipt-a", row("1", null), row("2", null, "ct")),
      ...message(
        "receipt-b",
        { ...row("3", null), readOnly: true },
        { ...row("4", null, "ct"), readOnly: true },
      ),
    ]);

    expect([...decisionHeadIds]).toEqual(["1"]);
    expect(partsByHeadId.get("1").map((part) => part.id)).toEqual(["2"]);
    expect(partsByHeadId.get("3").map((part) => part.id)).toEqual(["4"]);
    expect([...partIds].sort()).toEqual(["2", "4"]);
  });

  // A not-detected reading carries a call and no number: its main row is on
  // the call's component.
  it("shows a later not-detected reading with the components its message carried", () => {
    const { decisionHeadIds, partsByHeadId, partIds } = groupTestParts([
      ...message("receipt-a", row("1", null), row("2", null, "ct")),
      ...message(
        "receipt-b",
        { ...row("3", null, "call"), readOnly: true },
        { ...row("4", null, "ct"), readOnly: true },
      ),
    ]);

    expect([...decisionHeadIds]).toEqual(["1"]);
    expect(partsByHeadId.get("1").map((part) => part.id)).toEqual(["2"]);
    expect(partsByHeadId.get("3").map((part) => part.id)).toEqual(["4"]);
    expect([...partIds].sort()).toEqual(["2", "4"]);
  });

  it("keeps the decision on a not-detected reading, not on a later number waiting on it", () => {
    const { decisionHeadIds, partsByHeadId, partIds } = groupTestParts([
      ...message("receipt-a", row("1", null, "call"), row("2", null, "ct")),
      ...message(
        "receipt-b",
        { ...row("3", null), readOnly: true },
        { ...row("4", null, "ct"), readOnly: true },
      ),
    ]);

    expect([...decisionHeadIds]).toEqual(["1"]);
    expect(partsByHeadId.get("1").map((part) => part.id)).toEqual(["2"]);
    expect(partsByHeadId.get("3").map((part) => part.id)).toEqual(["4"]);
    expect([...partIds].sort()).toEqual(["2", "4"]);
  });

  it("heads a not-detected reading sent alone with its call", () => {
    const { decisionHeadIds, partsByHeadId } = groupTestParts(
      message("receipt-a", row("1", null, "call"), row("2", null, "ct")),
    );

    expect([...decisionHeadIds]).toEqual(["1"]);
    expect(partsByHeadId.get("1").map((part) => part.id)).toEqual(["2"]);
  });

  // A copy waits on the reading staged before it; deciding the copy would
  // decide that reading, so the reading keeps the test's decision while held.
  it.each([["awaiting_placement"], ["unknown_analyzer_result_value"]])(
    "keeps the decision on a reading held for %s, not on the copy waiting on it",
    (reason) => {
      const { decisionHeadIds } = groupTestParts([
        { ...row("1", null), importIssueReason: reason },
        { ...row("3", null), readOnly: true },
      ]);

      expect([...decisionHeadIds]).toEqual(["1"]);
    },
  );

  it("still puts the decision on a reading that is not held over a held one", () => {
    const { decisionHeadIds } = groupTestParts([
      { ...row("1", null), importIssueReason: "awaiting_placement" },
      row("3", null),
    ]);

    expect([...decisionHeadIds]).toEqual(["3"]);
  });

  it("shows a component of no known message with the test's first reading", () => {
    const { partsByHeadId } = groupTestParts([
      row("1", null),
      row("3", null),
      row("4", null, "ct"),
    ]);

    expect(partsByHeadId.get("1").map((part) => part.id)).toEqual(["4"]);
    expect(partsByHeadId.get("3")).toBeUndefined();
  });
});
