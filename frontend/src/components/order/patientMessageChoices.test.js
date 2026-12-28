import { describe, expect, it } from "vitest";
import {
  anyTicked,
  asksPatientMessages,
  choicesForSave,
  distinctTests,
  patientHasContact,
  testsOfModifiedOrder,
  testsOfSamples,
  withChoice,
} from "./patientMessageChoices";

describe("the order's tests for its patient messages", () => {
  it("lists each test once, whatever the number of samples asking for it", () => {
    expect(
      testsOfSamples([
        {
          tests: [
            { id: "5", name: "Amylase" },
            { id: 6, name: "Urea" },
          ],
        },
        { tests: [{ id: "5", name: "Amylase" }] },
        {},
      ]),
    ).toEqual([
      { id: "5", name: "Amylase" },
      { id: "6", name: "Urea" },
    ]);
  });

  it("keeps Modify Order's tests that stay or are added, not those canceled", () => {
    expect(
      testsOfModifiedOrder(
        {
          existingTests: [
            { testId: "1", testName: "GPT", canceled: false },
            { testId: "2", testName: "Glucose", canceled: true },
          ],
          possibleTests: [
            { testId: "3", testName: "Urea", add: true },
            { testId: "4", testName: "Sodium", add: false },
          ],
        },
        [{ tests: [{ id: "5", name: "Amylase" }] }],
      ),
    ).toEqual([
      { id: "1", name: "GPT" },
      { id: "3", name: "Urea" },
      { id: "5", name: "Amylase" },
    ]);
  });

  it("keeps the tests of an order not yet collected (OGC-1506 FR-F1)", () => {
    expect(
      testsOfModifiedOrder(
        {
          existingTests: [],
          testsAwaitingCollection: [
            { id: "7", value: "Creatinine" },
            { id: "5", value: "Amylase" },
          ],
        },
        [{ tests: [{ id: "5", name: "Amylase" }] }],
      ),
    ).toEqual([
      { id: "7", name: "Creatinine" },
      { id: "5", name: "Amylase" },
    ]);
  });

  it("ignores entries without a test id", () => {
    expect(distinctTests([{ name: "nothing" }, null])).toEqual([]);
  });
});

describe("the patient's choices", () => {
  const tests = [
    { id: "5", name: "Amylase" },
    { id: "6", name: "Urea" },
  ];

  it("sets one box of one test and keeps the rest", () => {
    const ticked = withChoice(
      [{ testId: "6", sms: false, email: true }],
      "5",
      "sms",
      true,
    );
    expect(choicesForSave(tests, ticked)).toEqual([
      { testId: "5", sms: true, email: false },
      { testId: "6", sms: false, email: true },
    ]);
    const unticked = withChoice(ticked, "5", "sms", false);
    expect(choicesForSave(tests, unticked)[0]).toEqual({
      testId: "5",
      sms: false,
      email: false,
    });
  });

  it("saves every test shown, so a test the patient agreed to nothing for is recorded", () => {
    expect(choicesForSave(tests, [])).toEqual([
      { testId: "5", sms: false, email: false },
      { testId: "6", sms: false, email: false },
    ]);
    expect(anyTicked(tests, [])).toBe(false);
    expect(anyTicked(tests, [{ testId: 6, email: true }])).toBe(true);
  });

  it("drops a stored choice for a test no longer on the order", () => {
    expect(
      choicesForSave([tests[0]], [{ testId: "9", sms: true, email: true }]),
    ).toEqual([{ testId: "5", sms: false, email: false }]);
  });
});

describe("whether an order asks about patient messages", () => {
  const withPatient = { patientProperties: { lastName: "Kila" } };

  it("asks for a clinical order with a patient", () => {
    expect(asksPatientMessages(withPatient, "clinical")).toBe(true);
    expect(
      asksPatientMessages(
        { patientProperties: { nationalId: "N-1" } },
        "clinical",
      ),
    ).toBe(true);
  });

  it("does not ask without a patient, for a proficiency sample or outside the clinical lane", () => {
    expect(asksPatientMessages({ patientProperties: {} }, "clinical")).toBe(
      false,
    );
    expect(
      asksPatientMessages(
        { ...withPatient, sampleOrderItems: { noPatientOverride: true } },
        "clinical",
      ),
    ).toBe(false);
    expect(
      asksPatientMessages(
        { ...withPatient, sampleOrderItems: { isEQASample: true } },
        "clinical",
      ),
    ).toBe(false);
    expect(asksPatientMessages(withPatient, "environmental")).toBe(false);
  });

  it("knows whether the patient on the form can be reached", () => {
    expect(patientHasContact({ primaryPhone: " 0700 000 001 " })).toBe(true);
    expect(patientHasContact({ email: "mary@example.org" })).toBe(true);
    expect(patientHasContact({ primaryPhone: " ", email: "" })).toBe(false);
    expect(patientHasContact(undefined)).toBe(false);
  });

  it("counts the mobile or work number the sender falls back to", () => {
    expect(patientHasContact({ primaryPhone: "", otherPhone: true })).toBe(
      true,
    );
    expect(patientHasContact({ primaryPhone: "", otherPhone: false })).toBe(
      false,
    );
  });
});
