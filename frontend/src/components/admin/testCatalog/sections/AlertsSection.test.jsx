/**
 * AlertsSection — OGC-949 / OGC-994..997.
 *
 * Per-test alert rules table with trigger/channels/ack/enable columns, plus the
 * Add Rule affordance. Covers render with rules, empty state, error state, and
 * the Add Rule button. OGC-1506 FR-E9: rules are turned off, never deleted;
 * turned-off rules stay hidden until "Show inactive rules" is on.
 */

// ========== MOCKS (before imports) ==========
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
  deleteFromOpenElisServer: vi.fn(),
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import AlertsSection from "./AlertsSection";
import {
  deleteFromOpenElisServer,
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const RULES = [
  {
    id: "rule-1",
    testId: "42",
    name: "Critical SMS",
    enabled: true,
    triggerType: "CRITICAL",
    triggerValue: null,
    notifySms: true,
    notifyEmail: false,
    acknowledgmentRequired: true,
  },
  {
    id: "rule-2",
    testId: "42",
    name: "Positive Email",
    enabled: false,
    triggerType: "SPECIFIC_VALUE",
    triggerValue: "Positive",
    notifySms: false,
    notifyEmail: true,
    acknowledgmentRequired: false,
  },
];

const showInactive = () =>
  fireEvent.click(
    screen.getByRole("switch", {
      name: messages["label.testCatalog.alerts.showInactive"],
    }),
  );

const renderSection = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AlertsSection testId="42" />
    </IntlProvider>,
  );

beforeEach(() => {
  vi.clearAllMocks();
});

describe("AlertsSection", () => {
  it("lists alert rules with trigger and channels", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb(RULES));
    renderSection();

    expect(await screen.findByText("Critical SMS")).toBeInTheDocument();
    // Trigger tag uses the localized label (scoped to the row — the closed
    // Add/Edit modal also mounts radio labels with the same text).
    const row1 = screen.getByTestId("alert-row-rule-1");
    expect(
      within(row1).getByText(
        messages["label.testCatalog.alerts.trigger.CRITICAL"],
      ),
    ).toBeInTheDocument();
    showInactive();
    const row2 = await screen.findByTestId("alert-row-rule-2");
    expect(
      within(row2).getByText(/Specific Value: Positive/),
    ).toBeInTheDocument();
    // Per-row enable toggles render.
    expect(document.getElementById("enabled-rule-1")).toBeInTheDocument();
  });

  it("hides a turned-off rule until Show inactive rules is on", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb(RULES));
    renderSection();
    await screen.findByText("Critical SMS");

    expect(screen.queryByTestId("alert-row-rule-2")).toBeNull();
    expect(screen.queryByText("Positive Email")).toBeNull();

    showInactive();
    const row2 = await screen.findByTestId("alert-row-rule-2");
    expect(
      within(row2).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOn"],
      }),
    ).toBeInTheDocument();
    expect(screen.getByTestId("alert-row-rule-1")).toBeInTheDocument();

    showInactive();
    await waitFor(() =>
      expect(screen.queryByTestId("alert-row-rule-2")).toBeNull(),
    );
  });

  /**
   * OGC-1506 FR-E2: a rule saved before rules had an instruction to the patient
   * is not turned back on to message the patient without one.
   */
  it("asks for an instruction to the patient before turning such a rule on", async () => {
    const scrolled = vi.spyOn(Element.prototype, "scrollIntoView");
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb([
        {
          ...RULES[1],
          id: "rule-3",
          name: "Patient Email",
          notifyPatient: true,
          patientInstruction: null,
          version: "7",
        },
      ]),
    );
    renderSection();
    showInactive();
    const row = await screen.findByTestId("alert-row-rule-3");

    fireEvent.click(
      within(row).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOn"],
      }),
    );

    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(
      await screen.findByText(
        messages["label.testCatalog.alerts.instructionNeededToTurnOn"].replace(
          "{name}",
          "Patient Email",
        ),
      ),
    ).toBeInTheDocument();
    expect(scrolled).toHaveBeenCalledWith({ block: "center" });
    scrolled.mockRestore();
  });

  it("does not call a disabled rule Enabled beside its switch", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb(RULES));
    renderSection();
    await screen.findByText("Critical SMS");
    showInactive();
    await screen.findByText("Positive Email");

    const disabled = document.getElementById("enabled-rule-2");
    expect(disabled).toHaveAttribute("aria-checked", "false");
    expect(disabled).toHaveAccessibleName(
      messages["label.testCatalog.alerts.col.enabled"],
    );
    expect(
      within(screen.getByTestId("alert-row-rule-2")).queryByText(
        messages["label.testCatalog.alerts.col.enabled"],
      ),
    ).toBeNull();
  });

  it("shows the empty state when no rules exist", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb([]));
    renderSection();
    expect(
      await screen.findByText(messages["label.testCatalog.alerts.empty"]),
    ).toBeInTheDocument();
  });

  it("says every rule is turned off rather than that none exist", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb([RULES[1]]));
    renderSection();
    expect(
      await screen.findByText(messages["label.testCatalog.alerts.allInactive"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["label.testCatalog.alerts.empty"]),
    ).toBeNull();

    showInactive();
    expect(await screen.findByText("Positive Email")).toBeInTheDocument();
    expect(
      screen.queryByText(messages["label.testCatalog.alerts.allInactive"]),
    ).toBeNull();
  });

  it("shows an error state when the fetch fails", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb(undefined));
    renderSection();
    expect(
      await screen.findByText(messages["label.testCatalog.alerts.loadError"]),
    ).toBeInTheDocument();
  });

  it("renders the Add Rule button", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb([]));
    renderSection();
    expect(await screen.findByTestId("add-rule-button")).toBeInTheDocument();
  });

  /** OGC-1463: each toggle sends the version the server last returned. */
  it("sends the rule's version and takes the new one from the answer", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb([{ ...RULES[0], version: "v1" }]),
    );
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 200,
        json: () =>
          Promise.resolve({
            ...RULES[0],
            enabled: JSON.parse(body).enabled,
            version: JSON.parse(body).version === "v1" ? "v2" : "v3",
          }),
      }),
    );
    renderSection();
    await screen.findByText("Critical SMS");
    showInactive();
    const toggle = await waitFor(() => {
      const el = document.getElementById("enabled-rule-1");
      expect(el).not.toBeNull();
      return el;
    });

    fireEvent.click(toggle);
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    await waitFor(() =>
      expect(toggle).toHaveAttribute("aria-checked", "false"),
    );
    fireEvent.click(toggle);
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(2),
    );

    const versions = putToOpenElisServerFullResponse.mock.calls.map(
      ([, body]) => JSON.parse(body).version,
    );
    expect(versions).toEqual(["v1", "v2"]);
  });

  it("says so when a toggle is refused as stale", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb([{ ...RULES[0], version: "v1" }]),
    );
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 409,
        json: () => Promise.resolve({ conflict: "stale", version: "v9" }),
      }),
    );
    renderSection();
    await screen.findByText("Critical SMS");

    fireEvent.click(document.getElementById("enabled-rule-1"));

    expect(await screen.findByTestId("alerts-stale-save")).toHaveTextContent(
      messages["error.staleSave.section"],
    );
  });

  /**
   * OGC-1506 FR-F4: the Patient messages setting stays mounted while the rules
   * reload, so a save in flight is not overwritten by a fresh read.
   */
  it("keeps the Patient messages setting on screen while the rules reload", async () => {
    let rulesReads = 0;
    let finishReload;
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.endsWith("/patient-messages")) {
        cb({ testId: "42", patientMessages: "BY_DEFAULT" });
        return;
      }
      if (url.endsWith("/alerts")) {
        rulesReads += 1;
        if (rulesReads > 1) {
          finishReload = () => cb([{ ...RULES[0], version: "v9" }]);
          return;
        }
      }
      cb([{ ...RULES[0], version: "v1" }]);
    });
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 409,
        json: () => Promise.resolve({ conflict: "stale", version: "v9" }),
      }),
    );
    renderSection();
    await screen.findByText("Critical SMS");
    fireEvent.click(document.getElementById("enabled-rule-1"));
    const stale = await screen.findByTestId("alerts-stale-save");

    fireEvent.click(
      within(stale).getByRole("button", {
        name: messages["label.results.refresh"],
      }),
    );

    expect(await screen.findByTestId("alerts-skeleton")).toBeInTheDocument();
    expect(document.getElementById("test-patient-messages")).toHaveValue(
      "BY_DEFAULT",
    );
    finishReload();
    await screen.findByText("Critical SMS");
    const settingReads = getFromOpenElisServer.mock.calls.filter(([url]) =>
      url.endsWith("/patient-messages"),
    );
    expect(settingReads).toHaveLength(1);
  });

  it("offers Turn off rule instead of Delete, and a turned-off rule leaves the list saying where it went", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb([{ ...RULES[0], version: "v1" }]),
    );
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 200,
        json: () =>
          Promise.resolve({ ...RULES[0], enabled: false, version: "v2" }),
      }),
    );
    renderSection();
    const row = await screen.findByTestId("alert-row-rule-1");

    expect(screen.queryByTestId("delete-alert-rule-1")).toBeNull();
    expect(within(row).queryByRole("button", { name: /Delete/ })).toBeNull();

    fireEvent.click(
      within(row).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOff"],
      }),
    );

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    const [url, body] = putToOpenElisServerFullResponse.mock.calls[0];
    expect(url).toBe("/rest/test-catalog/42/alerts/rule-1");
    expect(JSON.parse(body)).toMatchObject({
      name: "Critical SMS",
      triggerType: "CRITICAL",
      notifySms: true,
      acknowledgmentRequired: true,
      enabled: false,
      version: "v1",
    });
    expect(deleteFromOpenElisServer).not.toHaveBeenCalled();
    expect(
      await screen.findByText(
        messages["label.testCatalog.alerts.turnedOff"].replace(
          "{name}",
          "Critical SMS",
        ),
      ),
    ).toBeInTheDocument();
    await waitFor(() =>
      expect(screen.queryByTestId("alert-row-rule-1")).toBeNull(),
    );

    showInactive();
    const offRow = await screen.findByTestId("alert-row-rule-1");
    expect(
      within(offRow).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOn"],
      }),
    ).toBeInTheDocument();
  });

  it("turns an inactive rule back on from Show inactive rules", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb([{ ...RULES[1], version: "v5" }]),
    );
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 200,
        json: () =>
          Promise.resolve({ ...RULES[1], enabled: true, version: "v6" }),
      }),
    );
    renderSection();
    await screen.findByText(messages["label.testCatalog.alerts.allInactive"]);
    showInactive();
    const row = await screen.findByTestId("alert-row-rule-2");

    fireEvent.click(
      within(row).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOn"],
      }),
    );

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(
      JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1]),
    ).toMatchObject({ enabled: true, version: "v5", triggerValue: "Positive" });
    expect(
      await within(row).findByRole("button", {
        name: messages["label.testCatalog.alerts.turnOff"],
      }),
    ).toBeInTheDocument();
    showInactive();
    expect(screen.getByTestId("alert-row-rule-2")).toBeInTheDocument();
  });

  /**
   * A rule outlives its specimen's link to the test (rules are never deleted):
   * the list names that, rather than printing the specimen's id, and a Turn on
   * the server refuses says what a rule that is on must watch.
   */
  it("names a specimen the test no longer runs on, and explains a refused Turn on", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.endsWith("/sample-types")) cb([{ id: "30", value: "Serum" }]);
      else if (url.endsWith("/components")) cb([]);
      else
        cb([
          { ...RULES[1], sampleTypeId: "44", version: "v5" },
          { ...RULES[0], id: "rule-3", sampleTypeId: "30" },
        ]);
    });
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({ status: 400, json: () => Promise.resolve({ status: 400 }) }),
    );
    renderSection();
    const onRow = await screen.findByTestId("alert-row-rule-3");
    expect(within(onRow).getByText("Serum")).toBeInTheDocument();
    showInactive();
    const goneRow = await screen.findByTestId("alert-row-rule-2");
    expect(
      within(goneRow).getByText(
        messages["label.testCatalog.alerts.scope.sampleTypeGone"],
      ),
    ).toBeInTheDocument();
    expect(within(goneRow).queryByText("44")).toBeNull();

    fireEvent.click(
      within(goneRow).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOn"],
      }),
    );

    expect(
      await screen.findByText(messages["label.testCatalog.alerts.saveRefused"]),
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("alert-row-rule-2")).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOn"],
      }),
    ).toBeInTheDocument();
  });

  it("never calls a sample type gone when the sample types could not be read", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.endsWith("/sample-types")) cb(undefined);
      else if (url.endsWith("/components")) cb([]);
      else cb([{ ...RULES[0], sampleTypeId: "30" }]);
    });
    renderSection();
    const row = await screen.findByTestId("alert-row-rule-1");

    expect(
      within(row).queryByText(
        messages["label.testCatalog.alerts.scope.sampleTypeGone"],
      ),
    ).toBeNull();
  });

  it("keeps the rule on and says so when Turn off rule is refused as stale", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) =>
      cb([{ ...RULES[0], version: "v1" }]),
    );
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        status: 409,
        json: () => Promise.resolve({ conflict: "stale", version: "v9" }),
      }),
    );
    renderSection();
    const row = await screen.findByTestId("alert-row-rule-1");

    fireEvent.click(
      within(row).getByRole("button", {
        name: messages["label.testCatalog.alerts.turnOff"],
      }),
    );

    expect(await screen.findByTestId("alerts-stale-save")).toHaveTextContent(
      messages["error.staleSave.section"],
    );
    expect(screen.getByTestId("alert-row-rule-1")).toBeInTheDocument();
    expect(
      screen.queryByText(
        messages["label.testCatalog.alerts.turnedOff"].replace(
          "{name}",
          "Critical SMS",
        ),
      ),
    ).toBeNull();
  });
});
