import { thresholdRowError } from "./thresholdErrors";

describe("thresholdRowError", () => {
  test("names the field the server refused", () => {
    expect(
      thresholdRowError({
        status: 400,
        errors: { maxValue: "Maximum value cannot be negative" },
      }),
    ).toBe("Maximum value cannot be negative");
  });

  test("gives the server's own reason first", () => {
    expect(
      thresholdRowError({
        status: 400,
        error: "Lower bound must be less than or equal to upper bound.",
      }),
    ).toBe("Lower bound must be less than or equal to upper bound.");
  });

  test("joins several refused fields", () => {
    expect(
      thresholdRowError({
        errors: {
          minValue: "Minimum value cannot be negative",
          maxValue: "Maximum value cannot be negative",
        },
      }),
    ).toBe("Minimum value cannot be negative Maximum value cannot be negative");
  });

  test("answers nothing when the server gave no reason", () => {
    expect(thresholdRowError({ status: 400 })).toBeNull();
    expect(thresholdRowError(undefined)).toBeNull();
    expect(thresholdRowError({ errors: { maxValue: "" } })).toBeNull();
  });
});
