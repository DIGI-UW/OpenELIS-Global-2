const STORAGE_KEY = "openelis.order.rememberedRequester";

const SITE_FIELDS = [
  "referringSiteId",
  "referringSiteName",
  "referringSiteDepartment",
];

const PROVIDER_FIELDS = [
  "providerPersonId",
  "providerId",
  "providerFirstName",
  "providerLastName",
  "providerWorkPhone",
  "providerFax",
  "providerEmail",
];

const REQUESTOR_FIELDS = [
  "requestorPersonId",
  "requestorFirstName",
  "requestorLastName",
  "requestorPhone",
  "requestorFax",
  "requestorEmail",
  "requestorDepartment",
];

/**
 * The site and requester fields a workflow's form shows: the requester is the
 * Requestor contact on an environmental or vector order and the Provider on
 * any other.
 */
const fieldsShownIn = (workflowType) => [
  ...SITE_FIELDS,
  ...(workflowType === "environmental" || workflowType === "vector"
    ? REQUESTOR_FIELDS
    : PROVIDER_FIELDS),
];

const readStored = () => {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    return stored ? JSON.parse(stored) : null;
  } catch {
    return null;
  }
};

const pick = (source, fields) =>
  fields.reduce((carried, field) => {
    if (source?.[field]) {
      carried[field] = source[field];
    }
    return carried;
  }, {});

/**
 * The site and requester a user asked to carry over to their next order, as
 * the given workflow's form shows them.
 *
 * A clinic entering a day's work from one referring site re-typed it on every
 * order; the legacy screen had a "remember site & requester" tick for exactly
 * this. Kept per browser rather than on the order, because it is a data-entry
 * convenience and not a property of any one order. A requester the form does
 * not show is left out: the order would save it without the user seeing it.
 *
 * @param {string} workflowType the workflow of the new order
 * @returns {object|null} the remembered fields, or null when there are none
 */
export const readRememberedRequester = (workflowType) => {
  const remembered = pick(readStored(), fieldsShownIn(workflowType));
  return Object.keys(remembered).length === 0 ? null : remembered;
};

/**
 * Whether an order already names a site or a requester its workflow's form
 * shows. The remembered values go only onto an order that names neither, so
 * they never replace a requester the order carries, saved or typed.
 *
 * @param {object} sampleOrderItems the order's site and requester fields
 * @param {string} workflowType the workflow of that order
 * @returns {boolean} true when any of those fields holds a value
 */
export const holdsRequester = (sampleOrderItems, workflowType) =>
  Object.keys(pick(sampleOrderItems, fieldsShownIn(workflowType))).length > 0;

/**
 * Stores the site and requester of an order for the next one. The requester
 * of the other kind of workflow, remembered from an order there, is kept.
 *
 * @param {object} sampleOrderItems the order's site and requester fields
 * @param {string} workflowType the workflow of that order
 */
export const rememberRequester = (sampleOrderItems = {}, workflowType) => {
  const shown = fieldsShownIn(workflowType);
  const otherWorkflow = pick(
    readStored(),
    [...PROVIDER_FIELDS, ...REQUESTOR_FIELDS].filter(
      (field) => !shown.includes(field),
    ),
  );
  const remembered = {
    ...otherWorkflow,
    ...pick(sampleOrderItems, shown),
  };
  try {
    if (Object.keys(remembered).length === 0) {
      window.localStorage.removeItem(STORAGE_KEY);
    } else {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(remembered));
    }
  } catch {
    // A browser that refuses storage simply does not remember.
  }
};

export const forgetRequester = () => {
  try {
    window.localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Nothing to do — the value was never stored.
  }
};
