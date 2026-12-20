import { afterEach, describe, expect, test, vi } from "vitest";
import { openPopupSafe } from "./popupSafe";

describe("openPopupSafe", () => {
  afterEach(() => vi.restoreAllMocks());

  test.each([
    { name: "an open window", popup: { closed: false }, expected: true },
    { name: "null", popup: null, expected: false },
    { name: "a closed window", popup: { closed: true }, expected: false },
    { name: "a stub without closed", popup: {}, expected: false },
  ])("$name returns $expected", ({ popup, expected }) => {
    const open = vi.spyOn(window, "open").mockReturnValue(popup);
    expect(openPopupSafe("/report")).toBe(expected);
    expect(open).toHaveBeenCalledWith("/report", "_blank");
  });

  test("a throwing window.open counts as blocked", () => {
    vi.spyOn(window, "open").mockImplementation(() => {
      throw new Error("blocked");
    });
    expect(openPopupSafe("/report")).toBe(false);
  });
});
