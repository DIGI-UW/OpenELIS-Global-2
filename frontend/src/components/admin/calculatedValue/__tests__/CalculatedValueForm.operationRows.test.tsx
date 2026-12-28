import React from "react";
import { render, screen } from "@testing-library/react";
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
};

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
      ]);
    if (url.startsWith("/rest/test-display-beans-map"))
      return callback(testsOfSample);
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
    default: ({ id, suggestions, value }) => {
      const [firstValue] = useState(value);
      return (
        <input
          data-testid="autocomplete-mock"
          id={id}
          data-suggestions={(suggestions || []).map((s) => s.value).join(",")}
          data-first-value={firstValue ?? ""}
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

describe("A calculation's operations keep their own tests as rows move (OGC-1821)", () => {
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
});
