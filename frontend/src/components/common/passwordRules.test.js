import { describe, expect, test } from "vitest";
import { isPasswordValid, passwordRuleFor } from "./passwordRules";

// Same cases as PasswordValidationTest.java, so the forms and the server agree.
const CASES = [
  // password, HAITI and CDI, MINN
  ["Password1", false, true],
  ["Abcdef1%", false, true],
  ["abcde1!", true, false],
  ["Abcdef1*", true, false],
  ["new_PASS1!", true, true],
  ["abcdefg!", true, false],
  ["abcdefg1", false, false],
  ["Abc-def1!", false, false],
  ["ab1!", false, false],
];

describe("passwordRules", () => {
  test.each(CASES)("%s: HAITI/CDI %s, MINN %s", (password, haiti, minn) => {
    const valid = (setting) =>
      isPasswordValid(
        passwordRuleFor({ PasswordRequirments: setting }),
        password,
      );

    expect(valid("HAITI")).toBe(haiti);
    expect(valid("CDI")).toBe(haiti);
    expect(valid("MINN")).toBe(minn);
  });

  test("the setting is read as the server reads it", () => {
    const minn = passwordRuleFor({ PasswordRequirments: "MINN" });
    const cdi = passwordRuleFor({ PasswordRequirments: "CDI" });

    expect(passwordRuleFor({ PasswordRequirments: "cdi" })).toBe(cdi);
    expect(passwordRuleFor({ PasswordRequirments: "" })).toBe(minn);
    expect(passwordRuleFor({ PasswordRequirments: "OTHER" })).toBe(minn);
    expect(passwordRuleFor({ PasswordRequirments: null })).toBe(minn);
  });

  test("the shipped rule applies until the setting has loaded", () => {
    const cdi = passwordRuleFor({ PasswordRequirments: "CDI" });

    expect(passwordRuleFor({})).toBe(cdi);
    expect(passwordRuleFor(undefined)).toBe(cdi);
  });
});
