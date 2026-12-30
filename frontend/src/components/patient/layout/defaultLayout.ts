// Produces a layout that mirrors the pre-OGC-1144 hard-coded form exactly.
// Reads the same ConfigurationProperties the form used to read inline so a
// freshly-upgraded instance renders bit-for-bit identically. Later slices
// replace this with a persisted layout; keeping the generator pure makes the
// migration a one-shot "run this once, store the result."

import type {
  ColumnWidth,
  FieldId,
  FieldItem,
  LayoutItem,
  PatientLayout,
  RowBreakItem,
} from "./types";

type ConfigurationProperties = Record<string, string | undefined>;

const configIsTrue = (value?: string) => value === "true";

const FULL: ColumnWidth = { lg: 16, md: 8, sm: 4 };
const HALF: ColumnWidth = { lg: 8, md: 4, sm: 4 };
const QUARTER_WIDE: ColumnWidth = { lg: 4, md: 4, sm: 4 };
const AGE_WIDE: ColumnWidth = { lg: 3, md: 2, sm: 2 };
const AGE_NARROW: ColumnWidth = { lg: 2, md: 2, sm: 2 };

const rowBreak = (visible = true): RowBreakItem => ({
  kind: "rowBreak",
  visible,
});

const field = (
  id: FieldId,
  columnWidth: ColumnWidth,
  opts?: { visible?: boolean; required?: boolean; bare?: boolean },
): FieldItem => ({
  kind: "field",
  id,
  visible: opts?.visible ?? true,
  required: opts?.required ?? false,
  columnWidth,
  bare: opts?.bare,
});

export function defaultPatientLayout(
  cp: ConfigurationProperties,
): PatientLayout {
  const aliasEnabled = configIsTrue(cp.PATIENT_ALIAS_ENABLED);
  const useNewHierarchy = cp.USE_NEW_ADDRESS_HIERARCHY === "true";
  const useLegacyAddress = cp.USE_NEW_ADDRESS_HIERARCHY === "false";
  const gpsEnabled = cp.PATIENT_GPS_CAPTURE_ENABLED === "true";
  const nationalIdRequired = cp.PATIENT_NATIONAL_ID_REQUIRED !== "false";
  const sexRequired = cp.PATIENT_SEX_REQUIRED !== "false";
  const ageRequired = cp.PATIENT_AGE_REQUIRED !== "false";

  const identityItems: LayoutItem[] = [
    rowBreak(),
    field("photo", FULL),
    field("subjectNumber", HALF),
    field("nationalId", HALF, { required: nationalIdRequired }),
    rowBreak(),
    field("lastName", HALF),
    field("firstName", HALF),
    // Historical quirk: when alias is enabled there is no explicit row-break
    // before it, so last/first/aka pack into one row (lg=8*3 > 16, wraps
    // naturally). Preserved as-is.
    field("aka", HALF, { visible: aliasEnabled }),
    rowBreak(),
    field("primaryPhone", HALF),
    field("email", HALF),
    rowBreak(),
    field("gender", QUARTER_WIDE, { required: sexRequired }),
    field("birthDate", QUARTER_WIDE, { required: ageRequired }),
    field("ageYears", AGE_WIDE),
    field("ageMonths", AGE_WIDE),
    field("ageDays", AGE_NARROW),
    rowBreak(),
  ];

  const additionalInfoItems: LayoutItem[] = [
    // Legacy address block, shown only when the new hierarchy is explicitly
    // off. Its row-breaks belong to the block and are hidden with it.
    rowBreak(useLegacyAddress),
    field("addrCity", HALF, { visible: useLegacyAddress }),
    field("addrStreet", HALF, { visible: useLegacyAddress }),
    rowBreak(useLegacyAddress),
    field("addrCamp", HALF, { visible: useLegacyAddress }),
    // Unconditional row-break in the original JSX: kept for layout parity.
    rowBreak(),
    // New-hierarchy block. Both items collapse to nothing when the config is
    // off (components self-gate), and the renderer honors `visible` too. The
    // hierarchy field is `bare` — it emits one Column per level itself
    // because the level count is runtime state (fetched from the backend),
    // not something the layout can enumerate up front.
    field("addressSearch", FULL, { visible: useNewHierarchy }),
    field("addressHierarchy", FULL, { visible: useNewHierarchy, bare: true }),
    // Legacy region/district pair, shown only when the new hierarchy is
    // explicitly off.
    field("healthRegion", HALF, { visible: useLegacyAddress }),
    field("healthDistrict", HALF, { visible: useLegacyAddress }),
    rowBreak(),
    // GPS block — the original conditional included its own leading
    // row-break, preserved here so turning GPS on/off doesn't shift the rest.
    ...(gpsEnabled
      ? [rowBreak(), field("gpsLatitude", HALF), field("gpsLongitude", HALF)]
      : []),
    rowBreak(),
    field("education", HALF),
    field("maritalStatus", HALF),
    rowBreak(),
    field("nationality", HALF),
    field("otherNationality", HALF),
    rowBreak(),
    field("occupation", HALF),
    field("targetDiseaseProgramme", HALF),
    // No row-break before customNotes in the original — customNotes is lg=16
    // so Carbon's Grid naturally wraps it onto its own row.
    field("customNotes", FULL),
  ];

  const emergencyContactItems: LayoutItem[] = [
    rowBreak(),
    field("ecLastName", HALF),
    field("ecFirstName", HALF),
    rowBreak(),
    field("ecEmail", HALF),
    field("ecPhone", HALF),
    rowBreak(),
  ];

  return {
    sections: [
      {
        id: "identity",
        visible: true,
        items: identityItems,
      },
      {
        id: "emergencyContact",
        titleKey: "emergencyContactInfo.title",
        visible: true,
        items: emergencyContactItems,
      },
      {
        id: "additionalInfo",
        titleKey: "patient.label.additionalInfo",
        visible: true,
        items: additionalInfoItems,
      },
      {
        id: "identificationDocuments",
        titleKey: "patient.idDoc.title",
        // Title can be overridden via PATIENT_ID_DOCUMENTS_LABEL. Non-i18n
        // string; keep it as an override rather than conflating with titleKey.
        titleOverride: cp.PATIENT_ID_DOCUMENTS_LABEL?.trim() || undefined,
        visible: true,
        items: [field("identificationDocuments", FULL)],
      },
    ],
  };
}
