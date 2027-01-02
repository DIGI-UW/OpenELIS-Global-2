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
 * OGC-1821: a calculation made with Add Rule and saved could not be switched
 * until the page was reloaded, since it kept no id, and Submit was turned off
 * after every save, since the next save named the version the page loaded and
 * failed as stale. The save answers with the rule's id, and the page takes
 * the stored copy after each save and switch.
 */

const operations = () => [
  { id: null, order: 0, type: "INTEGER", value: "1", sampleId: null },
  { id: null, order: 1, type: "MATH_FUNCTION", value: "+", sampleId: null },
  { id: null, order: 2, type: "INTEGER", value: "2", sampleId: null },
];

const rules = () => [
  {
    id: 1,
    name: "Rule one",
    sampleId: 1,
    testId: "8",
    result: "",
    note: "",
    toggled: false,
    active: false,
    lastupdated: 1001,
    operations: operations(),
  },
  {
    id: 2,
    name: "Rule two",
    sampleId: 1,
    testId: "8",
    result: "",
    note: "",
    toggled: false,
    active: false,
    lastupdated: 1002,
    operations: operations(),
  },
];

const server = vi.hoisted(() => ({
  rules: null as null | (() => unknown[]),
  stored: null as null | ((id: string) => unknown),
  failStored: false,
  holdStored: false,
  arriveStored: null as null | (() => void),
}));

vi.mock("../../../utils/Utils", async () => ({
  resolveApiErrorMessage: (
    await vi.importActual<typeof import("../../../utils/Utils")>(
      "../../../utils/Utils",
    )
  ).resolveApiErrorMessage,
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback !== "function") return;
    if (url.startsWith("/rest/test-calculations?id=")) {
      if (server.failStored) return callback(undefined);
      if (!server.stored) return callback([]);
      const answer = () => callback([server.stored(url.split("=")[1])]);
      if (server.holdStored) {
        server.arriveStored = answer;
        return;
      }
      return answer();
    }
    if (url === "/rest/test-calculations")
      return callback(server.rules ? server.rules() : rules());
    if (url === "/rest/math-functions")
      return callback([
        { id: "+", value: "Plus" },
        { id: "-", value: "Minus" },
      ]);
    if (url === "/rest/displayList/SAMPLE_TYPE_ACTIVE")
      return callback([{ id: "1", value: "Blood" }]);
    if (url.startsWith("/rest/test-display-beans-map"))
      return callback({
        1: [{ id: "8", value: "Urea", resultType: "N", components: [] }],
      });
    callback([]);
  }),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const notices = vi.hoisted(() => ({ add: vi.fn() }));

vi.mock("../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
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

/** A server answer as the form reads it. */
const response = (status: number, body?: unknown) => ({
  status,
  clone: () => ({ json: async () => body }),
});

/** Saves answer with this id, and switches with 200. */
const savesAnswerWithId = (id: number) =>
  vi
    .mocked(postToOpenElisServerFullResponse)
    .mockImplementation((url, _body, callback) =>
      callback(
        (url === "/rest/test-calculation"
          ? response(200, { id })
          : response(200)) as unknown as Response,
      ),
    );

const sentSaves = () =>
  vi
    .mocked(postToOpenElisServerFullResponse)
    .mock.calls.filter(([url]) => url === "/rest/test-calculation")
    .map(([, body]) => JSON.parse(body as string));

const sentSwitches = () =>
  vi
    .mocked(postToOpenElisServerFullResponse)
    .mock.calls.filter(([url]) =>
      (url as string).includes("activate-test-calculation/"),
    )
    .map(([url, body]) => ({ url, body: JSON.parse(body as string) }));

const submitOf = (container: HTMLElement, index: number) =>
  container.querySelector(`[id="submit_${index}"]`) as HTMLButtonElement;

const save = async (container: HTMLElement, index: number) => {
  await act(async () => {
    fireEvent.submit(submitOf(container, index).closest("form") as Element);
  });
};

const changedSinceRead = (name: string) =>
  messages["reflex.error.changedSinceRead"].replace("{name}", name);

describe("A calculation saves and switches again without a reload (OGC-1821)", () => {
  afterEach(() => {
    cleanup();
    server.rules = null;
    server.stored = null;
    server.failStored = false;
    server.holdStored = false;
    server.arriveStored = null;
    vi.mocked(postToOpenElisServerFullResponse).mockReset();
    vi.mocked(getFromOpenElisServer).mockClear();
    notices.add.mockClear();
  });

  test("switches off a rule made with Add Rule once it is saved", async () => {
    savesAnswerWithId(46);
    server.stored = () => ({
      ...rules()[0],
      id: 46,
      name: "Made here",
      active: true,
      lastupdated: 2000,
    });
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addRule"],
      }),
    );
    await save(container, 2);

    await user.click(screen.getAllByRole("switch")[2]);

    expect(sentSwitches()).toEqual([
      {
        url: "/rest/deactivate-test-calculation/46",
        body: { lastupdated: 2000 },
      },
    ]);
  });

  test("switches a rule made with Add Rule when its stored copy cannot be read", async () => {
    savesAnswerWithId(46);
    server.failStored = true;
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.addRule"],
      }),
    );
    await save(container, 2);

    await user.click(screen.getAllByRole("switch")[2]);

    expect(sentSwitches()).toEqual([
      { url: "/rest/deactivate-test-calculation/46", body: {} },
    ]);
  });

  test("offers Submit again after a save, and saves with the copy that save stored", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({ ...rules()[0], lastupdated: 2000 });
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await save(container, 0);

    expect(submitOf(container, 0)).toBeEnabled();
    await save(container, 0);

    expect(sentSaves()).toHaveLength(2);
    expect(sentSaves()[1]).toMatchObject({ id: 1, lastupdated: 2000 });
  });

  test("saves a rule after a switch with the copy the switch stored", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({ ...rules()[0], active: true, lastupdated: 3000 });
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await user.click(screen.getAllByRole("switch")[0]);

    await save(container, 0);

    expect(sentSwitches()).toEqual([
      {
        url: "/rest/activate-test-calculation/1",
        body: { lastupdated: 1001 },
      },
    ]);
    expect(sentSaves()[0]).toMatchObject({
      id: 1,
      active: true,
      lastupdated: 3000,
    });
  });

  test("takes each operation's stored id, matched by what it says", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({
      ...rules()[0],
      lastupdated: 2000,
      operations: [
        { id: 12, order: 2, type: "INTEGER", value: "2", sampleId: null },
        { id: 10, order: 0, type: "INTEGER", value: "1", sampleId: null },
        { id: 11, order: 1, type: "MATH_FUNCTION", value: "+", sampleId: null },
      ],
    });
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await save(container, 0);

    await save(container, 0);

    expect(sentSaves()[1].operations.map((operation) => operation.id)).toEqual([
      10, 11, 12,
    ]);
  });

  test("keeps each stored operation's own id when an edit makes it read like a later one", async () => {
    savesAnswerWithId(1);
    const storedOperations = [
      { id: 10, order: 0, type: "INTEGER", value: "1", sampleId: null },
      { id: 11, order: 1, type: "MATH_FUNCTION", value: "+", sampleId: null },
      { id: 12, order: 2, type: "INTEGER", value: "5", sampleId: null },
      { id: 13, order: 3, type: "MATH_FUNCTION", value: "-", sampleId: null },
      { id: 14, order: 4, type: "INTEGER", value: "2", sampleId: null },
    ];
    const copies = () =>
      storedOperations.map((operation) => ({ ...operation }));
    server.rules = () => [{ ...rules()[0], operations: copies() }];
    server.stored = () => ({
      ...rules()[0],
      active: true,
      lastupdated: 3000,
      operations: copies(),
    });
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await user.click(
      screen.getByRole("button", {
        name: messages["rulebuilder.label.ruleDetails"],
      }),
    );
    await user.selectOptions(
      container.querySelector('[id="0_1_mathfunction"]') as HTMLSelectElement,
      "-",
    );
    await user.click(screen.getAllByRole("switch")[0]);

    await save(container, 0);

    expect(
      sentSaves()[0].operations.map(({ id, value }) => ({ id, value })),
    ).toEqual([
      { id: 10, value: "1" },
      { id: 11, value: "-" },
      { id: 12, value: "5" },
      { id: 13, value: "-" },
      { id: 14, value: "2" },
    ]);
  });

  test("holds Submit and the switches until a saved rule's stored copy is in", async () => {
    savesAnswerWithId(1);
    server.stored = () => ({ ...rules()[0], lastupdated: 2000 });
    server.holdStored = true;
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    await save(container, 0);

    expect(screen.getAllByRole("switch")[0]).toBeDisabled();
    expect(submitOf(container, 0)).toBeDisabled();

    act(() => server.arriveStored());

    expect(screen.getAllByRole("switch")[0]).toBeEnabled();
    expect(submitOf(container, 0)).toBeEnabled();
  });

  test("says why a save of a rule changed elsewhere is refused", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(
          response(409, {
            messageKey: "reflex.error.changedSinceRead",
            messageArgs: { name: "Rule one" },
          }) as unknown as Response,
        ),
    );
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");

    await save(container, 0);

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: changedSinceRead("Rule one"),
      }),
    );
    expect(submitOf(container, 0)).toBeEnabled();
  });

  test("says why a switch of a rule changed elsewhere is refused, and keeps the page's copy", async () => {
    vi.mocked(postToOpenElisServerFullResponse).mockImplementation(
      (_url, _body, callback) =>
        callback(
          response(409, {
            messageKey: "reflex.error.changedSinceRead",
            messageArgs: { name: "Rule one" },
          }) as unknown as Response,
        ),
    );
    server.stored = () => ({ ...rules()[0], lastupdated: 9000 });
    const user = userEvent.setup();
    const { container } = renderForm();
    await screen.findByDisplayValue("Rule one");
    vi.mocked(getFromOpenElisServer).mockClear();

    await user.click(screen.getAllByRole("switch")[0]);

    expect(notices.add).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: changedSinceRead("Rule one"),
      }),
    );
    expect(screen.getAllByRole("switch")[0]).not.toBeChecked();
    expect(submitOf(container, 0)).toBeEnabled();
    expect(getFromOpenElisServer).not.toHaveBeenCalledWith(
      "/rest/test-calculations?id=1",
      expect.any(Function),
    );
  });
});
