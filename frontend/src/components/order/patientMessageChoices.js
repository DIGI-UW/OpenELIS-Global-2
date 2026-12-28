/**
 * The patient's agreement to messages from the lab, per test of an order
 * (OGC-1506 FR-F1). A choice is { testId, sms, email, includeResult }; the
 * server keeps one per test, ticked or not, and records every tick and untick.
 * "Include the result" (FR-F3) rides on a ticked box, for a test whose Patient
 * messages setting (FR-F4) is not NOTICE_ONLY.
 */

const idOf = (test) => String(test?.id ?? test?.testId ?? "");

/** Each test once, in the order it first appears, as { id, name }. */
export const distinctTests = (tests = []) => {
  const seen = new Set();
  const distinct = [];
  tests.forEach((test) => {
    const id = idOf(test);
    if (id && !seen.has(id)) {
      seen.add(id);
      distinct.push({ id, name: test?.name ?? test?.testName ?? "" });
    }
  });
  return distinct;
};

/** The tests requested on the samples of a V4 order. */
export const testsOfSamples = (samples = []) =>
  distinctTests(samples.flatMap((sample) => sample?.tests || []));

/**
 * The tests Modify Order keeps or adds: those already on the order and not
 * being canceled, those requested at Enter Order and not yet collected, those
 * added to an existing sample, and those of the new samples.
 */
export const testsOfModifiedOrder = (orderFormValues = {}, samples = []) =>
  distinctTests([
    ...(orderFormValues.existingTests || [])
      .filter((test) => !test.canceled)
      .map((test) => ({ id: test.testId, name: test.testName })),
    ...(orderFormValues.testsAwaitingCollection || []).map((test) => ({
      id: test.id,
      name: test.value,
    })),
    ...(orderFormValues.possibleTests || [])
      .filter((test) => test.add)
      .map((test) => ({ id: test.testId, name: test.testName })),
    ...samples.flatMap((sample) => sample?.tests || []),
  ]);

/** The stored or ticked choice for a test; unticked when there is none. */
export const choiceFor = (choices = [], testId) => {
  const found = (choices || []).find(
    (choice) => String(choice?.testId) === String(testId),
  );
  return {
    testId: String(testId),
    sms: Boolean(found?.sms),
    email: Boolean(found?.email),
    includeResult: Boolean(found?.includeResult),
  };
};

/** Whether the user or a save already answered for this test. */
export const hasChoice = (choices = [], testId) =>
  (choices || []).some((choice) => String(choice?.testId) === String(testId));

/**
 * The choices with one box of one test set: "sms", "email" or
 * "includeResult". Unticking a test's last box unticks "Include the result",
 * which has no message left to ride on.
 */
export const withChoice = (choices = [], testId, box, checked) => {
  const others = (choices || []).filter(
    (choice) => String(choice?.testId) !== String(testId),
  );
  const changed = { ...choiceFor(choices, testId), [box]: checked };
  if (!changed.sms && !changed.email) {
    changed.includeResult = false;
  }
  return [...others, changed];
};

/**
 * Whether a choice sends the patient the test's result: "Include the result"
 * beside a ticked box, for a test the lab does not keep to a ready notice.
 */
export const includesResult = (choice, setting) =>
  Boolean(choice?.includeResult) &&
  Boolean(choice?.sms || choice?.email) &&
  setting !== "NOTICE_ONLY";

/**
 * The choices with the starting state of each test not answered yet: a test
 * whose setting is BY_DEFAULT starts with the SMS box and "Include the
 * result" ticked when the patient has a phone number. The same array comes
 * back when nothing starts ticked.
 *
 * @param {Object<string, string>} settings each test's setting by test id
 */
export const withDefaults = (
  choices = [],
  tests = [],
  settings = {},
  hasPhone,
) => {
  if (!hasPhone) {
    return choices;
  }
  const started = tests
    .filter(
      (test) =>
        settings?.[test.id] === "BY_DEFAULT" && !hasChoice(choices, test.id),
    )
    .map((test) => ({
      testId: String(test.id),
      sms: true,
      email: false,
      includeResult: true,
    }));
  return started.length === 0 ? choices : [...(choices || []), ...started];
};

/** How many of the order's tests send the patient their result. */
export const resultCount = (tests = [], choices = [], settings = {}) =>
  tests.filter((test) =>
    includesResult(choiceFor(choices, test.id), settings?.[test.id]),
  ).length;

/**
 * Whether the patient still gets a ready notice: a test is ticked that does
 * not send its own result.
 */
export const needsReadyNotice = (tests = [], choices = [], settings = {}) =>
  tests.some((test) => {
    const choice = choiceFor(choices, test.id);
    return (
      (choice.sms || choice.email) &&
      !includesResult(choice, settings?.[test.id])
    );
  });

/**
 * What a save sends: one choice for every test shown, so a test the patient
 * agreed to nothing for is recorded too.
 */
export const choicesForSave = (tests = [], choices = []) =>
  tests.map((test) => choiceFor(choices, test.id));

export const anyTicked = (tests = [], choices = []) =>
  tests.some((test) => {
    const choice = choiceFor(choices, test.id);
    return choice.sms || choice.email;
  });

/**
 * Whether a V4 order asks about patient messages: a clinical order with a
 * patient, neither a proficiency sample nor an order taken without a patient.
 */
export const asksPatientMessages = (orderData, workflowType) =>
  workflowType === "clinical" &&
  !orderData?.sampleOrderItems?.isEQASample &&
  !orderData?.sampleOrderItems?.noPatientOverride &&
  Boolean(
    orderData?.patientProperties?.lastName ||
    orderData?.patientProperties?.nationalId,
  );

/**
 * Whether the patient on the form has a phone number a text can go to: the
 * primary phone, or the mobile or work number on file (`otherPhone` from the
 * patient details) that the sender texts when the primary phone is blank.
 */
export const patientHasPhone = (patientProperties = {}) =>
  Boolean(
    String(patientProperties?.primaryPhone ?? "").trim() ||
    patientProperties?.otherPhone === true,
  );

/**
 * Whether the patient on the form has a phone number or an email, counting
 * the mobile or work number on file (`otherPhone`).
 */
export const patientHasContact = (patientProperties = {}) =>
  Boolean(
    String(patientProperties?.primaryPhone ?? "").trim() ||
    String(patientProperties?.email ?? "").trim() ||
    patientProperties?.otherPhone === true,
  );
