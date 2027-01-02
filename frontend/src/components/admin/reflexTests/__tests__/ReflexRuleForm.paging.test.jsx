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
const WBC = "11";
const name = (n) => `Rule ${String(n).padStart(3, "0")}`;

const rules = () =>
  Array.from({ length: RULES }, (_, i) => ({
    id: i + 1,
    ruleName: name(i + 1),
    overall: "ANY",
    toggled: true,
    active: false,
    analyteId: null,
    lastupdated: 1000 + i + 1,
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
  2: [
    {
      id: WBC,
      value: "WBC",
      resultType: "N",
      components: [
        { id: "wbc-count", value: "WBC count", resultType: "N", primary: true },
      ],
    },
  ],
};

const server = vi.hoisted(() => ({
  rules: null,
  stored: null,
  failStored: false,
  holdStored: false,
  arriveStored: null,
  holdMap: false,
  arriveMap: null,
  holdSampleType: false,
  arriveSampleType: null,
  sampleTypeAnswers: [],
}));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (await vi.importActual("../../../utils/Utils"))
    .resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url.startsWith("/rest/reflexrules?id=") && server.failStored) {
      return callback(undefined);
    }
    if (url.startsWith("/rest/reflexrules?id=") && server.stored) {
      const answer = () => callback([server.stored(url.split("=")[1])]);
      if (server.holdStored) {
        server.arriveStored = answer;
        return;
      }
      return answer();
    }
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
      return callback([
        { id: "1", value: "Blood" },
        { id: "2", value: "Whole blood" },
      ]);
    if (url.startsWith("/rest/test-display-beans-map")) {
      if (server.holdMap) {
        server.arriveMap = () => callback(testsOfSample);
        return;
      }
      return callback(testsOfSample);
    }
    if (url.startsWith("/rest/test-display-beans?sampleType=")) {
      const answer = () => callback(testsOfSample[url.split("=")[1]] || []);
      if (server.holdSampleType) {
        server.sampleTypeAnswers.push(answer);
        server.arriveSampleType = answer;
        return;
      }
      return answer();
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

/**
 * Keeps the value it was first drawn with, as the real search box keeps the
 * text typed into it, so a box handed to another row shows it.
 */
vi.mock("../../../common/AutoComplete", async () => {
  const { useState } = await import("react");
  const AutoCompleteMock = ({ id, suggestions, value, required }) => {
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
  };
  return { default: AutoCompleteMock };
});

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

/** A server answer as the form reads it. */
const response = (status, body) => ({
  status,
  clone: () => ({ json: async () => body }),
});

/** Every switch sent, with the body it carried. */
const sentSwitches = () =>
  vi
    .mocked(postToOpenElisServerFullResponse)
    .mock.calls.filter(([url]) => url.includes("activate-reflexrule/"))
    .map(([url, body]) => ({ url, body: JSON.parse(body) }));

describe("Reflex rules come a page at a time (OGC-1821)", () => {
  afterEach(() => {
    cleanup();
    server.rules = null;
    server.stored = null;
    server.failStored = false;
    server.holdStored = false;
    server.arriveStored = null;
    server.holdMap = false;
    server.arriveMap = null;
    server.holdSampleType = false;
    server.arriveSampleType = null;
    server.sampleTypeAnswers = [];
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

    expect(sentSwitches()).toEqual([
      { url: "/rest/activate-reflexrule/33", body: { lastupdated: 1033 } },
    ]);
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
    let answer = async () => {};
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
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

    await act(() => answer(response(500, null)));

    expect(screen.getByText("41-46 of 46 items")).toBeInTheDocument();
    screen
      .getAllByRole("button", { name: "Submit" })
      .forEach((submit) => expect(submit).toBeEnabled());
    expect(shownNames()).toContain("");
    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "error" }),
    );
    await user.click(screen.getByRole("button", { name: "Previous Page" }));
    await user.click(screen.getByRole("button", { name: "Previous Page" }));
    expect(screen.getAllByRole("switch")[0]).not.toBeChecked();
  });

  /**
   * Every save is accepted and answered with the saved rule's id, and every
   * switch is accepted.
   */
  const savesAnswerWithId = (id) =>
    vi
      .mocked(postToOpenElisServerFullResponse)
      .mockImplementation((url, _body, callback) =>
        callback(
          url === "/rest/reflexrule"
            ? response(200, { id })
            : response(200, null),
        ),
      );

  const sentRules = () =>
    vi
      .mocked(postToOpenElisServerFullResponse)
      .mock.calls.filter(([url]) => url === "/rest/reflexrule")
      .map(([, body]) => JSON.parse(body));

  test("switches off a rule made with Add Rule once it is saved", async () => {
    savesAnswerWithId(46);
    server.stored = () => ({
      ...rules()[0],
      id: 46,
      ruleName: "Made here",
      active: true,
      lastupdated: 2000,
    });
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(addRule());
    await user.type(
      screen.getAllByLabelText(messages["rulebuilder.label.ruleName"])[5],
      "Made here",
    );
    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue("Made here").closest("form"));
    });

    await user.click(screen.getAllByRole("switch")[5]);

    expect(sentSwitches()).toEqual([
      { url: "/rest/deactivate-reflexrule/46", body: { lastupdated: 2000 } },
    ]);
  });

  test("switches a rule made with Add Rule when its stored copy cannot be read", async () => {
    savesAnswerWithId(46);
    server.failStored = true;
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(addRule());
    await user.type(
      screen.getAllByLabelText(messages["rulebuilder.label.ruleName"])[5],
      "Made here",
    );
    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue("Made here").closest("form"));
    });

    await user.click(screen.getAllByRole("switch")[5]);

    expect(sentSwitches()).toEqual([
      { url: "/rest/deactivate-reflexrule/46", body: {} },
    ]);
  });

  test("saves a rule again with the copy stored by its last save", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({ ...rules()[0], lastupdated: 2000 });
    renderForm();
    await screen.findByDisplayValue(name(1));
    const form = () => screen.getByDisplayValue(name(1)).closest("form");
    await act(async () => {
      fireEvent.submit(form());
    });

    await act(async () => {
      fireEvent.submit(form());
    });

    expect(sentRules()).toHaveLength(2);
    expect(sentRules()[1]).toMatchObject({ id: 1, lastupdated: 2000 });
  });

  test("saves a rule after a switch with the copy the switch stored", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({ ...rules()[0], active: true, lastupdated: 3000 });
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(screen.getAllByRole("switch")[0]);

    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    });

    expect(sentRules()[0]).toMatchObject({
      id: 1,
      active: true,
      lastupdated: 3000,
    });
  });

  test("takes each condition's and action's stored ids, matched by what they say", async () => {
    savesAnswerWithId(1);
    const first = rules()[0];
    const secondCondition = {
      ...first.conditions[0],
      id: null,
      testId: GLUCOSE,
      value: "9",
    };
    server.rules = () => [
      { ...first, conditions: [first.conditions[0], secondCondition] },
    ];
    server.stored = () => ({
      ...first,
      lastupdated: 2000,
      conditions: [
        { ...secondCondition, id: 92, testAnalyteId: 602 },
        { ...first.conditions[0], id: 91, testAnalyteId: 601 },
      ],
      actions: [{ ...first.actions[0], id: 71, testReflexId: 81 }],
    });
    renderForm();
    await screen.findByDisplayValue(name(1));
    const form = () => screen.getByDisplayValue(name(1)).closest("form");
    await act(async () => {
      fireEvent.submit(form());
    });

    await act(async () => {
      fireEvent.submit(form());
    });

    const resent = sentRules()[1];
    expect(
      resent.conditions.map(({ id, testAnalyteId, testId }) => ({
        id,
        testAnalyteId,
        testId,
      })),
    ).toEqual([
      { id: 91, testAnalyteId: 601, testId: UREA },
      { id: 92, testAnalyteId: 602, testId: GLUCOSE },
    ]);
    expect(resent.actions[0]).toMatchObject({ id: 71, testReflexId: 81 });
  });

  test("keeps each stored condition's own id when an edit makes it read like the next one", async () => {
    savesAnswerWithId(1);
    const first = rules()[0];
    const conditions = () => [
      { ...first.conditions[0], id: 91, testAnalyteId: 601, value: "5" },
      { ...first.conditions[0], id: 92, testAnalyteId: 602, value: "7" },
    ];
    server.rules = () => [{ ...first, conditions: conditions() }];
    server.stored = () => ({
      ...first,
      active: true,
      lastupdated: 3000,
      conditions: conditions(),
    });
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    fireEvent.change(container.querySelector('[id="0_0_value"]'), {
      target: { name: "value", value: "7" },
    });
    await user.click(screen.getAllByRole("switch")[0]);

    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    });

    expect(
      sentRules()[0].conditions.map(({ id, testAnalyteId, value }) => ({
        id,
        testAnalyteId,
        value,
      })),
    ).toEqual([
      { id: 91, testAnalyteId: 601, value: "7" },
      { id: 92, testAnalyteId: 602, value: "7" },
    ]);
  });

  test("keeps a condition's own tests when the condition above it is removed", async () => {
    savesAnswerWithId(1);
    const first = rules()[0];
    server.rules = () => [
      {
        ...first,
        conditions: [
          { ...first.conditions[0], id: 1, sampleId: "1", testId: GLUCOSE },
          { ...first.conditions[0], id: 2, sampleId: "2", testId: WBC },
        ],
      },
    ];
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    expect(
      container.querySelector('[id="0_1_conditionTestId"]'),
    ).toHaveAttribute("data-suggestions", "WBC");

    await user.click(
      screen.getAllByRole("button", {
        name: messages["rulebuilder.label.removeCondition"],
      })[0],
    );

    expect(container.querySelector('[id="0_1_conditionTestId"]')).toBeNull();
    expect(
      container.querySelector('[id="0_0_conditionTestId"]'),
    ).toHaveAttribute("data-suggestions", "WBC");
    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    });
    expect(sentRules()[0].conditions).toEqual([
      expect.objectContaining({
        id: 2,
        sampleId: "2",
        testId: WBC,
        componentId: "wbc-count",
      }),
    ]);
  });

  test("keeps an action's own tests when the action above it is removed", async () => {
    const first = rules()[0];
    server.rules = () => [
      {
        ...first,
        actions: [
          { ...first.actions[0], id: 1, sampleId: "1", reflexTestId: HBA1C },
          { ...first.actions[0], id: 2, sampleId: "2", reflexTestId: WBC },
        ],
      },
    ];
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));

    await user.click(
      screen.getAllByRole("button", {
        name: messages["rulebuilder.label.removeAction"],
      })[0],
    );

    expect(container.querySelector('[id="0_1_reflexTestId"]')).toBeNull();
    expect(container.querySelector('[id="0_0_reflexTestId"]')).toHaveAttribute(
      "data-suggestions",
      "WBC",
    );
  });

  test("keeps each row's own search box with it when a row above is removed", async () => {
    const first = rules()[0];
    server.rules = () => [
      {
        ...first,
        conditions: [
          { ...first.conditions[0], id: 1, sampleId: "1", testId: GLUCOSE },
          { ...first.conditions[0], id: 2, sampleId: "2", testId: WBC },
        ],
        actions: [
          { ...first.actions[0], id: 1, sampleId: "1", reflexTestId: HBA1C },
          { ...first.actions[0], id: 2, sampleId: "2", reflexTestId: WBC },
        ],
      },
    ];
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));

    await user.click(
      screen.getAllByRole("button", {
        name: messages["rulebuilder.label.removeCondition"],
      })[0],
    );
    await user.click(
      screen.getAllByRole("button", {
        name: messages["rulebuilder.label.removeAction"],
      })[0],
    );

    expect(
      container.querySelector('[id="0_0_conditionTestId"]'),
    ).toHaveAttribute("data-first-value", WBC);
    expect(container.querySelector('[id="0_0_reflexTestId"]')).toHaveAttribute(
      "data-first-value",
      WBC,
    );
  });

  test("gives a row the tests of its new sample type when a row above is removed before they come", async () => {
    const first = rules()[0];
    server.rules = () => [
      {
        ...first,
        conditions: [
          { ...first.conditions[0], id: 1, sampleId: "1", testId: GLUCOSE },
          { ...first.conditions[0], id: 2, sampleId: "1", testId: UREA },
        ],
      },
    ];
    server.holdSampleType = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    await user.selectOptions(
      container.querySelector('[id="0_1_conditionSample"]'),
      "2",
    );
    await user.click(
      screen.getAllByRole("button", {
        name: messages["rulebuilder.label.removeCondition"],
      })[0],
    );

    act(() => server.arriveSampleType());

    expect(
      container.querySelector('[id="0_0_conditionTestId"]'),
    ).toHaveAttribute("data-suggestions", "WBC");
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addCondition"],
      }),
    );
    expect(
      container.querySelector('[id="0_1_conditionTestId"]'),
    ).toHaveAttribute("data-suggestions", "");
  });

  test("keeps the tests of a row's last sample type when an earlier answer comes after", async () => {
    server.holdSampleType = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    const sample = () => container.querySelector('[id="0_0_reflexSample"]');
    await user.selectOptions(sample(), "2");
    await user.selectOptions(sample(), "1");
    const [wholeBloodAnswer, bloodAnswer] = server.sampleTypeAnswers;

    act(() => bloodAnswer());
    act(() => wholeBloodAnswer());

    expect(container.querySelector('[id="0_0_reflexTestId"]')).toHaveAttribute(
      "data-suggestions",
      "Glucose,Urea,HbA1c,Creatinine",
    );
  });

  test("takes a row's test off it when its sample type changes", async () => {
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    const conditionTest = () =>
      container.querySelector('[id="0_0_conditionTestId"]');
    const actionTest = () => container.querySelector('[id="0_0_reflexTestId"]');
    expect(conditionTest()).toHaveAttribute("data-value", UREA);
    expect(actionTest()).toHaveAttribute("data-value", CREATININE);

    await user.selectOptions(
      container.querySelector('[id="0_0_conditionSample"]'),
      "2",
    );
    await user.selectOptions(
      container.querySelector('[id="0_0_reflexSample"]'),
      "2",
    );

    expect(conditionTest()).toHaveAttribute("data-value", "");
    expect(conditionTest()).toHaveAttribute("data-first-value", "");
    expect(conditionTest()).toHaveAttribute("data-suggestions", "WBC");
    expect(actionTest()).toHaveAttribute("data-value", "");
    expect(actionTest()).toHaveAttribute("data-first-value", "");
    expect(actionTest()).toHaveAttribute("data-suggestions", "WBC");
  });

  test("offers none of a row's old tests while its new sample type's load", async () => {
    server.holdSampleType = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    const conditionTest = () =>
      container.querySelector('[id="0_0_conditionTestId"]');
    const actionTest = () => container.querySelector('[id="0_0_reflexTestId"]');
    expect(actionTest()).toHaveAttribute(
      "data-suggestions",
      "Glucose,Urea,HbA1c,Creatinine",
    );

    await user.selectOptions(
      container.querySelector('[id="0_0_conditionSample"]'),
      "2",
    );
    await user.selectOptions(
      container.querySelector('[id="0_0_reflexSample"]'),
      "2",
    );

    expect(conditionTest()).toHaveAttribute("data-suggestions", "");
    expect(actionTest()).toHaveAttribute("data-suggestions", "");

    act(() => server.sampleTypeAnswers.forEach((answer) => answer()));

    expect(conditionTest()).toHaveAttribute("data-suggestions", "WBC");
    expect(actionTest()).toHaveAttribute("data-suggestions", "WBC");
  });

  test("asks for an action's test, as for a condition's", async () => {
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));

    expect(
      container.querySelector('[id="0_0_conditionTestId"]'),
    ).toHaveAttribute("data-required", "true");
    expect(container.querySelector('[id="0_0_reflexTestId"]')).toHaveAttribute(
      "data-required",
      "true",
    );
  });

  test("says why a rule with an action that names no test is refused", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(
          response(400, {
            messageKey: "reflex.error.actionIncomplete",
            messageArgs: { missing: "test" },
          }),
        ),
    );
    renderForm();
    await screen.findByDisplayValue(name(1));

    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    });

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: "Finish this action: pick a test.",
      }),
    );
  });

  test("holds Submit and the switches until a saved rule's stored copy is in", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({ ...rules()[0], lastupdated: 2000 });
    server.holdStored = true;
    renderForm();
    await screen.findByDisplayValue(name(1));
    await act(async () => {
      fireEvent.submit(screen.getByDisplayValue(name(1)).closest("form"));
    });

    expect(screen.getAllByRole("switch")[0]).toBeDisabled();
    expect(screen.getAllByRole("button", { name: "Submit" })[0]).toBeDisabled();

    act(() => server.arriveStored());

    expect(screen.getAllByRole("switch")[0]).toBeEnabled();
    expect(screen.getAllByRole("button", { name: "Submit" })[0]).toBeEnabled();
  });

  test("holds Submit until a switched rule's stored copy is in", async () => {
    server.stored = () => ({ ...rules()[0], active: true, lastupdated: 3000 });
    server.holdStored = true;
    savesAnswerWithId(1);
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.click(screen.getAllByRole("switch")[0]);

    expect(screen.getAllByRole("button", { name: "Submit" })[0]).toBeDisabled();
    act(() => server.arriveStored());
    expect(screen.getAllByRole("button", { name: "Submit" })[0]).toBeEnabled();
  });

  test("says why a save of a rule changed elsewhere is refused", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback({
          status: 409,
          clone: () => ({
            json: async () => ({
              messageKey: "reflex.error.changedSinceRead",
              messageArgs: { name: name(1) },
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
        message: messages["reflex.error.changedSinceRead"].replace(
          "{name}",
          name(1),
        ),
      }),
    );
  });

  test("says why a switch of a rule changed elsewhere is refused, and keeps the page's copy", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(
          response(409, {
            messageKey: "reflex.error.changedSinceRead",
            messageArgs: { name: name(1) },
          }),
        ),
    );
    server.stored = () => ({ ...rules()[0], lastupdated: 9000 });
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    vi.mocked(getFromOpenElisServer).mockClear();

    await user.click(screen.getAllByRole("switch")[0]);

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["reflex.error.changedSinceRead"].replace(
          "{name}",
          name(1),
        ),
      }),
    );
    expect(screen.getAllByRole("switch")[0]).not.toBeChecked();
    expect(screen.getAllByRole("button", { name: "Submit" })[0]).toBeEnabled();
    expect(getFromOpenElisServer).not.toHaveBeenCalledWith(
      "/rest/reflexrules?id=1",
      expect.any(Function),
    );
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
