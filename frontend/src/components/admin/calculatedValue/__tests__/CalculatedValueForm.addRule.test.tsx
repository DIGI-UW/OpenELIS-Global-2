import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1798 (found in the walk): the saved rules load first and their tests
 * after. A rule added before the tests arrived was dropped when they did, so
 * a quick "Add Rule" lost the new rule.
 */

const { pending } = vi.hoisted(() => ({
  pending: { testsMap: null as null | (() => void) },
}));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (
    (await vi.importActual("../../../utils/Utils")) as {
      resolveApiErrorMessage: unknown;
    }
  ).resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url === "/rest/test-calculations") {
      callback([
        {
          id: 1,
          name: "Saved rule",
          sampleId: "1",
          testId: "1",
          result: null,
          note: "",
          toggled: true,
          active: false,
          operations: [
            {
              id: null,
              order: 0,
              type: "INTEGER",
              value: "1",
              sampleId: null,
            },
          ],
        },
      ]);
      return;
    }
    if (url === "/rest/math-functions") {
      callback([{ id: "+", value: "Plus" }]);
      return;
    }
    if (url === "/rest/displayList/SAMPLE_TYPE_ACTIVE") {
      callback([{ id: "1", value: "Serum" }]);
      return;
    }
    if (url.startsWith("/rest/test-display-beans-map")) {
      pending.testsMap = () => callback({ 1: [{ id: "1", value: "Glucose" }] });
      return;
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

vi.mock("../../../common/AutoComplete", () => ({
  default: () => <input data-testid="autocomplete-mock" />,
}));

import CalculatedValue from "../CalculatedValueForm";

describe("Calculated Values: Add Rule while the saved rules' tests load (OGC-1798)", () => {
  beforeEach(() => {
    pending.testsMap = null;
  });

  test("a rule added before the tests arrive is kept when they do", async () => {
    const user = userEvent.setup();
    const { container } = render(
      <IntlProvider locale="en" messages={messages}>
        <CalculatedValue />
      </IntlProvider>,
    );
    const ruleForms = () =>
      container.querySelectorAll('[data-cy="calc-sample"]').length;
    expect(ruleForms()).toBe(1);
    expect(pending.testsMap).not.toBeNull();

    await user.click(screen.getByRole("button", { name: /Add Rule/ }));
    expect(ruleForms()).toBe(2);

    await act(async () => pending.testsMap!());

    expect(ruleForms()).toBe(2);
  });
});
