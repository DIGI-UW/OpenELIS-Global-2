import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  deleteFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";
import { saveLimitRows } from "./saveLimitRows";

vi.mock("../../utils/Utils", () => ({
  postToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
  deleteFromOpenElisServer: vi.fn(),
}));

const MESSAGES = {
  saveError: "Could not save this row.",
  removeError: "Could not remove this row.",
};

const payloadFor = (limit) => ({
  thresholdType: limit.type,
  maxValue: limit.upper ?? null,
});

const storedHighLimit = () => ({
  MAXIMUM: {
    row: { id: "902", thresholdType: "MAXIMUM", maxValue: "0" },
    payload: { thresholdType: "MAXIMUM", maxValue: "0" },
  },
});

describe("saveLimitRows (OGC-1682)", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("leaves a stored row alone when its values did not change", async () => {
    const stored = storedHighLimit();

    const errors = await saveLimitRows(
      stored,
      [{ type: "MAXIMUM", upper: "0" }],
      payloadFor,
      MESSAGES,
    );

    expect(errors).toEqual({});
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(deleteFromOpenElisServer).not.toHaveBeenCalled();
  });

  it("keeps the stored values when an update is refused, so the next Save tries it again", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({
        ok: false,
        status: 400,
        json: () =>
          Promise.resolve({
            errors: { maxValue: "Maximum value cannot be negative" },
          }),
      }),
    );
    const stored = storedHighLimit();

    const errors = await saveLimitRows(
      stored,
      [{ type: "MAXIMUM", upper: "-3" }],
      payloadFor,
      MESSAGES,
    );

    expect(errors).toEqual({ MAXIMUM: "Maximum value cannot be negative" });
    expect(stored.MAXIMUM.payload.maxValue).toBe("0");

    await saveLimitRows(
      stored,
      [{ type: "MAXIMUM", upper: "-3" }],
      payloadFor,
      MESSAGES,
    );
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(2);
  });

  it("says a stored row could not be removed, and keeps it stored", async () => {
    deleteFromOpenElisServer.mockImplementation((url, callback) =>
      callback(409),
    );
    const stored = storedHighLimit();

    const errors = await saveLimitRows(stored, [], payloadFor, MESSAGES);

    expect(errors).toEqual({ MAXIMUM: "Could not remove this row." });
    expect(stored.MAXIMUM.row.id).toBe("902");
  });

  it("says a row was not saved when the server gave no reason", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback(undefined),
    );
    const stored = {};

    const errors = await saveLimitRows(
      stored,
      [{ type: "MINIMUM", upper: null }],
      payloadFor,
      MESSAGES,
    );

    expect(errors).toEqual({ MINIMUM: "Could not save this row." });
    expect(stored).toEqual({});
  });
});
