import { normalizeDateForState } from "./dateUtils";

/**
 * An electronic order (an order a referring system sent, listed under Incoming
 * Orders) opened in the order flow. The link names it with ?externalOrder=, or
 * ?ID= as the retired Add Order screen did, and may carry the lab number the
 * user scanned or generated on Incoming Orders as ?labNo=.
 */
export const externalOrderParams = (search) => {
  const params = new URLSearchParams(search || "");
  return {
    externalOrderId: (params.get("externalOrder") || params.get("ID") || "")
      .toString()
      .trim(),
    labNo: (params.get("labNo") || "").toString().trim(),
  };
};

/**
 * Where an electronic order is entered: the Enter step of its lane (clinical
 * until the order is read), with the lab number chosen for it, if any.
 */
export const externalOrderEntryPath = (
  externalOrderId,
  labNo = "",
  lane = "clinical",
) => {
  const params = new URLSearchParams({ externalOrder: externalOrderId || "" });
  if (labNo) {
    params.set("labNo", labNo);
  }
  return `/order/${lane}/enter?${params.toString()}`;
};

/**
 * Where an order already entered from an electronic order goes next: its
 * Prepare Samples step, where the order flow makes its samples.
 */
export const prepareSamplesPath = (labNumber, lane = "clinical") =>
  `/order/${lane}/collect?order=${encodeURIComponent(labNumber || "")}`;

/**
 * Where a link to the retired Add Order screen (/SamplePatientEntry) now
 * goes: the clinical Enter step, carrying the electronic order (?ID=) with its
 * lab number (?labNumber=), and an EQA receipt (?isEQA=true) with its cycle.
 * The rest of the old query string (attemptAutoSave among it) is dropped:
 * nothing in the order flow saves without the user.
 */
export const legacyOrderEntryPath = (search) => {
  const legacy = new URLSearchParams(search || "");
  const externalOrderId = (legacy.get("ID") || "").trim();
  if (externalOrderId) {
    return externalOrderEntryPath(
      externalOrderId,
      (legacy.get("labNumber") || "").trim(),
    );
  }
  if (legacy.get("isEQA") === "true") {
    const params = new URLSearchParams({ eqa: "true" });
    const cycleId = (legacy.get("cycleId") || "").trim();
    if (cycleId) {
      params.set("cycleId", cycleId);
    }
    return `/order/clinical/enter?${params.toString()}`;
  }
  return "/order/clinical/enter";
};

const asList = (value) => {
  if (value === undefined || value === null || value === "") {
    return [];
  }
  return Array.isArray(value) ? value : [value];
};

const asText = (value) =>
  value === undefined || value === null || typeof value === "object"
    ? ""
    : String(value).trim();

const asObject = (value) =>
  value && typeof value === "object" && !Array.isArray(value) ? value : {};

const LANES = { E: "environmental", V: "vector" };

/** The order lane of an electronic order's domain (E, V, anything else clinical). */
export const laneForDomain = (domain) => LANES[asText(domain)] || "clinical";

const toTest = (node) => ({ id: asText(node?.id), name: asText(node?.name) });

const toPanel = (node) => {
  const tests = asList(node?.panelTests?.test)
    .map(toTest)
    .filter((test) => test.id);
  return {
    id: asText(node?.id),
    name: asText(node?.name),
    testIds: tests.map((test) => test.id).join(","),
    tests,
  };
};

const toCollection = (node, dateLocale) => {
  const collection = asObject(node);
  return {
    collectionDate: normalizeDateForState(asText(collection.date), dateLocale),
    collectionTime: asText(collection.time),
  };
};

const toSample = (node, dateLocale) => {
  const panels = asList(node?.panels?.panel)
    .map(toPanel)
    .filter((panel) => panel.id);
  const tests = [];
  const addTest = (test) => {
    if (test.id && !tests.some((held) => held.id === test.id)) {
      tests.push({ id: test.id, name: test.name });
    }
  };
  panels.forEach((panel) => panel.tests.forEach(addTest));
  asList(node?.tests?.test).map(toTest).forEach(addTest);
  return {
    sampleTypeId: asText(node?.id),
    sampleTypeName: asText(node?.name),
    panels: panels.map(({ id, name, testIds }) => ({ id, name, testIds })),
    tests,
    ...toCollection(node?.collection, dateLocale),
  };
};

const toChoices = (node) =>
  asList(node?.crosssampletypes?.crosssampletype)
    .map((option) => ({
      sampleTypeId: asText(option?.id),
      sampleTypeName: asText(option?.name),
      testId: asText(option?.testid),
    }))
    .filter((option) => option.sampleTypeId);

/**
 * Reads the electronic order the LabOrderSearchProvider answers, as JSON, into
 * what the order flow holds. Single elements arrive as objects and empty ones
 * as "", so every list is read through asList.
 *
 * A test or panel the order names but whose sample type the lab cannot tell
 * from the message (the test runs on several sample types and no specimen type
 * matched) comes back under `awaitingSpecimen`, with the sample types to choose
 * from; it is never filed under a guessed type.
 *
 * The order's reasons come back as clinical findings (OGC-1686): the list entry
 * carrying a reason's code, or the reason as sent when the list holds none.
 */
export const parseExternalOrder = (response, dateLocale) => {
  const fieldmessage = asObject(response?.fieldmessage);
  const message = asText(fieldmessage.message);
  if (message !== "valid") {
    return { valid: false, message };
  }
  const order = asObject(asObject(fieldmessage.formfield).order);
  const requester = asObject(order.requester);
  const requestingOrg = asObject(order.requestingOrg);
  const location = asObject(order.location);
  const siteId = asText(requestingOrg.id) || asText(location.id);
  return {
    valid: true,
    lane: laneForDomain(order.domain),
    patientGuid: asText(asObject(order.patient).guid),
    requester: {
      providerId: asText(requester.id),
      providerPersonId: asText(requester.personId),
      firstName: asText(requester.firstName),
      lastName: asText(requester.lastName),
      phone: asText(requester.phone),
      email: asText(requester.email),
      fax: asText(requester.fax),
    },
    site: {
      id: siteId,
      name: asText(requestingOrg.id) ? asText(requestingOrg.name) : "",
    },
    alert: asText(order.user_alert),
    clinicalFindings: asList(order.clinicalFindings?.finding)
      .map((node) => ({
        dictionaryId: asText(node?.dictionaryId),
        code: asText(node?.code),
        system: asText(node?.system),
        display: asText(node?.display),
      }))
      .filter((finding) => finding.display),
    samples: asList(order.sampleTypes?.sampleType)
      .map((node) => toSample(node, dateLocale))
      .filter((sample) => sample.sampleTypeId),
    awaitingSpecimen: [
      ...asList(order.crosstests?.crosstest).map((node) => ({
        kind: "test",
        id: "",
        name: asText(node?.name),
        choices: toChoices(node),
      })),
      ...asList(order.crosspanels?.crosspanel).map((node) => ({
        kind: "panel",
        id: asText(node?.id),
        name: asText(node?.name),
        choices: toChoices(node),
      })),
    ].filter((item) => item.name && item.choices.length > 0),
  };
};

/** True when the requester carries anything the order form can show. */
export const hasRequester = (requester = {}) =>
  Boolean(
    requester.providerId ||
    requester.providerPersonId ||
    requester.firstName ||
    requester.lastName,
  );

/**
 * The order's requester fields for the requester the electronic order names.
 * A requester known to this lab is put on the order by its ids; one that is
 * not is entered by name and contact, as the user would type a new one.
 */
export const requesterOrderItems = (requester = {}) => ({
  providerId: requester.providerId || "",
  providerPersonId: requester.providerPersonId || "",
  providerFirstName: requester.firstName || "",
  providerLastName: requester.lastName || "",
  providerWorkPhone: requester.phone || "",
  providerEmail: requester.email || "",
  providerFax: requester.fax || "",
});

/**
 * Files an awaiting-specimen test or panel under the sample type the user
 * chose: on the sample of that type when the order already has one, otherwise
 * on the first blank sample, otherwise on a new sample. A panel brings its
 * tests on that sample type (`panelContents`), as choosing it in the test
 * picker does. Returns new samples.
 */
export const fileUnderSampleType = (
  samples,
  item,
  choice,
  newSample,
  panelContents = { testIds: "", tests: [] },
) => {
  const next = samples.map((sample) => ({
    ...sample,
    tests: [...(sample.tests || [])],
    panels: [...(sample.panels || [])],
  }));
  let index = next.findIndex(
    (sample) => String(sample.sampleTypeId) === String(choice.sampleTypeId),
  );
  if (index < 0) {
    index = next.findIndex((sample) => !sample.sampleTypeId);
  }
  if (index < 0) {
    next.push({ ...newSample(next.length), tests: [], panels: [] });
    index = next.length - 1;
  }
  const target = next[index];
  target.sampleTypeId = String(choice.sampleTypeId);
  target.sampleTypeName = choice.sampleTypeName;
  if (item.kind === "panel") {
    if (!target.panels.some((panel) => panel.id === item.id)) {
      target.panels.push({
        id: item.id,
        name: item.name,
        testIds: panelContents.testIds || "",
      });
    }
    (panelContents.tests || []).forEach((test) => {
      if (test.id && !target.tests.some((held) => held.id === test.id)) {
        target.tests.push({ id: test.id, name: test.name });
      }
    });
  } else if (
    choice.testId &&
    !target.tests.some((test) => test.id === choice.testId)
  ) {
    target.tests.push({ id: choice.testId, name: item.name });
  }
  return next;
};
