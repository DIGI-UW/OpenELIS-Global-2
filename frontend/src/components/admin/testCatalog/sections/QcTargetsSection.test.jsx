/**
 * QcTargetsSection — OGC-1148.
 *
 * The network seam (Utils) is mocked; behaviour is asserted through the
 * rendered rows and the captured PUT payload, the contract the backend upsert
 * consumes: a level default is added, a lot override links an existing lot,
 * and deactivation is a flag on the row, never a deletion.
 */
import { vi } from "vitest";

const notifications = vi.hoisted(() => ({ add: vi.fn() }));

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

vi.mock("../../../layout/Layout", async () => {
  const React = await import("react");
  return {
    NotificationContext: React.createContext({
      addNotification: (n) => notifications.add(n),
      setNotificationVisible: () => {},
    }),
  };
});

import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import QcTargetsSection from "./QcTargetsSection";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const LOT = {
  id: "lot-1",
  label: "Glucose control LOT-0001",
  lotNumber: "LOT-0001",
  productName: "Glucose control",
  controlLevel: "NORMAL",
  status: "ACTIVE",
};

const EMPTY = {
  testId: "7",
  quantitative: true,
  unit: "mmol/L",
  levels: ["LOW", "NORMAL", "HIGH"],
  targets: [],
  lots: [LOT],
  dictionaryOptions: [],
};

const WITH_NORMAL = {
  ...EMPTY,
  targets: [
    {
      id: "t-1",
      componentId: null,
      controlLevel: "NORMAL",
      qcControlLotId: null,
      expectedValue: 5.5,
      uncertainty: 0.4,
      active: true,
    },
  ],
};

const clone = (o) => JSON.parse(JSON.stringify(o));

const renderSection = () =>
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <QcTargetsSection testId="7" />
      </IntlProvider>
    </MemoryRouter>,
  );

const savedPayload = () =>
  JSON.parse(putToOpenElisServerFullResponse.mock.calls[0][1]);

const load = (payload) =>
  getFromOpenElisServer.mockImplementation((url, cb) => cb(clone(payload)));

beforeEach(() => {
  vi.clearAllMocks();
  load(EMPTY);
  putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
    cb({ status: 200 }),
  );
});

describe("QcTargetsSection", () => {
  it("renders one row per control level with the empty state and the unit", async () => {
    renderSection();
    expect(await screen.findByTestId("qc-target-row-LOW")).toBeVisible();
    expect(screen.getByTestId("qc-target-row-NORMAL")).toBeVisible();
    expect(screen.getByTestId("qc-target-row-HIGH")).toBeVisible();
    expect(screen.getAllByTestId(/qc-target-empty-/)).toHaveLength(3);
    expect(screen.getByTestId("qc-target-row-NORMAL")).toHaveTextContent(
      "mmol/L",
    );
    expect(screen.getByTestId("qc-targets-precedence")).toHaveTextContent(
      messages["admin.testCatalog.qcTargets.helper.precedence"],
    );
  });

  it("adds a level default and saves it as an active target with no lot", async () => {
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-add-NORMAL"));

    fireEvent.change(screen.getByTestId("qc-target-NORMAL-expected"), {
      target: { value: "5.5" },
    });
    fireEvent.change(screen.getByTestId("qc-target-NORMAL-uncertainty"), {
      target: { value: "0.4" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(putToOpenElisServerFullResponse.mock.calls[0][0]).toBe(
      "/rest/test-catalog/tests/7/qc-targets",
    );
    const payload = savedPayload();
    expect(payload.targets).toHaveLength(1);
    expect(payload.targets[0]).toMatchObject({
      id: null,
      controlLevel: "NORMAL",
      qcControlLotId: null,
      expectedValue: 5.5,
      uncertainty: 0.4,
      active: true,
    });
  });

  it("loads the test's QC policy and saves it with the targets (OGC-1200 FR-H1)", async () => {
    load({
      ...WITH_NORMAL,
      policy: { controlRequired: false, controlWhenMissing: "WARN" },
    });
    renderSection();
    const required = await screen.findByTestId("qc-policy-control-required");
    const whenMissing = screen.getByTestId("qc-policy-control-when-missing");
    const explained = screen.getByTestId("qc-policy-control-explained");
    expect(required).toHaveValue("no");
    expect(whenMissing).toBeDisabled();
    expect(explained).toHaveTextContent(
      messages["admin.testCatalog.qc.policy.notRequiredHelp"],
    );
    expect(screen.getByTestId("qc-policy-control")).toHaveTextContent(
      "Always holds the test",
    );

    fireEvent.change(required, { target: { value: "yes" } });
    expect(
      await screen.findByTestId("qc-policy-control-when-missing"),
    ).toBeEnabled();
    expect(screen.getByTestId("qc-policy-control-explained")).toHaveTextContent(
      messages["admin.testCatalog.qc.policy.warnHelp"],
    );
    fireEvent.change(screen.getByTestId("qc-policy-control-when-missing"), {
      target: { value: "HOLD" },
    });
    expect(screen.getByTestId("qc-policy-control-explained")).toHaveTextContent(
      messages["admin.testCatalog.qc.policy.holdHelp"],
    );
    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().policy).toEqual({
      controlRequired: true,
      controlWhenMissing: "HOLD",
      blankRequired: false,
      blankWhenMissing: "WARN",
      blankWhenFails: "HOLD",
      duplicateRequired: false,
      duplicateWhenMissing: "WARN",
      duplicateWhenFails: "HOLD",
      blankCeiling: "",
      rpdLimit: "",
      placement: {
        blanksAtStart: 0,
        blankEvery: null,
        controlsAtStart: [],
        controlsAtEnd: [],
        controlEvery: null,
        controlEveryLevel: null,
        duplicateEvery: null,
        duplicatePick: "EVERY_NTH",
      },
      instrumentRequired: false,
    });
    expect(savedPayload().targets).toHaveLength(1);
  });

  it("loads whether a result needs its instrument named and saves the change with the policy (OGC-1015 FR-F3)", async () => {
    load({
      ...WITH_NORMAL,
      policy: { controlRequired: false, instrumentRequired: true },
    });
    renderSection();
    const instrument = await screen.findByLabelText(
      messages["admin.testCatalog.qc.policy.instrumentRequired"],
    );
    expect(instrument).toBeChecked();
    expect(screen.getByTestId("qc-policy")).toHaveTextContent(
      messages["admin.testCatalog.qc.policy.instrumentRequiredHelp"],
    );

    fireEvent.click(instrument);
    expect(instrument).not.toBeChecked();
    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().policy.instrumentRequired).toBe(false);
  });

  it("saves a test as recording its instrument once the box is ticked (OGC-1015 FR-F3)", async () => {
    load({ ...WITH_NORMAL, policy: { controlRequired: false } });
    renderSection();
    const instrument = await screen.findByLabelText(
      messages["admin.testCatalog.qc.policy.instrumentRequired"],
    );
    expect(instrument).not.toBeChecked();

    fireEvent.click(instrument);
    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().policy.instrumentRequired).toBe(true);
  });

  it("sets what a run needs of blanks and duplicates, with the blank ceiling and RPD limit (OGC-1200 FR-H1)", async () => {
    load({
      ...EMPTY,
      policy: {
        controlRequired: false,
        controlWhenMissing: "WARN",
        blankRequired: false,
        blankWhenMissing: "WARN",
        blankWhenFails: "HOLD",
        duplicateRequired: false,
        duplicateWhenMissing: "WARN",
        duplicateWhenFails: "HOLD",
        blankCeiling: "0.5",
        rpdLimit: "",
      },
    });
    renderSection();
    const blankRequired = await screen.findByTestId("qc-policy-blank-required");
    expect(
      screen.getByLabelText("Duplicate: When it fails", { selector: "select" }),
    ).toBe(screen.getByTestId("qc-policy-duplicate-when-fails"));
    expect(screen.getByTestId("qc-policy-blank-when-missing")).toBeDisabled();
    expect(screen.getByTestId("qc-policy-blank-limit")).toHaveValue("0.5");

    fireEvent.change(blankRequired, { target: { value: "yes" } });
    fireEvent.change(screen.getByTestId("qc-policy-blank-when-missing"), {
      target: { value: "HOLD" },
    });
    fireEvent.change(screen.getByTestId("qc-policy-duplicate-when-fails"), {
      target: { value: "WARN" },
    });
    fireEvent.change(screen.getByTestId("qc-policy-duplicate-limit"), {
      target: { value: "15" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().policy).toMatchObject({
      blankRequired: true,
      blankWhenMissing: "HOLD",
      duplicateWhenFails: "WARN",
      blankCeiling: "0.5",
      rpdLimit: "15",
    });
  });

  it("loads the placement rules and saves them with the policy (OGC-1200 FR-I1)", async () => {
    load({
      ...EMPTY,
      policy: {
        controlRequired: true,
        controlWhenMissing: "WARN",
        placement: {
          blanksAtStart: 1,
          blankEvery: null,
          controlsAtStart: ["LOW", "NORMAL"],
          controlsAtEnd: ["NORMAL"],
          controlEvery: null,
          controlEveryLevel: null,
          duplicateEvery: 10,
          duplicatePick: "EVERY_NTH",
        },
      },
    });
    renderSection();
    expect(await screen.findByTestId("qc-placement-blanks-start")).toHaveValue(
      1,
    );
    expect(screen.getByTestId("qc-placement-preview")).toHaveTextContent(
      "48 positions",
    );
    fireEvent.change(screen.getByTestId("qc-placement-blank-every"), {
      target: { value: "20" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().policy.placement).toEqual({
      blanksAtStart: 1,
      blankEvery: 20,
      controlsAtStart: ["LOW", "NORMAL"],
      controlsAtEnd: ["NORMAL"],
      controlEvery: null,
      controlEveryLevel: null,
      duplicateEvery: 10,
      duplicatePick: "EVERY_NTH",
    });
  });

  it("sends empty placement rules for a test that has none", async () => {
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().policy.placement).toMatchObject({
      blanksAtStart: 0,
      controlsAtStart: [],
      controlsAtEnd: [],
      duplicatePick: "EVERY_NTH",
    });
  });

  it("refuses to save a repeating control without a level, and says why", async () => {
    renderSection();
    fireEvent.change(await screen.findByTestId("qc-placement-control-every"), {
      target: { value: "10" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(notifications.add).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["error.testCatalog.qc.placement.repeatingControl"],
      }),
    );
  });

  it("refuses more than 20 blanks at the start", async () => {
    renderSection();
    fireEvent.change(await screen.findByTestId("qc-placement-blanks-start"), {
      target: { value: "21" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(notifications.add).toHaveBeenCalledWith(
      expect.objectContaining({
        message: messages["error.testCatalog.qc.placement.blanksAtStart"],
      }),
    );
  });

  it("shows a stored Hold policy as it is", async () => {
    load({
      ...EMPTY,
      policy: { controlRequired: true, controlWhenMissing: "HOLD" },
    });
    renderSection();
    expect(await screen.findByTestId("qc-policy-control-required")).toHaveValue(
      "yes",
    );
    expect(screen.getByTestId("qc-policy-control-when-missing")).toHaveValue(
      "HOLD",
    );
  });

  it("refuses to save a quantitative target without both numbers", async () => {
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-add-LOW"));
    fireEvent.change(screen.getByTestId("qc-target-LOW-expected"), {
      target: { value: "2" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  /** OGC-1461: a server error is put in words; a refusal's reason is shown. */
  it("shows a readable message for a failed save, never the server JSON", async () => {
    const respond = (status, text) =>
      putToOpenElisServerFullResponse.mockImplementationOnce((url, body, cb) =>
        cb({ status, text: () => Promise.resolve(text) }),
      );
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-add-LOW"));
    fireEvent.change(screen.getByTestId("qc-target-LOW-expected"), {
      target: { value: "5" },
    });
    fireEvent.change(screen.getByTestId("qc-target-LOW-uncertainty"), {
      target: { value: "1" },
    });

    respond(500, '{"timestamp":"2026-10-13","status":500,"error":"Boom"}');
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(notifications.add).toHaveBeenLastCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["server.error.msg"],
        }),
      ),
    );
    expect(screen.getByTestId("qc-target-LOW-expected")).toHaveValue(5);

    respond(422, "Only one active target per control level and lot");
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(notifications.add).toHaveBeenLastCalledWith(
        expect.objectContaining({
          kind: "error",
          message: "Only one active target per control level and lot",
        }),
      ),
    );

    respond(422, '"An active target already exists for that control level"');
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(notifications.add).toHaveBeenLastCalledWith(
        expect.objectContaining({
          kind: "error",
          message: "An active target already exists for that control level",
        }),
      ),
    );
  });

  it("links an existing lot as an override and keeps the level default", async () => {
    load(WITH_NORMAL);
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-edit-NORMAL"));
    fireEvent.click(screen.getByTestId("qc-override-start-NORMAL"));

    const lotBox = screen.getByRole("combobox", {
      name: messages["admin.testCatalog.qcTargets.lot.label"],
    });
    fireEvent.click(lotBox);
    fireEvent.click(await screen.findByText("Glucose control LOT-0001"));
    fireEvent.change(screen.getByTestId("qc-override-expected-NORMAL"), {
      target: { value: "5.9" },
    });
    fireEvent.change(screen.getByTestId("qc-override-uncertainty-NORMAL"), {
      target: { value: "0.3" },
    });
    fireEvent.click(screen.getByTestId("qc-override-add-NORMAL"));

    expect(screen.getByTestId("qc-target-overrides-NORMAL")).toHaveTextContent(
      "Glucose control LOT-0001",
    );

    fireEvent.click(screen.getByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    const payload = savedPayload();
    expect(payload.targets).toHaveLength(2);
    expect(payload.targets[0]).toMatchObject({
      id: "t-1",
      qcControlLotId: null,
    });
    expect(payload.targets[1]).toMatchObject({
      controlLevel: "NORMAL",
      qcControlLotId: "lot-1",
      expectedValue: 5.9,
      uncertainty: 0.3,
      active: true,
    });
  });

  it("deactivates a target as a flag and hides it until 'Show deactivated'", async () => {
    load(WITH_NORMAL);
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-toggle-NORMAL"));

    // Hidden by default once deactivated; the empty state returns.
    expect(screen.getByTestId("qc-target-empty-NORMAL")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("switch"));
    expect(screen.getByTestId("qc-target-summary-NORMAL")).toHaveTextContent(
      "5.5",
    );
    expect(screen.getByTestId("qc-target-toggle-NORMAL")).toHaveTextContent(
      messages["admin.testCatalog.qcTargets.reactivate"],
    );

    fireEvent.click(screen.getByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().targets[0]).toMatchObject({
      id: "t-1",
      active: false,
    });
  });

  /** OGC-1462: a row switched off before it was filled is not sent. */
  it("does not send a new row that was switched off before it was filled", async () => {
    load(WITH_NORMAL);
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-add-HIGH"));
    fireEvent.click(screen.getByTestId("qc-target-toggle-HIGH"));

    fireEvent.click(screen.getByTestId("qc-targets-save"));

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().targets.map((t) => t.controlLevel)).toEqual([
      "NORMAL",
    ]);
  });

  it("offers the expected outcome for a qualitative test", async () => {
    load({
      ...EMPTY,
      quantitative: false,
      unit: "",
      dictionaryOptions: [
        { id: "500", name: "Positive" },
        { id: "501", name: "Negative" },
      ],
    });
    renderSection();
    fireEvent.click(await screen.findByTestId("qc-target-add-HIGH"));
    fireEvent.change(screen.getByTestId("qc-target-HIGH-outcome"), {
      target: { value: "500" },
    });
    fireEvent.click(screen.getByTestId("qc-targets-save"));
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(savedPayload().targets[0]).toMatchObject({
      controlLevel: "HIGH",
      expectedDictResultId: "500",
      expectedValue: null,
      uncertainty: null,
    });
  });
});
