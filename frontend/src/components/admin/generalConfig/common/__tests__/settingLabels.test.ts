import { createIntl } from "react-intl";
import { describe, expect, it } from "vitest";
import en from "../../../../../languages/en.json";
import fr from "../../../../../languages/fr.json";
import {
  settingDescription,
  settingInstruction,
  settingName,
  settingValue,
} from "../settingLabels";

const english = createIntl({ locale: "en", messages: en });
const british = createIntl({ locale: "en-GB", messages: en });
const UNTRANSLATED = "sortQaEvents";
const UNTRANSLATED_ID = `siteInformation.description.${UNTRANSLATED}` as const;
/**
 * French the way the app loads it. One description is held at its English text,
 * which is what a reader gets both while fr.json lacks the key and after a
 * Transifex sync copies the English over, so no sync can change these tests.
 */
const french = createIntl({
  locale: "fr",
  messages: { ...en, ...fr, [UNTRANSLATED_ID]: en[UNTRANSLATED_ID] },
});

const TRANSLATED = "useMultiLevelValidation";
const FROM_SERVER = "Trier les non-conformités par ordre alphabétique";

describe("settingInstruction", () => {
  it("keeps the server's French while the catalogue's entry is still English", () => {
    expect(settingInstruction(french, UNTRANSLATED, FROM_SERVER, true)).toBe(
      FROM_SERVER,
    );
  });

  it("shows the catalogue's English over the server's English fallback", () => {
    expect(
      settingInstruction(french, UNTRANSLATED, "Turning on will sort", false),
    ).toBe(en[UNTRANSLATED_ID]);
  });

  it("shows the French catalogue text once the key is translated", () => {
    const id = `siteInformation.description.${TRANSLATED}`;
    expect(fr[id]).toBeDefined();

    expect(
      settingInstruction(french, TRANSLATED, "texte du serveur", true),
    ).toBe(fr[id]);
  });

  it.each([
    ["en", english],
    ["en-GB", british],
  ])("shows the catalogue text in English (%s)", (_, intl) => {
    expect(settingInstruction(intl, UNTRANSLATED, "stored text", false)).toBe(
      en[UNTRANSLATED_ID],
    );
  });

  it("falls back to the catalogue's English when the server sends nothing", () => {
    expect(settingInstruction(french, UNTRANSLATED, "", true)).toBe(
      en[UNTRANSLATED_ID],
    );
  });

  it("shows the server's text for a setting without a key", () => {
    expect(settingInstruction(french, "noSuchSetting", FROM_SERVER, true)).toBe(
      FROM_SERVER,
    );
    expect(settingInstruction(english, "noSuchSetting", "stored", false)).toBe(
      "stored",
    );
  });
});

describe("settingName and settingDescription", () => {
  it("name a keyed setting from the catalogue and keep others as stored", () => {
    expect(settingName(english, UNTRANSLATED)).toBe(
      "Sort non-conformity events alphabetically",
    );
    expect(settingName(english, "noSuchSetting")).toBe("noSuchSetting");
    expect(settingDescription(english, "noSuchSetting", "stored")).toBe(
      "stored",
    );
  });
});

describe("settingValue", () => {
  it.each([
    [english, "true", "True"],
    [english, "false", "False"],
    [french, "true", "Vrai"],
    [french, "false", "Faux"],
  ])(
    "shows a yes/no setting in the reader's language",
    (intl, value, shown) => {
      expect(settingValue(intl, "boolean", value)).toBe(shown);
    },
  );

  it("keeps every other value as stored", () => {
    expect(settingValue(english, "text", "true")).toBe("true");
    expect(settingValue(english, "boolean", "")).toBe("");
    expect(settingValue(english, "dictionary", "Yes")).toBe("Yes");
  });
});

describe("settingDescription", () => {
  it("asks for plain text on the header line, which refuses markup", () => {
    const text = settingDescription(english, "additional site info", "stored");

    expect(text).toContain("plain text");
    expect(text).not.toMatch(/\bbr\b/i);
  });
});
