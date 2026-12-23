import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * OGC-1787: Calculated Value Tests Management drew every rule at once, with
 * no search or paging; with about 1,500 rules the tab froze for about 70 s.
 * The rules now come one page at a time and can be found by name or by the
 * test they compute.
 */

const RULES = 45;
const GLUCOSE = "7";
const UREA = "8";
const name = (n: number) => `Rule ${String(n).padStart(3, "0")}`;

const rules = () =>
  Array.from({ length: RULES }, (_, i) => ({
    id: i + 1,
    name: name(i + 1),
    sampleId: 1,
    testId: i + 1 === 40 ? GLUCOSE : UREA,
    result: "",
    note: "",
    toggled: false,
    active: false,
    operations: [
      { id: null, order: 0, type: "INTEGER", value: "1", sampleId: null },
    ],
  }));

const testsOfSample = {
  1: [
    { id: GLUCOSE, value: "Glucose", resultType: "N", components: [] },
    { id: UREA, value: "Urea", resultType: "N", components: [] },
  ],
};

const lateTests = vi.hoisted(() => ({
  hold: false,
  arrive: null as null | (() => void),
  holdSampleType: false,
  arriveSampleType: null as null | (() => void),
}));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (
    await vi.importActual<typeof import("../../../utils/Utils")>(
      "../../../utils/Utils",
    )
  ).resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url === "/rest/test-calculations") return callback(rules());
    if (url === "/rest/math-functions")
      return callback([{ id: "+", value: "Plus" }]);
    if (url === "/rest/displayList/SAMPLE_TYPE_ACTIVE")
      return callback([{ id: "1", value: "Blood" }]);
    if (url.startsWith("/rest/test-display-beans-map")) {
      if (lateTests.hold) {
        lateTests.arrive = () => callback(testsOfSample);
        return;
      }
      return callback(testsOfSample);
    }
    if (url.startsWith("/rest/test-display-beans?sampleType=")) {
      if (lateTests.holdSampleType) {
        lateTests.arriveSampleType = () => callback(testsOfSample[1]);
        return;
      }
      return callback([]);
    }
    callback([]);
  }),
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

vi.mock("../../../common/PageBreadCrumb", () => ({
  default: () => null,
}));

vi.mock("../../../common/AutoComplete", () => ({
  default: () => <input data-testid="autocomplete-mock" />,
}));

import CalculatedValue from "../CalculatedValueForm";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";

const renderForm = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <CalculatedValue />
    </IntlProvider>,
  );

const shownNames = () =>
  screen
    .getAllByLabelText(messages["testcalculation.label.name"])
    .map((input) => (input as HTMLInputElement).value);

const search = () =>
  screen.getByRole("searchbox", {
    name: messages["testcalculation.search.label"],
  });

describe("Calculated Value rules come a page at a time (OGC-1787)", () => {
  afterEach(() => {
    lateTests.hold = false;
    lateTests.arrive = null;
    lateTests.holdSampleType = false;
    lateTests.arriveSampleType = null;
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

  test("finds a rule by the test it computes", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.type(search(), "gluc");

    expect(shownNames()).toEqual([name(40)]);
  });

  test("says when no rule matches the search", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));

    await user.type(search(), "zzz");

    expect(
      screen.queryByLabelText(messages["testcalculation.label.name"]),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText(
        messages["testcalculation.search.noMatch"].replace("{search}", "zzz"),
      ),
    ).toBeInTheDocument();
  });

  test("opens a new rule where it can be seen, clearing the search", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");

    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addRule"],
      }),
    );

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
    await user.type(nameBox, "Urea from creatinine");

    expect(shownNames()).toEqual(["Urea from creatinine"]);
    expect(
      screen.queryByText(
        messages["testcalculation.search.noMatch"].replace(
          "{search}",
          "rule 033",
        ),
      ),
    ).not.toBeInTheDocument();
  });

  test("finds a rule by its test when the tests arrive after the search", async () => {
    lateTests.hold = true;
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "gluc");
    expect(
      screen.queryByLabelText(messages["testcalculation.label.name"]),
    ).not.toBeInTheDocument();

    act(() => lateTests.arrive());

    expect(shownNames()).toEqual([name(40)]);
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

  test("switches on the rule that was found, not the one in its place on the first page", async () => {
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.type(search(), "rule 033");

    await user.click(screen.getByRole("switch"));

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/activate-test-calculation/33",
      "{}",
      expect.any(Function),
    );
  });

  test("keeps the saved rules' tests when a new rule's sample type answers after them", async () => {
    lateTests.hold = true;
    lateTests.holdSampleType = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addRule"],
      }),
    );
    await user.selectOptions(
      container.querySelector('[id="45_sample"]') as HTMLSelectElement,
      "1",
    );

    act(() => lateTests.arrive());
    act(() => lateTests.arriveSampleType());
    await user.type(search(), "gluc");

    expect(shownNames()).toEqual([name(40)]);
  });

  test("keeps a rule added while the tests load in a search when they arrive", async () => {
    lateTests.hold = true;
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addRule"],
      }),
    );
    const nameBoxes = screen.getAllByLabelText(
      messages["testcalculation.label.name"],
    );
    await user.type(nameBoxes[nameBoxes.length - 1], "Zed rule");
    await user.type(search(), "zed");
    expect(shownNames()).toEqual(["Zed rule"]);

    act(() => lateTests.arrive());

    expect(shownNames()).toEqual(["Zed rule"]);
  });

  test("says a rule was saved when its page was left before the answer came", async () => {
    let answer: (response: unknown) => Promise<void> = async () => {};
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) => {
        answer = callback;
      },
    );
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue(name(1));
    fireEvent.click(container.querySelector('[id="submit_0"]') as Element);
    await user.click(screen.getByRole("button", { name: "Next Page" }));

    await act(() => answer({ status: 200 }));

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "success" }),
    );
  });

  test("keeps a rule added while a refused switch was answered", async () => {
    let answer: (response: unknown) => Promise<void> = async () => {};
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) => {
        answer = callback;
      },
    );
    const user = userEvent.setup();
    renderForm();
    await screen.findByDisplayValue(name(1));
    await user.click(screen.getAllByRole("switch")[0]);
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addRule"],
      }),
    );

    await act(() =>
      answer({
        status: 400,
        clone: () => ({ json: async () => ({}) }),
      }),
    );

    expect(screen.getByText("41-46 of 46 items")).toBeInTheDocument();
    expect(shownNames()).toContain("");
    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "error" }),
    );
  });
});
