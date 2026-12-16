import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { computeDobFromFormatter } from "../CreatePatientForm";

/**
 * Typing an age (years / months / days) fills the date of birth.
 * The date of birth must be "today minus that age", with the day clamped
 * to the end of a shorter month, never rolled over into the next month.
 */
describe("computeDobFromFormatter", () => {
  const setToday = (isoLocal: string) => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date(isoLocal));
  };

  afterEach(() => {
    vi.useRealTimers();
  });

  test("1 month on 31 March is 28 February, not today", () => {
    setToday("2027-03-31T10:00:00");
    expect(computeDobFromFormatter({ months: "1" })).toBe("02/28/2027");
  });

  test("1 month on 31 May is 30 April", () => {
    setToday("2027-05-31T10:00:00");
    expect(computeDobFromFormatter({ months: "1" })).toBe("04/30/2027");
  });

  test("1 year on 29 February is 28 February of the year before", () => {
    setToday("2028-02-29T10:00:00");
    expect(computeDobFromFormatter({ years: "1" })).toBe("02/28/2027");
  });

  test("years, months and days together on an ordinary day", () => {
    setToday("2027-06-15T10:00:00");
    expect(
      computeDobFromFormatter({ years: "2", months: "3", days: "10" }),
    ).toBe("03/05/2025");
  });

  test("French locale uses day/month/year", () => {
    setToday("2027-03-31T10:00:00");
    expect(computeDobFromFormatter({ months: "1" }, "fr-FR")).toBe(
      "28/02/2027",
    );
  });
});
