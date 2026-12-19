// OGC-1144 slice 1: schema that describes today's patient form as data.
// Later slices persist admin edits of this shape and feed it to the renderer.

export type PatientLayout = {
  sections: LayoutSection[];
};

export type SectionId =
  | "identity"
  | "emergencyContact"
  | "additionalInfo"
  | "identificationDocuments";

export type LayoutSection = {
  id: SectionId;
  // i18n key for the AccordionItem title. Identity has no title (it renders
  // pre-accordion), so the field is optional.
  titleKey?: string;
  // Non-null wins over titleKey; used for PATIENT_ID_DOCUMENTS_LABEL and
  // (later) admin label overrides.
  titleOverride?: string;
  visible: boolean;
  items: LayoutItem[];
};

export type ColumnWidth = { lg: number; md: number; sm: number };

export type LayoutItem = FieldItem | RowBreakItem;

export type FieldItem = {
  kind: "field";
  id: FieldId;
  visible: boolean;
  // Only meaningful for fields that can be required (nationalId, gender,
  // birthDate today). Harmless noise on fields that ignore it.
  required: boolean;
  columnWidth: ColumnWidth;
  // `bare` = the field renders its own grid Column(s) internally (today:
  // addressHierarchy's N dropdowns). The renderer skips its outer <Column>
  // wrapper for these so we don't end up with a Carbon-malformed Column-in-
  // Column.
  bare?: boolean;
};

// A row-break that belongs to a conditional block is hidden with its fields, so
// the spacing stays what the block had when it was written inline.
export type RowBreakItem = { kind: "rowBreak"; visible: boolean };

// Keep this union closed. A field that is not in the union cannot appear in
// a layout; the registry must map every member to a component.
export type FieldId =
  // Identity
  | "photo"
  | "subjectNumber"
  | "nationalId"
  | "lastName"
  | "firstName"
  | "aka"
  | "primaryPhone"
  | "email"
  | "gender"
  | "birthDate"
  | "ageYears"
  | "ageMonths"
  | "ageDays"
  // Emergency contact
  | "ecLastName"
  | "ecFirstName"
  | "ecEmail"
  | "ecPhone"
  // Additional info — legacy address block (shown when
  // USE_NEW_ADDRESS_HIERARCHY = "false")
  | "addrCity"
  | "addrStreet"
  | "addrCamp"
  | "healthRegion"
  | "healthDistrict"
  // Additional info — new address hierarchy (shown when
  // USE_NEW_ADDRESS_HIERARCHY = "true"). Both items internally render dynamic
  // sub-controls driven by distro CSV metadata; the layout treats each as a
  // single atom.
  | "addressSearch"
  | "addressHierarchy"
  // Additional info — rest
  | "gpsLatitude"
  | "gpsLongitude"
  | "education"
  | "maritalStatus"
  | "nationality"
  | "otherNationality"
  | "occupation"
  | "targetDiseaseProgramme"
  | "customNotes"
  // Identification documents section — single composite item.
  | "identificationDocuments";
