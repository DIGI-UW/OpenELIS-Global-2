import React from "react";
import { render, screen, cleanup } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * Covers ReflexRuleForm's `toggleRule` handler:
 * - Deactivating an active saved rule POSTs /rest/deactivate-reflexrule/{id}.
 * - Activating an inactive saved rule POSTs /rest/activate-reflexrule/{id}.
 * - Each switch names the version the page read; on 200 the rule takes its
 *   stored copy, which the mocked server keeps switched.
 * - Non-200 responses revert the toggle and Active checkbox and show an error
 *   notification.
 * - Unsaved rules (id == null) update local state without calling the backend.
 */

const { postSpy, setNotificationVisibleSpy, addNotificationSpy, state } =
  vi.hoisted(() => ({
    postSpy: vi.fn(),
    setNotificationVisibleSpy: vi.fn(),
    addNotificationSpy: vi.fn(),
    state: {
      rules: [],
      postStatus: 200,
    },
  }));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (await vi.importActual("../../../utils/Utils"))
    .resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url.startsWith("/rest/reflexrules")) {
      callback(JSON.parse(JSON.stringify(state.rules)));
      return;
    }
    if (url === "/rest/reflexrule-options") {
      callback({
        generalRelationOptions: [{ id: "EQUALS", value: "Equals" }],
        numericRelationOptions: [{ id: "EQUALS", value: "Equals" }],
        overallOptions: [{ id: "ANY", value: "Any" }],
      });
      return;
    }
    if (url === "/rest/displayList/SAMPLE_TYPE_ACTIVE") {
      callback([{ id: "1", value: "Blood" }]);
      return;
    }
    if (url.startsWith("/rest/test-display-beans-map")) {
      callback({
        1: [
          {
            id: "1",
            value: "Example Test",
            resultType: "N",
            resultTypes: ["N"],
            resultList: [],
            components: [
              { id: "c1", value: "Comp 1", resultType: "N", primary: true },
            ],
          },
        ],
      });
      return;
    }
    if (url.startsWith("/rest/test-display-beans")) {
      callback([]);
      return;
    }
    callback([]);
  }),
  postToOpenElisServerFullResponse: vi.fn((url, body, callback) => {
    postSpy(url, JSON.parse(body));
    if (state.postStatus === 200) {
      const id = Number(url.split("/").pop());
      const active = url.includes("/activate-reflexrule/");
      state.rules = state.rules.map((rule) =>
        rule.id === id ? { ...rule, active } : rule,
      );
    }
    if (typeof callback === "function") {
      callback(
        new Response(JSON.stringify({}), {
          status: state.postStatus,
          headers: { "Content-Type": "application/json" },
        }),
      );
    }
  }),
}));

vi.mock("../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: setNotificationVisibleSpy,
    addNotification: addNotificationSpy,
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
  default: () => <input data-testid="autocomplete-mock" readOnly value="" />,
}));

import ReflexRule from "../ReflexRuleForm";

const makeRule = (overrides = {}) => ({
  id: 42,
  ruleName: "TSH Reflex",
  overall: "ANY",
  active: true,
  toggled: true,
  conditions: [
    {
      id: 1,
      sampleId: "1",
      componentId: "c1",
      testName: "Example Test",
      testId: "1",
      relation: "EQUALS",
      value: "5",
      value2: "0",
      testAnalyteId: null,
    },
  ],
  actions: [],
  ...overrides,
});

const renderForm = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ReflexRule />
    </IntlProvider>,
  );

const flush = () => new Promise((r) => setTimeout(r, 0));

const activeCheckbox = () => document.getElementById("0_active");

const getToggle = () =>
  screen.findByRole("switch", {
    name: /activate.*deactivate|toggle/i,
  });

describe("ReflexRuleForm toggleRule active state and error rollback", () => {
  beforeEach(() => {
    cleanup();
    postSpy.mockReset();
    setNotificationVisibleSpy.mockReset();
    addNotificationSpy.mockReset();
    state.postStatus = 200;
    state.rules = [makeRule({ active: true })];
  });

  test("toggling OFF an active saved rule calls deactivate endpoint and sets active false", async () => {
    const user = userEvent.setup();
    renderForm();
    await flush();

    const toggle = await getToggle();
    expect(toggle).toBeChecked();
    expect(activeCheckbox()).toBeChecked();

    await user.click(toggle);
    await flush();

    expect(postSpy).toHaveBeenCalledTimes(1);
    expect(postSpy).toHaveBeenCalledWith("/rest/deactivate-reflexrule/42", {});
    expect(toggle).not.toBeChecked();
    expect(activeCheckbox()).not.toBeChecked();
    expect(setNotificationVisibleSpy).not.toHaveBeenCalled();
    expect(addNotificationSpy).not.toHaveBeenCalled();
  });

  test("toggling ON an inactive saved rule calls activate endpoint and sets active true", async () => {
    state.rules = [makeRule({ active: false })];
    const user = userEvent.setup();
    renderForm();
    await flush();

    const toggle = await getToggle();
    expect(toggle).not.toBeChecked();
    expect(activeCheckbox()).not.toBeChecked();

    await user.click(toggle);
    await flush();

    expect(postSpy).toHaveBeenCalledTimes(1);
    expect(postSpy).toHaveBeenCalledWith("/rest/activate-reflexrule/42", {});
    expect(toggle).toBeChecked();
    expect(activeCheckbox()).toBeChecked();
    expect(setNotificationVisibleSpy).not.toHaveBeenCalled();
    expect(addNotificationSpy).not.toHaveBeenCalled();
  });

  test("reverts toggle back to true and shows error notification when deactivate returns non-200", async () => {
    state.postStatus = 500;
    const user = userEvent.setup();
    renderForm();
    await flush();

    const toggle = await getToggle();
    expect(toggle).toBeChecked();

    await user.click(toggle);
    await flush();

    expect(postSpy).toHaveBeenCalledWith("/rest/deactivate-reflexrule/42", {});
    expect(toggle).toBeChecked();
    expect(activeCheckbox()).toBeChecked();
    expect(setNotificationVisibleSpy).toHaveBeenCalledWith(true);
    expect(addNotificationSpy).toHaveBeenCalledWith({
      kind: "error",
      title: messages["notification.title"],
      message: messages["save.error.msg"],
    });
  });

  test("reverts toggle back to false and shows error notification when activate returns non-200", async () => {
    state.rules = [makeRule({ active: false })];
    state.postStatus = 500;
    const user = userEvent.setup();
    renderForm();
    await flush();

    const toggle = await getToggle();
    expect(toggle).not.toBeChecked();

    await user.click(toggle);
    await flush();

    expect(postSpy).toHaveBeenCalledWith("/rest/activate-reflexrule/42", {});
    expect(toggle).not.toBeChecked();
    expect(activeCheckbox()).not.toBeChecked();
    expect(setNotificationVisibleSpy).toHaveBeenCalledWith(true);
    expect(addNotificationSpy).toHaveBeenCalledWith({
      kind: "error",
      title: messages["notification.title"],
      message: messages["save.error.msg"],
    });
  });

  test("toggling an unsaved rule updates local state without calling the backend", async () => {
    state.rules = [makeRule({ id: null, active: true })];
    const user = userEvent.setup();
    renderForm();
    await flush();

    const toggle = await getToggle();
    expect(toggle).toBeChecked();

    await user.click(toggle);
    await flush();

    expect(postSpy).not.toHaveBeenCalled();
    expect(toggle).not.toBeChecked();
    expect(activeCheckbox()).not.toBeChecked();
    expect(setNotificationVisibleSpy).not.toHaveBeenCalled();
    expect(addNotificationSpy).not.toHaveBeenCalled();
  });
});
