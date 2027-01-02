/**
 * Regression tests for Issue #5625:
 * - MarkAsLostModal and CancelReferralModal display SampleItemDTO details
 *   (typeOfSample, referralTests[].organizationName, referralTests[].testName)
 *   and apply the action across all referralTests on multi-test specimens
 *   with idempotent retry on partial failure.
 * - ShipmentDashboard Unassigned Samples search matches accessionNumber,
 *   typeOfSample, referralTests[].testName, and referralTests[].organizationName.
 */
import React from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import ShipmentDashboard from "../ShipmentDashboard";
import MarkAsLostModal from "../MarkAsLostModal";
import CancelReferralModal from "../CancelReferralModal";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    putToOpenElisServerFullResponse: vi.fn(),
  };
});

vi.mock("../ShipmentNavigation", () => ({ default: () => null }));

const addNotification = vi.fn();

const wrapWithProviders = (ui, initialPath = "/SampleShipment/unassigned") =>
  render(
    <MemoryRouter initialEntries={[initialPath]}>
      <NotificationContext.Provider value={{ addNotification }}>
        <IntlProvider locale="en" messages={messages}>
          {ui}
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

const MULTI_TEST_SPECIMEN = {
  sampleItemId: "101",
  accessionNumber: "DEV0126000000101",
  typeOfSample: "Serum",
  destinationFacilityId: "7",
  collectionDate: "2026-12-01T08:30:00",
  referralTests: [
    {
      referralId: "ref-101",
      testName: "HIV Viral Load",
      organizationName: "Institut Pasteur",
      status: "ACTIVE",
    },
    {
      referralId: "ref-102",
      testName: "CD4 Count",
      organizationName: "Institut Pasteur",
      status: "ACTIVE",
    },
  ],
};

const SECOND_SPECIMEN = {
  sampleItemId: "202",
  accessionNumber: "DEV0126000000202",
  typeOfSample: "Plasma",
  destinationFacilityId: "8",
  collectionDate: "2026-12-02T09:15:00",
  referralTests: [
    {
      referralId: "ref-201",
      testName: "Hepatitis B Surface Antigen",
      organizationName: "CAMES MAN",
      status: "ACTIVE",
    },
    {
      referralId: "ref-202",
      testName: "TB Culture",
      organizationName: "Central Reference Lab",
      status: "ACTIVE",
    },
  ],
};

describe("Unassigned Samples modals and search (Issue #5625)", () => {
  beforeEach(() => {
    addNotification.mockReset();
    getFromOpenElisServer.mockReset();
    putToOpenElisServerFullResponse.mockReset();
  });

  it("MarkAsLostModal displays deduplicated SampleItemDTO details and marks all referralTests lost", async () => {
    putToOpenElisServerFullResponse.mockImplementation((_url, _body, cb) => {
      cb({ ok: true, text: async () => "" });
    });
    const onSuccess = vi.fn();
    const onClose = vi.fn();

    wrapWithProviders(
      <MarkAsLostModal
        open={true}
        onClose={onClose}
        sample={MULTI_TEST_SPECIMEN}
        onSuccess={onSuccess}
      />,
    );

    expect(screen.getByText("DEV0126000000101")).toBeInTheDocument();
    expect(screen.getByText("Serum")).toBeInTheDocument();
    expect(screen.getByText("Institut Pasteur")).toBeInTheDocument();
    expect(screen.getByText("HIV Viral Load, CD4 Count")).toBeInTheDocument();

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.markAsLost.reason"]),
      "Tube damaged before packing",
    );
    await userEvent.click(
      screen.getByRole("button", {
        name: new RegExp(messages["shipment.action.markAsLost"], "i"),
      }),
    );

    await vi.waitFor(() => {
      expect(onSuccess).toHaveBeenCalledTimes(1);
    });
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(2);
    expect(putToOpenElisServerFullResponse).toHaveBeenNthCalledWith(
      1,
      "/rest/unassigned-sample/ref-101/mark-lost",
      JSON.stringify({ reason: "Tube damaged before packing" }),
      expect.any(Function),
    );
    expect(putToOpenElisServerFullResponse).toHaveBeenNthCalledWith(
      2,
      "/rest/unassigned-sample/ref-102/mark-lost",
      JSON.stringify({ reason: "Tube damaged before packing" }),
      expect.any(Function),
    );
  });

  it("CancelReferralModal displays multiple organizations and cancels every referralTest on the specimen", async () => {
    putToOpenElisServerFullResponse.mockImplementation((_url, _body, cb) => {
      cb({ ok: true, text: async () => "" });
    });
    const onSuccess = vi.fn();
    const onClose = vi.fn();

    wrapWithProviders(
      <CancelReferralModal
        open={true}
        onClose={onClose}
        sample={SECOND_SPECIMEN}
        onSuccess={onSuccess}
      />,
    );

    expect(screen.getByText("DEV0126000000202")).toBeInTheDocument();
    expect(screen.getByText("Plasma")).toBeInTheDocument();
    expect(
      screen.getByText("CAMES MAN, Central Reference Lab"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Hepatitis B Surface Antigen, TB Culture"),
    ).toBeInTheDocument();

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.cancelReferral.reason"]),
      "Clinician withdrew referral order",
    );
    await userEvent.click(
      screen.getByRole("button", {
        name: new RegExp(messages["shipment.action.cancelReferral"], "i"),
      }),
    );

    await vi.waitFor(() => {
      expect(onSuccess).toHaveBeenCalledTimes(1);
    });
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(2);
    expect(putToOpenElisServerFullResponse).toHaveBeenNthCalledWith(
      1,
      "/rest/unassigned-sample/ref-201/cancel",
      JSON.stringify({ reason: "Clinician withdrew referral order" }),
      expect.any(Function),
    );
    expect(putToOpenElisServerFullResponse).toHaveBeenNthCalledWith(
      2,
      "/rest/unassigned-sample/ref-202/cancel",
      JSON.stringify({ reason: "Clinician withdrew referral order" }),
      expect.any(Function),
    );
  });

  it("keeps modal open on partial failure and retries only remaining referrals", async () => {
    let failSecond = true;
    putToOpenElisServerFullResponse.mockImplementation((url, _body, cb) => {
      if (url.includes("ref-102") && failSecond) {
        cb({ ok: false, text: async () => "Temporary server failure" });
        return;
      }
      cb({ ok: true, text: async () => "" });
    });

    const onSuccess = vi.fn();
    const onClose = vi.fn();

    wrapWithProviders(
      <MarkAsLostModal
        open={true}
        onClose={onClose}
        sample={MULTI_TEST_SPECIMEN}
        onSuccess={onSuccess}
      />,
    );

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.markAsLost.reason"]),
      "Lost in cold room",
    );
    const submitBtn = screen.getByRole("button", {
      name: new RegExp(messages["shipment.action.markAsLost"], "i"),
    });
    await userEvent.click(submitBtn);

    expect(
      await screen.findByText("Temporary server failure"),
    ).toBeInTheDocument();
    expect(onSuccess).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(2);

    // Retry succeeds and sends ONLY ref-102 without re-sending ref-101
    failSecond = false;
    putToOpenElisServerFullResponse.mockClear();
    await userEvent.click(submitBtn);

    await vi.waitFor(() => {
      expect(onSuccess).toHaveBeenCalledTimes(1);
    });
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/unassigned-sample/ref-102/mark-lost",
      JSON.stringify({ reason: "Lost in cold room" }),
      expect.any(Function),
    );
  });

  it("falls back cleanly to legacy flat fields or '-' when referralTests is absent", async () => {
    putToOpenElisServerFullResponse.mockImplementation((_url, _body, cb) => {
      cb({ ok: true, text: async () => "" });
    });
    const onSuccess = vi.fn();

    wrapWithProviders(
      <MarkAsLostModal
        open={true}
        onClose={vi.fn()}
        sample={{
          accessionNumber: "LEG-009",
          destinationFacilityName: "Legacy Regional Lab",
          referralTestName: "Malaria Microscopy",
          referralId: "ref-legacy-9",
        }}
        onSuccess={onSuccess}
      />,
    );

    expect(screen.getByText("Legacy Regional Lab")).toBeInTheDocument();
    expect(screen.getByText("Malaria Microscopy")).toBeInTheDocument();

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.markAsLost.reason"]),
      "Legacy specimen lost",
    );
    await userEvent.click(
      screen.getByRole("button", {
        name: new RegExp(messages["shipment.action.markAsLost"], "i"),
      }),
    );

    await vi.waitFor(() => {
      expect(onSuccess).toHaveBeenCalledTimes(1);
    });
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/unassigned-sample/ref-legacy-9/mark-lost",
      JSON.stringify({ reason: "Legacy specimen lost" }),
      expect.any(Function),
    );
  });

  it("shows noReferralId error and displays '-' placeholders when specimen has no referralTests", async () => {
    wrapWithProviders(
      <CancelReferralModal
        open={true}
        onClose={vi.fn()}
        sample={{ accessionNumber: "EMPTY-001", referralTests: [] }}
        onSuccess={vi.fn()}
      />,
    );

    expect(screen.getAllByText("-").length).toBeGreaterThanOrEqual(2);

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.cancelReferral.reason"]),
      "No active referrals",
    );
    await userEvent.click(
      screen.getByRole("button", {
        name: new RegExp(messages["shipment.action.cancelReferral"], "i"),
      }),
    );

    expect(
      await screen.findByText(messages["shipment.error.noReferralId"]),
    ).toBeInTheDocument();
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  it("shows each sample's referral status on Unassigned Samples", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/shipping-box/statistics") return callback({});
      if (url === "/rest/unassigned-sample/items")
        return callback([
          {
            ...SECOND_SPECIMEN,
            referralTests: [
              { ...SECOND_SPECIMEN.referralTests[0], status: "DRAFT" },
              { ...SECOND_SPECIMEN.referralTests[1], status: "REQUESTED" },
            ],
          },
        ]);
      return callback([]);
    });

    wrapWithProviders(<ShipmentDashboard />, "/SampleShipment/unassigned");

    const row = (await screen.findByText("DEV0126000000202")).closest("tr");
    expect(
      screen.getByRole("columnheader", { name: "Referral status" }),
    ).toBeInTheDocument();
    expect(row).toHaveTextContent(
      `${messages["referral.status.draft"]}, ${messages["referral.status.requested"]}`,
    );
  });

  it("filters Unassigned Samples by accessionNumber, typeOfSample, testName, and organizationName", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/shipping-box/statistics") return callback({});
      if (url === "/rest/unassigned-sample/items")
        return callback([MULTI_TEST_SPECIMEN, SECOND_SPECIMEN]);
      return callback([]);
    });

    wrapWithProviders(<ShipmentDashboard />, "/SampleShipment/unassigned");

    expect(await screen.findByText("DEV0126000000101")).toBeInTheDocument();
    expect(screen.getByText("DEV0126000000202")).toBeInTheDocument();

    const searchBoxes = screen.getAllByRole("searchbox");
    const unassignedSearch = searchBoxes[searchBoxes.length - 1];

    // 1. Filter by second referral test name on specimen 1
    await userEvent.clear(unassignedSearch);
    await userEvent.type(unassignedSearch, "cd4 count");
    expect(screen.getByText("DEV0126000000101")).toBeInTheDocument();
    expect(screen.queryByText("DEV0126000000202")).not.toBeInTheDocument();

    // 2. Filter by sample type (typeOfSample) on specimen 2
    await userEvent.clear(unassignedSearch);
    await userEvent.type(unassignedSearch, "plasma");
    expect(screen.getByText("DEV0126000000202")).toBeInTheDocument();
    expect(screen.queryByText("DEV0126000000101")).not.toBeInTheDocument();

    // 3. Filter by destination facility (referralTests[].organizationName)
    await userEvent.clear(unassignedSearch);
    await userEvent.type(unassignedSearch, "cames man");
    expect(screen.getByText("DEV0126000000202")).toBeInTheDocument();
    expect(screen.queryByText("DEV0126000000101")).not.toBeInTheDocument();

    // 4. Clearing search restores all rows
    await userEvent.clear(unassignedSearch);
    expect(screen.getByText("DEV0126000000101")).toBeInTheDocument();
    expect(screen.getByText("DEV0126000000202")).toBeInTheDocument();
  });

  it("reloads Unassigned Samples on close after partial Mark as Lost failure and only submits remaining referral on reopen", async () => {
    const serverLostIds = new Set();
    let failSecond = true;

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/shipping-box/statistics") return callback({});
      if (url === "/rest/unassigned-sample/items") {
        const activeTests = MULTI_TEST_SPECIMEN.referralTests.filter(
          (t) => !serverLostIds.has(t.referralId),
        );
        return callback(
          activeTests.length > 0
            ? [{ ...MULTI_TEST_SPECIMEN, referralTests: activeTests }]
            : [],
        );
      }
      return callback([]);
    });

    putToOpenElisServerFullResponse.mockImplementation((url, _body, cb) => {
      if (url.includes("ref-102") && failSecond) {
        cb({ ok: false, text: async () => "Second referral failed" });
        return;
      }
      const match = url.match(/\/rest\/unassigned-sample\/([^/]+)\/mark-lost/);
      if (match) serverLostIds.add(match[1]);
      cb({ ok: true, text: async () => "" });
    });

    wrapWithProviders(<ShipmentDashboard />, "/SampleShipment/unassigned");
    expect(
      await screen.findByText("HIV Viral Load, CD4 Count"),
    ).toBeInTheDocument();

    // Open Mark as Lost modal from row action
    await userEvent.click(
      screen.getByRole("button", {
        name: messages["shipment.action.markAsLost"],
      }),
    );

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.markAsLost.reason"]),
      "First attempt reason",
    );
    const modalDialog = screen.getByRole("dialog", {
      name: messages["shipment.modal.markAsLost.title"],
    });
    const modalButtons = modalDialog.querySelectorAll("button");
    const dangerSubmit = Array.from(modalButtons).find((b) =>
      b.classList.contains("cds--btn--danger"),
    );
    await userEvent.click(dangerSubmit);

    expect(
      await screen.findByText("Second referral failed"),
    ).toBeInTheDocument();
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(2);

    // User closes the modal instead of retrying immediately
    const cancelBtn = Array.from(modalButtons).find((b) =>
      b.classList.contains("cds--btn--secondary"),
    );
    const fetchCallsBeforeClose = getFromOpenElisServer.mock.calls.filter(
      ([u]) => u === "/rest/unassigned-sample/items",
    ).length;

    await userEvent.click(cancelBtn);

    // Dashboard reloads unassigned samples and row now shows only CD4 Count
    await vi.waitFor(() => {
      const fetchCallsAfterClose = getFromOpenElisServer.mock.calls.filter(
        ([u]) => u === "/rest/unassigned-sample/items",
      ).length;
      expect(fetchCallsAfterClose).toBeGreaterThan(fetchCallsBeforeClose);
    });
    expect(await screen.findByText("CD4 Count")).toBeInTheDocument();
    expect(
      screen.queryByText("HIV Viral Load, CD4 Count"),
    ).not.toBeInTheDocument();

    // Reopen Mark as Lost and submit — ONLY ref-102 is sent, preserving ref-101's original reason
    failSecond = false;
    putToOpenElisServerFullResponse.mockClear();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["shipment.action.markAsLost"],
      }),
    );
    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.markAsLost.reason"]),
      "Second attempt reason",
    );
    const reopenedDialog = screen.getByRole("dialog", {
      name: messages["shipment.modal.markAsLost.title"],
    });
    const reopenedDanger = Array.from(
      reopenedDialog.querySelectorAll("button"),
    ).find((b) => b.classList.contains("cds--btn--danger"));
    await userEvent.click(reopenedDanger);

    await vi.waitFor(() => {
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    });
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/unassigned-sample/ref-102/mark-lost",
      JSON.stringify({ reason: "Second attempt reason" }),
      expect.any(Function),
    );
  });

  it("reloads Unassigned Samples on close after partial Cancel Referral failure and only cancels remaining referral on reopen", async () => {
    const serverCancelledIds = new Set();
    let failSecond = true;

    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/displayList/REFERRAL_ORGANIZATIONS")
        return callback([]);
      if (url === "/rest/shipping-box/statistics") return callback({});
      if (url === "/rest/unassigned-sample/items") {
        const activeTests = SECOND_SPECIMEN.referralTests.filter(
          (t) => !serverCancelledIds.has(t.referralId),
        );
        return callback(
          activeTests.length > 0
            ? [{ ...SECOND_SPECIMEN, referralTests: activeTests }]
            : [],
        );
      }
      return callback([]);
    });

    putToOpenElisServerFullResponse.mockImplementation((url, _body, cb) => {
      if (url.includes("ref-202") && failSecond) {
        cb({ ok: false, text: async () => "Second cancel failed" });
        return;
      }
      const match = url.match(/\/rest\/unassigned-sample\/([^/]+)\/cancel/);
      if (match) serverCancelledIds.add(match[1]);
      cb({ ok: true, text: async () => "" });
    });

    wrapWithProviders(<ShipmentDashboard />, "/SampleShipment/unassigned");
    expect(
      await screen.findByText("Hepatitis B Surface Antigen, TB Culture"),
    ).toBeInTheDocument();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["shipment.action.cancelReferral"],
      }),
    );

    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.cancelReferral.reason"]),
      "Initial cancel reason",
    );
    const modalDialog = screen.getByRole("dialog", {
      name: messages["shipment.modal.cancelReferral.title"],
    });
    const dangerSubmit = Array.from(
      modalDialog.querySelectorAll("button"),
    ).find((b) => b.classList.contains("cds--btn--danger"));
    await userEvent.click(dangerSubmit);

    expect(await screen.findByText("Second cancel failed")).toBeInTheDocument();

    // Close modal via Cancel button
    const cancelBtn = Array.from(modalDialog.querySelectorAll("button")).find(
      (b) => b.classList.contains("cds--btn--secondary"),
    );
    await userEvent.click(cancelBtn);

    expect(await screen.findByText("TB Culture")).toBeInTheDocument();
    expect(
      screen.queryByText("Hepatitis B Surface Antigen, TB Culture"),
    ).not.toBeInTheDocument();

    // Reopen and verify only ref-202 is sent
    failSecond = false;
    putToOpenElisServerFullResponse.mockClear();

    await userEvent.click(
      screen.getByRole("button", {
        name: messages["shipment.action.cancelReferral"],
      }),
    );
    await userEvent.type(
      screen.getByLabelText(messages["shipment.modal.cancelReferral.reason"]),
      "Retry cancel reason",
    );
    const reopenedDialog = screen.getByRole("dialog", {
      name: messages["shipment.modal.cancelReferral.title"],
    });
    const reopenedDanger = Array.from(
      reopenedDialog.querySelectorAll("button"),
    ).find((b) => b.classList.contains("cds--btn--danger"));
    await userEvent.click(reopenedDanger);

    await vi.waitFor(() => {
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    });
    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/unassigned-sample/ref-202/cancel",
      JSON.stringify({ reason: "Retry cancel reason" }),
      expect.any(Function),
    );
  });
});
