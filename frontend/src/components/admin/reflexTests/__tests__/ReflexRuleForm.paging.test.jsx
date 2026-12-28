import React from "react";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1821: Reflex Tests Management drew every saved rule at once, with no
 * search or paging; with 500 rules the page took about 18 s to settle and
 * each keystroke about 1.4 s to show. The rules now come a page at a time and
 * can be found by name or by a test the rule uses.
 */

const RULES = 45;
const GLUCOSE = "7";
const UREA = "8";
const HBA1C = "9";
const CREATININE = "10";
const name = (n) => `Rule ${String(n).padStart(3, "0")}`;

const rules = () =>
  Array.from({ length: RULES }, (_, i) => ({
    id: i + 1,
    ruleName: name(i + 1),
    overall: "ANY",
    toggled: true,
    active: false,
    analyteId: null,
    conditions: [
      {
        id: i + 1,
        sampleId: "1",
        testName: "",
        testId: i + 1 === 40 ? GLUCOSE : UREA,
        relation: "GREATER_THAN",
        value: "5",
        value2: "0",
        testAnalyteId: null,
      },
    ],
    actions: [
      {
        id: i + 1,
        sampleId: "1",
        reflexTestName: "",
        reflexTestId: i + 1 === 41 ? HBA1C : CREATININE,
        internalNote: "",
        externalNote: "",
        addNotification: "Y",
        testReflexId: null,
      },
    ],
  }));

const testsOfSample = {
  1: [
    { id: GLUCOSE, value: "Glucose", resultType: "N", components: [] },
    { id: UREA, value: "Urea", resultType: "N", components: [] },
    { id: HBA1C, value: "HbA1c", resultType: "N", components: [] },
    { id: CREATININE, value: "Creatinine", resultType: "N", components: [] },
  ],
};

const server = vi.hoisted(() => ({
  rules: null,
  holdMap: false,
  arriveMap: null,
  holdSampleType: false,
  arriveSampleType: null,
}));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (await vi.importActual("../../../utils/Utils"))
    .resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url.startsWith("/rest/reflexrules"))
      return callback(server.rules ? server.rules() : rules());
    if (url === "/rest/reflexrule-options")
      return callback({
        generalRelationOptions: [{ label: "Equals", value: "EQUALS" }],
        numericRelationOptions: [
          { label: "Is greater than", value: "GREATER_THAN" },
        ],
        overallOptions: [{ label: "Any", value: "ANY" }],
      });
    if (url === "/rest/displayList/SAMPLE_TYPE_ACTIVE")
      return callback([{ id: "1", value: "Blood" }]);
    if (url.startsWith("/rest/test-display-beans-map")) {
      if (server.holdMap) {
        server.arriveMap = () => callback(testsOfSample);
        return;
      }
      return callback(testsOfSample);
    }
    if (url.startsWith("/rest/test-display-beans?sampleType=")) {
      if (server.holdSampleType) {
        server.arriveSampleType = () => callback(testsOfSample[1]);
        return;
      }
      return callback(testsOfSample[1]);
    }
    callback([]);
  }),
  postToOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const notices = vi.hoisted(() => ({ add: vi.fn() }));

vi.mock("../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: () => {},
    addNotification: notices.add,
  }),
}));

vi.mock("../../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { success: "success", error: "error" },
}));

vi.mock("../../../common/AutoComplete", () => ({
  default: ({ id, suggestions }) => (
    <input
      data-testid="autocomplete-mock"
      id={id}
      data-suggestions={(suggestions || []).map((s) => s.value).join(",")}
      readOnly
    />
  ),
}));

import ReflexRule from "../ReflexRuleForm";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";

const renderForm = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ReflexRule />
    </IntlProvider>,
  );

const shownNames = () =>
  screen
    .queryAllByLabelText(messages["rulebuilder.label.ruleName"])
    .map((input) => input.value);

const search = () =>
  screen.getByRole("searchbox", { name: messages["reflex.search.label"] });

const addRule = () =>
  screen.getByRole("button", { name: messages["rulebuilder.label.addRule"] });

const noMatch = (text) =>
  messages["reflex.search.noMatch"].replace("{search}", text);

describe("Reflex rules come a page at a time (OGC-1821)", () => {
  afterEach(() => {
    cleanup();
    server.rules = null;
    server.holdMap = false;
    server.arriveMap = null;
    server.holdSampleType = false;
    server.arriveSampleType = null;
    vi.mocked(postToOpenElisServer).mockReset();
    vi.mocked(postToOpenElisServerFullResponse).mockReset();
    notices.add.mockClear();
  });

  test("shows the first page of rules, not all of them", async () => {
    renderForm();

    expect(await screen.findByDisplayValue(name(1))).toBeInTheDocument();
    expect(shownNames()).toHaveLength(20);
    expect(screen.queryByDisplayValue(name(21))).not.toBeInTheDocument();
    expect(screen.getByText("1-20 of 45 items")).toBeInTheDocument();
  });

  test("moves to the next page of rules", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.click(screen.getByRole("button", { name: "Next Page" }));

    expect(screen.getByDisplayValue(name(21))).toBeInTheDocument();
    expect(screen.queryByDisplayValue(name(1))).not.toBeInTheDocument();
  });

  test("finds a rule by its name", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.type(search(), "rule 033");

    expect(shownNames()).toEqual([name(33)]);
    expect(screen.getByText("1-1 of 1 items")).toBeInTheDocument();
  });

  test("finds a rule by the test its condition reads", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.type(search(), "gluc");

    expect(shownNames()).toEqual([name(40)]);
  });

  test("finds a rule by the test its action orders", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.type(search(), "hba1c");

    expect(shownNames()).toEqual([name(41)]);
  });

  test("says when no rule matches the search", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.type(search(), "zzz");

    expect(shownNames()).toEqual([]);
    expect(screen.getByText(noMatch("zzz"))).toBeInTheDocument();
  });

  test("opens a new rule where it can be seen, clearing the search", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");

    await user.click(addRule());

    expect(search()).toHaveValue("");
    expect(shownNames()).toContain("");
    expect(shownNames()).toContain(name(45));
    expect(screen.getByText("41-46 of 46 items")).toBeInTheDocument();
  });

  test("keeps a found rule on screen while its name is changed", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");

    const nameBox = screen.getByDisplayValue(name(33));
    await user.clear(nameBox);
    await user.type(nameBox, "Urea repeat");

    expect(shownNames()).toEqual(["Urea repeat"]);
    expect(screen.queryByText(noMatch("rule 033"))).not.toBeInTheDocument();
  });

  test("keeps a found rule renamed before the tests arrive on screen when they do", async () => {
    server.holdMap = true;
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");
    const nameBox = screen.getByDisplayValue(name(33));
    await user.clear(nameBox);
    await user.type(nameBox, "Urea repeat");

    act(() => server.arriveMap());

    expect(shownNames()).toEqual(["Urea repeat"]);
  });

  test("finds a rule by its test when the tests arrive after the search", async () => {
    server.holdMap = true;
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "gluc");
    expect(shownNames()).toEqual([]);

    act(() => server.arriveMap());

    expect(shownNames()).toEqual([name(40)]);
  });

  test("keeps a rule added while the tests load in a search when they arrive", async () => {
    server.holdMap = true;
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(addRule());
    const nameBoxes = screen.getAllByLabelText(
      messages["rulebuilder.label.ruleName"],
    );
    await user.type(nameBoxes[nameBoxes.length - 1], "Zed rule");
    await user.type(search(), "zed");
    expect(shownNames()).toEqual(["Zed rule"]);

    act(() => server.arriveMap());

    expect(shownNames()).toEqual(["Zed rule"]);
  });

  test("asks for each sample type's tests once, however many rules use it", async () => {
    vi.mocked(getFromOpenElisServer).mockClear();
    renderForm();
    await screen.findByDisplayValue(name(1));

    const testRequests = vi
      .mocked(getFromOpenElisServer)
      .mock.calls.map(([url]) => url)
      .filter((url) => url.startsWith("/rest/test-display-beans-map"));
    expect(testRequests).toEqual([
      "/rest/test-display-beans-map?samplesTypes=1",
    ]);
  });

  test("ends the loading spinner when no saved rule names a sample type", async () => {
    server.rules = () =>
      rules()
        .slice(0, 2)
        .map((rule) => ({
          ...rule,
          conditions: [{ ...rule.conditions[0], sampleId: "" }],
          actions: [{ ...rule.actions[0], sampleId: "" }],
        }));
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));

    expect(container.querySelector(".cds--loading")).toBeNull();
  });

  test("switches on the rule that was found, not the one in its place on the first page", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");

    await user.click(screen.getByRole("switch"));

    expect(postToOpenElisServer).toHaveBeenCalledWith(
      "/rest/activate-reflexrule/33",
      {},
      expect.any(Function),
    );
  });

  test("saves the rule that was found, not the one in its place on the first page", async () => {
    renderForm();
    const user = userEvent.setup();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");

    fireEvent.submit(screen.getByDisplayValue(name(33)).closest("form"));

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    const [url, body] = vi.mocked(postToOpenElisServerFullResponse).mock
      .calls[0];
    expect(url).toBe("/rest/reflexrule");
    expect(JSON.parse(body)).toMatchObject({ id: 33, ruleName: name(33) });
  });

  test("keeps the saved rules' tests when a new rule's sample type answers after them", async () => {
    server.holdMap = true;
    server.holdSampleType = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(addRule());
    await user.selectOptions(
      container.querySelector('[id="45_0_conditionSample"]'),
      "1",
    );

    act(() => server.arriveMap());
    act(() => server.arriveSampleType());
    await user.type(search(), "gluc");

    expect(shownNames()).toEqual([name(40)]);
  });

  test("keeps a new rule's sample type tests when the saved rules' tests answer after it", async () => {
    server.holdMap = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(addRule());
    await user.selectOptions(
      container.querySelector('[id="45_0_reflexSample"]'),
      "1",
    );
    expect(container.querySelector('[id="45_0_reflexTestId"]')).toHaveAttribute(
      "data-suggestions",
      "Glucose,Urea,HbA1c,Creatinine",
    );

    act(() => server.arriveMap());

    expect(container.querySelector('[id="45_0_reflexTestId"]')).toHaveAttribute(
      "data-suggestions",
      "Glucose,Urea,HbA1c,Creatinine",
    );
    expect(
      container.querySelector('[id="40_0_conditionTestId"]'),
    ).toHaveAttribute("data-suggestions", "Glucose,Urea,HbA1c,Creatinine");
  });

  test("says a rule was saved when its page was left before the answer came", async () => {
    let answer = async () => {};
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) => {
        answer = callback;
      },
    );
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    await user.click(screen.getByRole("button", { name: "Next Page" }));

    await act(() => answer({ status: 200 }));

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "success" }),
    );
  });

  test("shows the reason the server gives for refusing a save", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback({
          status: 400,
          clone: () => ({
            json: async () => ({
              messageKey: "calculation.error.duplicateNameInactive",
              messageArgs: { name: name(2) },
            }),
          }),
        }),
    );
    renderForm();
    await screen.findByDisplayValue(name(1));

    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    });

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["calculation.error.duplicateNameInactive"].replace(
          "{name}",
          name(2),
        ),
      }),
    );
  });

  test("turns back only the refused rule, keeping a rule added meanwhile", async () => {
    let answer = () => {};
    vi.mocked(postToOpenElisServer).mockImplementation(
      (_url, _body, callback) => {
        answer = callback;
      },
    );
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(screen.getAllByRole("switch")[0]);
    expect(screen.getAllByRole("switch")[0]).toBeChecked();
    await user.click(addRule());

    act(() => answer(500));

    expect(screen.getByText("41-46 of 46 items")).toBeInTheDocument();
    expect(shownNames()).toContain("");
    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "error" }),
    );
    await user.click(screen.getByRole("button", { name: "Previous Page" }));
    await user.click(screen.getByRole("button", { name: "Previous Page" }));
    expect(screen.getAllByRole("switch")[0]).not.toBeChecked();
  });

  test("a blank rule typed into is blank again on the next visit", async () => {
    server.rules = () => [];
    const user = userEvent.setup();
    renderForm();
    const nameBox = await screen.findByLabelText(
      messages["rulebuilder.label.ruleName"],
    );
    await user.type(nameBox, "Half typed");
    cleanup();

    renderForm();

    expect(
      await screen.findByLabelText(messages["rulebuilder.label.ruleName"]),
    ).toHaveValue("");
  });
});
