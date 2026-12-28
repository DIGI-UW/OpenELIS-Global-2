import React from "react";
import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1821: an operation inserted or removed above a test operation left the
 * operation below with the place-keyed test list and search box of the row
 * that had been there, so it showed the other row's test and offered another
 * sample type's tests.
 */

const GLUCOSE = "7";
const CREATININE = "10";
const AMYLASE = "12";

const rule = () => ({
  id: 1,
  name: "Two operands",
  sampleId: 1,
  testId: GLUCOSE,
  result: "",
  note: "",
  toggled: true,
  active: false,
  operations: [
    { id: 1, order: 0, type: "TEST_RESULT", value: GLUCOSE, sampleId: "1" },
    { id: 2, order: 1, type: "TEST_RESULT", value: CREATININE, sampleId: "2" },
    { id: 3, order: 2, type: "MATH_FUNCTION", value: "+", sampleId: null },
  ],
});

const testsOfSample = {
  1: [{ id: GLUCOSE, value: "Glucose", resultType: "N", components: [] }],
  2: [{ id: CREATININE, value: "Creatinine", resultType: "N", components: [] }],
  3: [{ id: AMYLASE, value: "Amylase", resultType: "N", components: [] }],
};

const held = vi.hoisted(() => ({
  on: false,
  answers: [] as (() => void)[],
  map: false,
  mapAnswer: null as (() => void) | null,
}));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (
    await vi.importActual<typeof import("../../../utils/Utils")>(
      "../../../utils/Utils",
    )
  ).resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url === "/rest/test-calculations") return callback([rule()]);
    if (url === "/rest/math-functions")
      return callback([{ id: "+", value: "Plus" }]);
    if (url === "/rest/displayList/SAMPLE_TYPE_ACTIVE")
      return callback([
        { id: "1", value: "Blood" },
        { id: "2", value: "Urine" },
        { id: "3", value: "Serum" },
      ]);
    if (url.startsWith("/rest/test-display-beans-map")) {
      const asked = decodeURIComponent(url.split("=")[1]).split(",");
      const answer = () =>
        callback(
          Object.fromEntries(asked.map((t) => [t, testsOfSample[t] || []])),
        );
      if (held.map) {
        held.mapAnswer = answer;
        return;
      }
      return answer();
    }
    if (url.startsWith("/rest/test-display-beans?sampleType=")) {
      const answer = () => callback(testsOfSample[url.split("=")[1]] || []);
      if (held.on) {
        held.answers.push(answer);
        return;
      }
      return answer();
    }
    callback([]);
  }),
  postToOpenElisServerFullResponse: vi.fn(),
}));

vi.mock("../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: () => {},
    addNotification: () => {},
  }),
}));

vi.mock("../../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { success: "success", error: "error" },
}));

vi.mock("../../../common/PageBreadCrumb", () => ({
  default: () => null,
}));

/**
 * Keeps the value it was first drawn with, as the real search box keeps the
 * text typed into it, so a box handed to another row shows it.
 */
vi.mock("../../../common/AutoComplete", async () => {
  const { useState } = await import("react");
  return {
    default: ({ id, suggestions, value, required }) => {
      const [firstValue] = useState(value);
      return (
        <input
          data-testid="autocomplete-mock"
          id={id}
          data-suggestions={(suggestions || []).map((s) => s.value).join(",")}
          data-first-value={firstValue ?? ""}
          data-value={value ?? ""}
          data-required={required ? "true" : "false"}
          readOnly
        />
      );
    },
  };
});

import CalculatedValue from "../CalculatedValueForm";

const renderForm = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <CalculatedValue />
    </IntlProvider>,
  );

const operand = (container: HTMLElement, place: number) =>
  container.querySelector(`[id="0_${place}_testresult"]`);

const operandSample = (container: HTMLElement, place: number) =>
  container.querySelector(`[id="0_${place}_sample"]`) as HTMLElement;

const finalResult = (container: HTMLElement) =>
  container.querySelector('[id="0_finalresult"]');

const finalSample = (container: HTMLElement) =>
  container.querySelector('[id="0_sample"]') as HTMLElement;

describe("A calculation's operations keep their own tests as rows move (OGC-1821)", () => {
  afterEach(() => {
    cleanup();
    held.on = false;
    held.answers = [];
    held.map = false;
    held.mapAnswer = null;
  });

  test("keeps the operation below its own tests and search box when one above is removed", async () => {
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    expect(operand(container, 1)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );

    await user.click(
      screen.getAllByRole("button", {
        name: messages["label.button.remove"],
      })[0],
    );

    expect(operand(container, 1)).toBeNull();
    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );
    expect(operand(container, 0)).toHaveAttribute(
      "data-first-value",
      CREATININE,
    );
  });

  test("keeps the operations below an inserted one with their own tests and search boxes", async () => {
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");

    await user.selectOptions(
      container.querySelector('[id="0_0_addoperation"]') as HTMLElement,
      "TEST_RESULT",
    );

    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Glucose",
    );
    expect(operand(container, 1)).toHaveAttribute("data-suggestions", "");
    expect(operand(container, 1)).toHaveAttribute("data-first-value", "");
    expect(operand(container, 2)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );
    expect(operand(container, 2)).toHaveAttribute(
      "data-first-value",
      CREATININE,
    );
  });

  test("gives an operation the tests of its new sample type when one above is removed before they come", async () => {
    held.on = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    await user.selectOptions(operandSample(container, 1), "1");
    await user.click(
      screen.getAllByRole("button", {
        name: messages["label.button.remove"],
      })[0],
    );

    act(() => held.answers[0]());

    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Glucose",
    );
  });

  test("keeps the tests of an operation's last sample type when an earlier answer comes after", async () => {
    held.on = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    await user.selectOptions(operandSample(container, 0), "2");
    await user.selectOptions(operandSample(container, 0), "1");
    const [urineAnswer, bloodAnswer] = held.answers;

    act(() => bloodAnswer());
    act(() => urineAnswer());

    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Glucose",
    );
  });

  test("takes an operation's test off it when its sample type changes", async () => {
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    const glucoseShown = () =>
      (container.textContent?.match(/'Glucose'/g) || []).length;
    expect(glucoseShown()).toBe(2);

    await user.selectOptions(operandSample(container, 0), "2");

    expect(operand(container, 0)).toHaveAttribute("data-value", "");
    expect(operand(container, 0)).toHaveAttribute("data-first-value", "");
    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );
    expect(glucoseShown()).toBe(1);
    expect(container.textContent).not.toContain("undefined");
  });

  test("takes the final result's test off it when the calculation's sample type changes", async () => {
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    const finalResult = () => container.querySelector('[id="0_finalresult"]');
    expect(finalResult()).toHaveAttribute("data-value", GLUCOSE);
    const boxBefore = finalResult();

    await user.selectOptions(
      container.querySelector('[id="0_sample"]') as HTMLElement,
      "2",
    );

    expect(finalResult()).toHaveAttribute("data-value", "");
    expect(finalResult()).toHaveAttribute("data-first-value", "");
    expect(finalResult()).toHaveAttribute("data-suggestions", "Creatinine");
    expect(finalResult()).not.toBe(boxBefore);
    expect(container.textContent).not.toContain("undefined");
  });

  test("offers none of an operation's or the final result's old tests while the new sample type's load", async () => {
    held.on = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Glucose",
    );
    expect(finalResult(container)).toHaveAttribute(
      "data-suggestions",
      "Glucose",
    );

    await user.selectOptions(operandSample(container, 0), "2");
    await user.selectOptions(finalSample(container), "2");

    expect(operand(container, 0)).toHaveAttribute("data-suggestions", "");
    expect(finalResult(container)).toHaveAttribute("data-suggestions", "");

    act(() => held.answers.forEach((answer) => answer()));

    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );
    expect(finalResult(container)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );
  });

  test("keeps the final result's tests of the calculation's last sample type when an earlier answer comes after", async () => {
    held.on = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    await user.selectOptions(finalSample(container), "2");
    await user.selectOptions(finalSample(container), "1");
    const [urineAnswer, bloodAnswer] = held.answers;

    act(() => bloodAnswer());
    act(() => urineAnswer());

    expect(finalResult(container)).toHaveAttribute(
      "data-suggestions",
      "Glucose",
    );
  });

  test("keeps the tests of a sample type picked before the saved rules' tests come", async () => {
    held.map = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");
    await user.selectOptions(operandSample(container, 0), "3");
    await user.selectOptions(finalSample(container), "3");
    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Amylase",
    );

    act(() => held.mapAnswer?.());

    expect(operand(container, 0)).toHaveAttribute(
      "data-suggestions",
      "Amylase",
    );
    expect(finalResult(container)).toHaveAttribute(
      "data-suggestions",
      "Amylase",
    );
    expect(operand(container, 1)).toHaveAttribute(
      "data-suggestions",
      "Creatinine",
    );
  });

  test("asks for the final result's test, as for an operation's", async () => {
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");

    expect(finalResult(container)).toHaveAttribute("data-required", "true");
  });

  test("asks for each operation's test, which the server refuses without", async () => {
    const { container } = renderForm();
    await screen.findByDisplayValue("Two operands");

    expect(operand(container, 0)).toHaveAttribute("data-required", "true");
    expect(operand(container, 1)).toHaveAttribute("data-required", "true");
  });
});
