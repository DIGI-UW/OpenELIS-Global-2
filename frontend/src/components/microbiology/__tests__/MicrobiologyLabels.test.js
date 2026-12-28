import { describe, expect, it } from "vitest";
import { createIntl, createIntlCache } from "react-intl";
import {
  formatCulturePurpose,
  formatMicrobiologyActivityNote,
  formatMicrobiologyEnum,
} from "../MicrobiologyLabels";
import messages from "../../../languages/en.json";

const intl = createIntl({ locale: "en", messages }, createIntlCache());

describe("formatMicrobiologyEnum", () => {
  it("preserves microbiology acronyms in status labels", () => {
    expect(formatMicrobiologyEnum("QC_FAILED", intl)).toBe("QC Failed");
    expect(formatMicrobiologyEnum("AST_REVIEWED", intl)).toBe("AST Reviewed");
  });
  it("calls a partial report Partial, never Preliminary or Interim", () => {
    for (const value of [
      "PRELIM_RELEASED",
      "PRELIMINARY_RELEASED",
      "PRELIMINARY_REPORT_RELEASED",
    ]) {
      expect(formatMicrobiologyEnum(value, intl)).toMatch(/^Partial/);
    }
  });
});

describe("formatMicrobiologyActivityNote", () => {
  const french = createIntl(
    {
      locale: "fr",
      messages: {
        ...messages,
        "microbiology.case.timeline.testOnSpecimen": "{test} sur {specimen}",
      },
    },
    createIntlCache(),
  );
  it("formats a request note from its structured test and specimen", () => {
    for (const activityType of ["REQUEST_OWNED", "REQUEST_FULFILLED"]) {
      const activity = {
        activityType,
        note: "Urine culture on Urine",
        structuredData: JSON.stringify({
          requestId: "7",
          testName: "Urine culture",
          specimen: "Urine",
        }),
      };
      expect(formatMicrobiologyActivityNote(activity, french)).toBe(
        "Urine culture sur Urine",
      );
    }
  });
  it("keeps the stored note for a request recorded without names", () => {
    const activity = {
      activityType: "REQUEST_OWNED",
      note: "41",
      structuredData: JSON.stringify({ requestId: "41" }),
    };
    expect(formatMicrobiologyActivityNote(activity, french)).toBe("41");
  });
});

describe("formatCulturePurpose", () => {
  it("names every configured purpose, not only diagnosis and screening", () => {
    expect(formatCulturePurpose(intl, "CONFIRMATORY_TESTING")).toBe(
      "Confirmatory testing",
    );
    expect(formatCulturePurpose(intl, "TREATMENT_FOLLOW_UP")).toBe(
      "Treatment follow-up",
    );
    expect(
      formatCulturePurpose(intl, "OUTREACH_CLINIC", [
        { code: "OUTREACH_CLINIC", displayName: "Outreach clinic" },
      ]),
    ).toBe("Outreach clinic");
    expect(formatCulturePurpose(intl, "DIAGNOSTIC")).toBe(
      "Clinical diagnosis or treatment",
    );
    expect(formatCulturePurpose(intl, null)).toBe("Unspecified");
  });
});
