/**
 * The label a message uses for a field, by its form, error, history or import
 * key. History entries use the record's field names (`categoryId`,
 * `referral.approvalStatus`), import previews use the file's column names
 * (`category`, `approvalStatus`); both read as the form's labels.
 */
export const FIELD_LABEL = {
  name: "label.locations.column.name",
  shortName: "label.locations.field.shortName",
  code: "label.locations.column.code",
  types: "label.locations.field.types",
  typeIds: "label.locations.field.types",
  categoryId: "label.locations.field.category",
  category: "label.locations.field.category",
  ownershipId: "label.locations.field.ownership",
  ownership: "label.locations.field.ownership",
  description: "label.locations.field.description",
  identifiers: "label.locations.section.identifiers",
  location: "label.locations.field.location",
  parent: "label.locations.field.location",
  organization: "label.locations.field.organization",
  supervisingFacility: "label.locations.field.supervisingFacility",
  streetAddress: "label.locations.field.streetAddress",
  city: "label.locations.field.city",
  state: "label.locations.field.state",
  zipCode: "label.locations.field.zipCode",
  gpsLatitude: "label.locations.field.gpsLatitude",
  gpsLongitude: "label.locations.field.gpsLongitude",
  contactName: "label.locations.field.contactName",
  phone: "label.locations.field.phone",
  fax: "label.locations.field.phone",
  email: "label.locations.field.email",
  reportEmails: "admin.locations.delivery.emails",
  reportEmail: "admin.locations.delivery.emails",
  reportPhone: "admin.locations.delivery.number",
  internetAddress: "label.locations.field.website",
  serviceType: "label.locations.field.serviceType",
  siteType: "label.locations.field.siteType",
  subtype: "label.locations.field.subtype",
  environmentalZone: "label.locations.field.zone",
  active: "label.locations.column.active",
  referral: "label.locations.referral.approval",
  "referral.approvalStatus": "label.locations.referral.approval",
  approvalStatus: "label.locations.referral.approval",
  "referral.accreditationBody": "label.locations.referral.accreditationBody",
  accreditationBody: "label.locations.referral.accreditationBody",
  "referral.accreditationNumber":
    "label.locations.referral.accreditationNumber",
  accreditationNumber: "label.locations.referral.accreditationNumber",
  "referral.accreditationExpiry":
    "label.locations.referral.accreditationExpiry",
  accreditationExpiry: "label.locations.referral.accreditationExpiry",
  "referral.lastReviewDate": "label.locations.referral.lastReview",
  lastReviewDate: "label.locations.referral.lastReview",
  "referral.nextReviewDue": "label.locations.referral.nextReview",
  nextReviewDue: "label.locations.referral.nextReview",
  "referral.reviewNotes": "label.locations.referral.notes",
  "referral.fhirId": "label.locations.referral.fhirId",
  fhirId: "label.locations.referral.fhirId",
  site: "label.locations.section.site",
  registry: "label.locations.section.identity",
};

const IDENTIFIER_PREFIX = "identifier:";

/** The history fields that store a list entry's id, and the list naming it. */
const LISTED_FIELD = {
  categoryId: "categories",
  ownershipId: "ownerships",
  serviceType: "serviceTypes",
  "referral.approvalStatus": "referralStatuses",
};

/**
 * A changed field's name in the reader's language: an identifier change
 * (`identifier:<label>`) is named by its own label, a field without a label
 * as sent.
 */
export const fieldLabel = (intl, field) => {
  if (field && field.startsWith(IDENTIFIER_PREFIX)) {
    return field.slice(IDENTIFIER_PREFIX.length);
  }
  return FIELD_LABEL[field]
    ? intl.formatMessage({ id: FIELD_LABEL[field] })
    : field;
};

/**
 * A changed field's value as the form shows it: a category, ownership,
 * service type or approval status by its name from the page's lists, the
 * active flag as Yes or No, and no value as "(empty)".
 */
export const fieldValue = (intl, field, value, lists) => {
  if (value === null || value === undefined || value === "") {
    return intl.formatMessage({ id: "label.locations.empty" });
  }
  if (field === "active" && (value === "Y" || value === "N")) {
    return intl.formatMessage({ id: value === "Y" ? "label.yes" : "label.no" });
  }
  const entries = LISTED_FIELD[field] && lists && lists[LISTED_FIELD[field]];
  const entry = (entries || []).find(
    (item) => String(item.id) === String(value),
  );
  return entry ? entry.label : value;
};
