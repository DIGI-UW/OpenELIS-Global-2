import { describe, expect, it } from "vitest";
import {
  deploymentHalfKnown,
  deploymentParts,
  deploymentReversed,
  deploymentValue,
  isDeploymentValue,
  temperatureOutsideRange,
  trapDetailsValid,
} from "./trapDetails";

describe("trap details (OGC-777)", () => {
  it("keeps a date alone, or a date and a time with two hour digits", () => {
    expect(deploymentValue("2026-01-13", "")).toBe("2026-01-13");
    expect(deploymentValue("2026-01-13", "6:05")).toBe("2026-01-13T06:05");
    expect(deploymentValue("2026-01-13", "18:30")).toBe("2026-01-13T18:30");
    expect(deploymentValue("", "18:30")).toBe("");
  });

  it("keeps a time that does not read as one as typed, and calls it invalid", () => {
    const value = deploymentValue("2026-01-13", "25:99");
    expect(value).toBe("2026-01-13T25:99");
    expect(isDeploymentValue(value)).toBe(false);
    expect(deploymentParts(value)).toEqual({
      date: "2026-01-13",
      time: "25:99",
    });
    expect(trapDetailsValid({ vecDeploymentStart: value })).toBe(false);
  });

  it("reads back the date and the time of a kept value", () => {
    expect(deploymentParts("2026-01-13T06:05")).toEqual({
      date: "2026-01-13",
      time: "06:05",
    });
    expect(deploymentParts("2026-01-13")).toEqual({
      date: "2026-01-13",
      time: "",
    });
    expect(deploymentParts("")).toEqual({ date: "", time: "" });
  });

  it("accepts empty, date-only and date-and-time values", () => {
    expect(trapDetailsValid({})).toBe(true);
    expect(
      trapDetailsValid({
        vecDeploymentStart: "2026-01-13",
        vecDeploymentEnd: "2026-01-15T06:00",
      }),
    ).toBe(true);
  });

  it("finds a deployment that ends before it starts, by moment or by date", () => {
    expect(deploymentReversed("2026-01-15T06:00", "2026-01-15T05:59")).toBe(
      true,
    );
    expect(deploymentReversed("2026-01-15T06:00", "2026-01-15T06:00")).toBe(
      false,
    );
    expect(deploymentReversed("2026-01-15T06:00", "2026-01-15")).toBe(false);
    expect(deploymentReversed("2026-01-15", "2026-01-14T23:00")).toBe(true);
    expect(deploymentReversed("2026-01-15", "")).toBe(false);
  });

  it("finds a deployment with only one end known", () => {
    expect(deploymentHalfKnown("2026-01-15", "")).toBe(true);
    expect(deploymentHalfKnown("", "2026-01-15")).toBe(true);
    expect(deploymentHalfKnown("", "")).toBe(false);
    expect(deploymentHalfKnown("2026-01-13", "2026-01-15")).toBe(false);
  });

  it("finds a storage temperature outside -80 to 40 degrees", () => {
    expect(temperatureOutsideRange("-80")).toBe(false);
    expect(temperatureOutsideRange("40")).toBe(false);
    expect(temperatureOutsideRange("-80.5")).toBe(true);
    expect(temperatureOutsideRange("41")).toBe(true);
    expect(temperatureOutsideRange("")).toBe(false);
  });
});
