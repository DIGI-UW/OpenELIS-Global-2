/**
 * The patient's agreement to messages from the lab, per test of an order
 * (OGC-1506 FR-F1). A choice is { testId, sms, email }; the server keeps one
 * per test, ticked or not, and records every tick and untick.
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
  };
};

/** The choices with one box of one test set. */
export const withChoice = (choices = [], testId, channel, checked) => {
  const others = (choices || []).filter(
    (choice) => String(choice?.testId) !== String(testId),
  );
  return [...others, { ...choiceFor(choices, testId), [channel]: checked }];
};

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
 * Whether the patient on the form has a phone number or an email, counting
 * the mobile or work number on file (`otherPhone` from the patient details)
 * that the sender texts when the primary phone is blank.
 */
export const patientHasContact = (patientProperties = {}) =>
  Boolean(
    String(patientProperties?.primaryPhone ?? "").trim() ||
    String(patientProperties?.email ?? "").trim() ||
    patientProperties?.otherPhone === true,
  );
