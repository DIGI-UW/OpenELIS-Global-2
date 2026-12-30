import { createSampleOrderFormValues } from "../formModel/innitialValues/OrderEntryFormValues";

export const buildLoadedOrderData = (response, prior = {}) => {
  const defaults = createSampleOrderFormValues();
  return {
    ...defaults,
    sampleTypes: prior.sampleTypes,
    testSectionList: prior.testSectionList,
    rejectReasonList: prior.rejectReasonList,
    referralOrganizations: prior.referralOrganizations,
    referralReasons: prior.referralReasons,
    ...(response.orderData || {}),
    patientProperties: {
      ...defaults.patientProperties,
      ...(response.patientProperties || {}),
      ...(response.orderData?.patientProperties || {}),
      patientUpdateStatus:
        response.patientProperties?.patientUpdateStatus || "NO_ACTION",
    },
    sampleOrderItems: {
      ...defaults.sampleOrderItems,
      ...(response.sampleOrderItems || {}),
      environmentalFields: {
        ...(prior.sampleOrderItems?.environmentalFields || {}),
        ...(response.sampleOrderItems?.environmentalFields || {}),
      },
      labNo: response.labNumber,
    },
  };
};

const sameName = (typed, stored) =>
  (typed || "").trim() === (stored || "").trim();

/**
 * The order's requester fields, now naming the provider a save stored
 * (OGC-1239).
 *
 * A provider typed in by hand has no id until a save creates it. The order
 * kept only the typed name, so every later save of the order (Prepare
 * Samples, Sample Check, Save and exit) asked the server for a new provider,
 * and the order ended up pointing at a copy made by its last save. The reload
 * after a save names the provider the order holds; it is adopted only when the
 * order has none yet and it carries the name that was typed, so a provider
 * picked from the list, the unknown provider of an order without one, and a
 * name changed since the save all stay as they are. Returns the same object
 * when nothing changes.
 */
export const withSavedProvider = (sampleOrderItems = {}, stored = {}) => {
  const typedSomeone =
    (sampleOrderItems.providerFirstName || "").trim() ||
    (sampleOrderItems.providerLastName || "").trim();
  if (
    sampleOrderItems.providerPersonId ||
    !stored?.providerPersonId ||
    !typedSomeone ||
    !sameName(sampleOrderItems.providerFirstName, stored.providerFirstName) ||
    !sameName(sampleOrderItems.providerLastName, stored.providerLastName)
  ) {
    return sampleOrderItems;
  }
  return {
    ...sampleOrderItems,
    providerPersonId: String(stored.providerPersonId),
  };
};

/**
 * The order's referring site fields, now naming the site a save created
 * (OGC-1506 FR-B8).
 *
 * A site added with "+ Add new organization" has no id until a save creates
 * it. The order kept only the typed name, so going back to the step showed
 * the site as new again, an address edited for the order could not be told
 * apart from the site's own, and every later save sent the site by name. The
 * reload after a save names the site the order holds; it is adopted only when
 * the order has no site id yet and the stored site carries the name that was
 * typed. Returns the same object when nothing changes.
 */
export const withSavedSite = (sampleOrderItems = {}, stored = {}) => {
  const typedName = sampleOrderItems.newRequesterName;
  if (
    sampleOrderItems.referringSiteId ||
    !(typedName || "").trim() ||
    !stored?.referringSiteId ||
    !sameName(typedName, stored.referringSiteName)
  ) {
    return sampleOrderItems;
  }
  return {
    ...sampleOrderItems,
    referringSiteId: String(stored.referringSiteId),
    referringSiteName: stored.referringSiteName,
    newRequesterName: "",
  };
};

export const buildSubmissionSampleOrderItems = (sampleOrderItems = {}) => {
  const serializableItems = { ...sampleOrderItems };
  [
    "questionnaire",
    "vlProgramFields",
    "paymentStatus",
    "program",
    "programCode",
    "domain",
  ].forEach((field) => delete serializableItems[field]);

  return {
    ...serializableItems,
    priorityList: [],
    programList: [],
    referringSiteList: [],
    providersList: [],
    paymentOptions: [],
    testLocationCodeList: [],
    otherTestLocationCodeId: "",
  };
};
