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
/** French the way the app loads it: English fills every key not yet translated. */
const french = createIntl({ locale: "fr", messages: { ...en, ...fr } });

const UNTRANSLATED = "sortQaEvents";
const TRANSLATED = "useMultiLevelValidation";
const FROM_SERVER = "Trier les non-conformités par ordre alphabétique";

describe("settingInstruction", () => {
  it("keeps the server's French while the catalogue's entry is still English", () => {
    expect(fr[`siteInformation.description.${UNTRANSLATED}`]).toBeUndefined();

    expect(settingInstruction(french, UNTRANSLATED, FROM_SERVER, true)).toBe(
      FROM_SERVER,
    );
  });

  it("shows the catalogue's English over the server's English fallback", () => {
    expect(
      settingInstruction(french, UNTRANSLATED, "Turning on will sort", false),
    ).toBe(en[`siteInformation.description.${UNTRANSLATED}`]);
  });

  it("treats a catalogue entry Transifex copied over in English as untranslated", () => {
    const copied = createIntl({
      locale: "fr",
      messages: {
        ...en,
        ...fr,
        [`siteInformation.description.${UNTRANSLATED}`]:
          en[`siteInformation.description.${UNTRANSLATED}`],
      },
    });

    expect(settingInstruction(copied, UNTRANSLATED, FROM_SERVER, true)).toBe(
      FROM_SERVER,
    );
    expect(settingInstruction(copied, UNTRANSLATED, "Stored", false)).toBe(
      en[`siteInformation.description.${UNTRANSLATED}`],
    );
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
      en[`siteInformation.description.${UNTRANSLATED}`],
    );
  });

  it("falls back to the catalogue's English when the server sends nothing", () => {
    expect(settingInstruction(french, UNTRANSLATED, "", true)).toBe(
      en[`siteInformation.description.${UNTRANSLATED}`],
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
