import { beforeEach, describe, expect, it, vi } from "vitest";
import { getFromOpenElisServer } from "../utils/Utils";
import { eqaFieldsForCycle } from "./eqaCyclePreset";

vi.mock("../utils/Utils", () => ({ getFromOpenElisServer: vi.fn() }));

const answers = {
  "/rest/eqa/my-programs?active=true": [
    { id: 11, programName: "Chemistry" },
    { id: 12, programName: "Haematology" },
  ],
  "/rest/eqa/my-programs/11/open-cycles": [{ id: 7, deadline: "2026-12-20" }],
  "/rest/eqa/my-programs/12/open-cycles": [
    { id: 8 },
    { id: 9, deadline: "2026-12-31" },
  ],
};

describe("eqaFieldsForCycle", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(answers[url]),
    );
  });

  it("finds the enrollment whose open cycles include the cycle, with its deadline", async () => {
    await expect(eqaFieldsForCycle("9", "en-US")).resolves.toEqual({
      eqaProgramId: "12",
      eqaCycleId: "9",
      eqaDeadline: "12/31/2026",
    });
  });

  it("leaves the deadline alone when the cycle has none", async () => {
    await expect(eqaFieldsForCycle("8", "en-US")).resolves.toEqual({
      eqaProgramId: "12",
      eqaCycleId: "8",
    });
  });

  it("finds nothing for a cycle no active enrollment has open", async () => {
    await expect(eqaFieldsForCycle("99", "en-US")).resolves.toBeNull();
  });

  it("asks nothing when the link names no cycle", async () => {
    await expect(eqaFieldsForCycle(null, "en-US")).resolves.toBeNull();
    expect(getFromOpenElisServer).not.toHaveBeenCalled();
  });

  it("finds nothing when the server does not answer with a list", async () => {
    getFromOpenElisServer.mockImplementation((_url, callback) =>
      callback(undefined),
    );
    await expect(eqaFieldsForCycle("9", "en-US")).resolves.toBeNull();
  });
});
