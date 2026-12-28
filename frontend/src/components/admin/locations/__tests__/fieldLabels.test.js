import { createIntl } from "react-intl";
import en from "../../../../languages/en.json";
import { fieldLabel, fieldValue } from "../fieldLabels";

/**
 * OGC-1753: history and import changes read as the form does, whichever key
 * the server used for the field.
 */
const intl = createIntl({ locale: "en", messages: en });

const LISTS = {
  categories: [{ id: "1372", label: "Health centre" }],
  serviceTypes: [{ id: "INPATIENT", label: "Inpatient" }],
};

describe("fieldLabel", () => {
  it.each([
    ["supervisingFacility", "Supervising facility"],
    ["categoryId", "Category"],
    ["category", "Category"],
    ["referral.approvalStatus", "Approval status"],
    ["approvalStatus", "Approval status"],
    ["organization", "Organization"],
    ["internetAddress", "Website"],
    ["reportEmails", "Report email addresses"],
    ["reportPhone", "Report SMS or WhatsApp number"],
    ["identifier:MFL", "MFL"],
    ["somethingNew", "somethingNew"],
  ])("names %s as %s", (field, label) => {
    expect(fieldLabel(intl, field)).toBe(label);
  });
});

describe("fieldValue", () => {
  it("shows a stored list id by its name and keeps a value no list names", () => {
    expect(fieldValue(intl, "categoryId", "1372", LISTS)).toBe("Health centre");
    expect(fieldValue(intl, "serviceType", "INPATIENT", LISTS)).toBe(
      "Inpatient",
    );
    expect(fieldValue(intl, "categoryId", "9999", LISTS)).toBe("9999");
    expect(fieldValue(intl, "categoryId", "1372", null)).toBe("1372");
    expect(fieldValue(intl, "category", "Health centre", LISTS)).toBe(
      "Health centre",
    );
  });

  it("shows the active flag as Yes or No and no value as (empty)", () => {
    expect(fieldValue(intl, "active", "Y", LISTS)).toBe("Yes");
    expect(fieldValue(intl, "active", "N", LISTS)).toBe("No");
    expect(fieldValue(intl, "city", null, LISTS)).toBe("(empty)");
    expect(fieldValue(intl, "city", "", LISTS)).toBe("(empty)");
    expect(fieldValue(intl, "city", "Lae", LISTS)).toBe("Lae");
  });
});
