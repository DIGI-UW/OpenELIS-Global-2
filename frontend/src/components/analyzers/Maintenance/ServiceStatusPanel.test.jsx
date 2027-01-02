import React from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import ServiceStatusPanel from "./ServiceStatusPanel";
import {
  addRequiredCheck,
  deactivateRequiredCheck,
  getServiceStatus,
  returnToService,
  takeOutOfService,
} from "../../../services/instrumentServiceStatusService";
import messages from "../../../languages/en.json";

vi.mock("../../../services/instrumentServiceStatusService", () => ({
  getServiceStatus: vi.fn(),
  addRequiredCheck: vi.fn(),
  updateRequiredCheck: vi.fn(),
  deactivateRequiredCheck: vi.fn(),
  takeOutOfService: vi.fn(),
  returnToService: vi.fn(),
}));

const types = [
  { id: "701", code: "SERVICE", label: "Service", active: true },
  { id: "702", code: "CALIBRATION", label: "Calibration", active: true },
  { id: "703", code: "OLD", label: "Retired type", active: false },
];

const calibrationCheck = {
  id: "41",
  analyzerId: "21",
  eventTypeId: "702",
  eventTypeCode: "CALIBRATION",
  eventTypeLabel: "Calibration",
  dueBy: "CERTIFICATE",
  intervalValue: null,
  intervalUnit: null,
  outOfServiceWhenOverdue: true,
  verificationRequired: false,
  firstDueDate: null,
  active: true,
  state: "OVERDUE",
  nextDueDate: "2026-12-19",
};

const serviceCheck = {
  ...calibrationCheck,
  id: "42",
  eventTypeId: "701",
  eventTypeCode: "SERVICE",
  eventTypeLabel: "Service",
  dueBy: "INTERVAL",
  intervalValue: 6,
  intervalUnit: "MONTHS",
  outOfServiceWhenOverdue: false,
  state: "CURRENT",
  nextDueDate: "2027-06-01",
};

const certificateReason = {
  code: "certExpired",
  date: "2026-12-20",
  checkId: "41",
  eventId: "9001",
  eventTypeLabel: "Calibration",
  certificateNumber: "C-4471",
};

const outOfService = {
  analyzerId: "21",
  name: "Balance B-03",
  retired: false,
  status: "OUT_OF_SERVICE",
  reasons: [certificateReason],
  checks: [calibrationCheck, serviceCheck],
  manualRemoval: null,
};

const inService = {
  ...outOfService,
  status: "IN_SERVICE",
  reasons: [],
  checks: [],
};

const renderPanel = (props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ServiceStatusPanel
        analyzerId="21"
        types={types}
        canSetStatus
        canManage
        reloadToken={0}
        {...props}
      />
    </IntlProvider>,
  );

describe("ServiceStatusPanel (OGC-1015 FR-D4)", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  test("shows the status, every standing reason and the required checks", async () => {
    getServiceStatus.mockImplementation((_id, callback) =>
      callback(outOfService),
    );
    const onOpenEvent = vi.fn();
    renderPanel({ onOpenEvent });

    expect(await screen.findByTestId("service-status-tag")).toHaveTextContent(
      "Out of service",
    );
    expect(screen.getByTestId("service-status-name")).toHaveTextContent(
      "Balance B-03",
    );
    const reason = screen.getByTestId("service-status-reason-certExpired");
    expect(reason).toHaveTextContent("Certificate");
    expect(reason).toHaveTextContent(
      "Calibration certificate C-4471 expired 2026-12-20",
    );
    await userEvent.click(screen.getByTestId("service-status-open-event-9001"));
    expect(onOpenEvent).toHaveBeenCalledWith("9001");

    const calibration = screen.getByTestId("required-check-41");
    expect(calibration).toHaveTextContent("Certificate validity");
    expect(screen.getByTestId("required-check-next-due-41")).toHaveTextContent(
      "2026-12-19",
    );
    expect(screen.getByTestId("required-check-state-41")).toHaveTextContent(
      "Overdue",
    );
    expect(screen.getByTestId("required-check-42")).toHaveTextContent(
      "Every 6 months",
    );
    expect(screen.getByTestId("required-check-state-42")).toHaveTextContent(
      "Current",
    );
  });

  test("says no reason stands and that no check is required yet", async () => {
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    renderPanel();

    expect(await screen.findByTestId("service-status-tag")).toHaveTextContent(
      "In service",
    );
    expect(screen.getByTestId("service-status-no-reason")).toBeInTheDocument();
    expect(screen.getByTestId("required-checks-empty")).toBeInTheDocument();
  });

  test("says so when the status cannot be read", async () => {
    getServiceStatus.mockImplementation((_id, callback) => callback(null));
    renderPanel();

    expect(
      await screen.findByTestId("service-status-load-failed"),
    ).toBeInTheDocument();
  });

  test("taking out of service needs a note and sends it trimmed", async () => {
    const user = userEvent.setup();
    const onChanged = vi.fn();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    takeOutOfService.mockImplementation((_id, _note, callback) =>
      callback({
        ...inService,
        status: "OUT_OF_SERVICE",
        reasons: [
          {
            code: "manual",
            date: "2027-01-01",
            userName: "Tech Maina",
            note: "Display cracked",
          },
        ],
        manualRemoval: {
          id: "5",
          takenOutByUserId: "1",
          takenOutByName: "Tech Maina",
          takenOutAt: "2027-01-01",
          note: "Display cracked",
        },
      }),
    );
    renderPanel({ onChanged });

    await user.click(await screen.findByTestId("service-status-take-out"));
    await user.click(screen.getByTestId("service-status-take-out-confirm"));
    expect(takeOutOfService).not.toHaveBeenCalled();
    expect(
      screen.getByText("Say why the instrument is out of service."),
    ).toBeInTheDocument();

    await user.type(
      screen.getByTestId("service-status-note"),
      "  Display cracked ",
    );
    await user.click(screen.getByTestId("service-status-take-out-confirm"));

    expect(takeOutOfService).toHaveBeenCalledWith(
      "21",
      "Display cracked",
      expect.any(Function),
    );
    expect(screen.getByTestId("service-status-tag")).toHaveTextContent(
      "Out of service",
    );
    expect(
      screen.getByTestId("service-status-reason-manual"),
    ).toHaveTextContent(
      "Taken out of service by Tech Maina on 2027-01-01: Display cracked",
    );
    expect(screen.getByTestId("service-status-notice")).toHaveTextContent(
      "Balance B-03 is out of service.",
    );
    expect(screen.getByTestId("service-status-return")).toBeInTheDocument();
    expect(
      screen.queryByTestId("service-status-take-out"),
    ).not.toBeInTheDocument();
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  test("returning leaves it out and names the reason while a check still keeps it out", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) =>
      callback({
        ...outOfService,
        manualRemoval: {
          id: "5",
          takenOutByName: "Tech Maina",
          takenOutAt: "2027-01-01",
          note: "Display cracked",
        },
      }),
    );
    returnToService.mockImplementation((_id, callback) =>
      callback(outOfService),
    );
    renderPanel();

    await user.click(await screen.findByTestId("service-status-return"));

    expect(returnToService).toHaveBeenCalledWith("21", expect.any(Function));
    expect(screen.getByTestId("service-status-still-out")).toHaveTextContent(
      "Still out of service: Calibration certificate C-4471 expired 2026-12-20",
    );
    expect(
      screen.queryByTestId("service-status-notice"),
    ).not.toBeInTheDocument();
  });

  test("shows the server's refusal in the user's language and reloads what someone else changed", async () => {
    const user = userEvent.setup();
    const onChanged = vi.fn();
    getServiceStatus.mockImplementation((_id, callback) =>
      callback({
        ...inService,
        manualRemoval: {
          id: "5",
          takenOutByName: "Tech Maina",
          takenOutAt: "2027-01-01",
          note: "x",
        },
      }),
    );
    returnToService.mockImplementation((_id, callback) =>
      callback({
        statusCode: 400,
        messageKey: "analyzer.service.error.notOut",
      }),
    );
    renderPanel({ onChanged });

    await user.click(await screen.findByTestId("service-status-return"));

    expect(screen.getByTestId("service-status-notice")).toHaveTextContent(
      "The instrument was not taken out of service by hand.",
    );
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  test("adds a required check and refuses it without a type or with a bad interval", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    addRequiredCheck.mockImplementation((_id, _payload, callback) =>
      callback({ ...inService, checks: [serviceCheck] }),
    );
    renderPanel();

    await user.click(await screen.findByTestId("required-check-add"));
    const form = screen.getByTestId("required-check-form");
    expect(
      within(form).queryByRole("option", { name: "Retired type" }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByTestId("required-check-save"));
    expect(addRequiredCheck).not.toHaveBeenCalled();
    expect(
      within(form).getByText("Choose the event type."),
    ).toBeInTheDocument();

    await user.selectOptions(screen.getByTestId("required-check-type"), "701");
    const interval = screen.getByTestId("required-check-interval");
    await user.clear(interval);
    await user.type(interval, "0");
    await user.click(screen.getByTestId("required-check-save"));
    expect(addRequiredCheck).not.toHaveBeenCalled();

    await user.clear(interval);
    await user.type(interval, "6");
    await user.click(screen.getByTestId("required-check-oos"));
    await user.click(screen.getByTestId("required-check-save"));

    expect(addRequiredCheck).toHaveBeenCalledWith(
      "21",
      {
        eventTypeId: "701",
        dueBy: "INTERVAL",
        intervalValue: 6,
        intervalUnit: "MONTHS",
        outOfServiceWhenOverdue: true,
        verificationRequired: false,
        firstDueDate: null,
      },
      expect.any(Function),
    );
    expect(screen.queryByTestId("required-check-form")).not.toBeInTheDocument();
    expect(screen.getByTestId("required-check-42")).toBeInTheDocument();
  });

  test("a first due date typed key by key is kept and saved", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    addRequiredCheck.mockImplementation((_id, _payload, callback) =>
      callback({ ...inService, checks: [serviceCheck] }),
    );
    renderPanel();

    await user.click(await screen.findByTestId("required-check-add"));
    await user.selectOptions(screen.getByTestId("required-check-type"), "701");
    const firstDue = screen.getByTestId("required-check-first-due");
    await user.type(firstDue, "2027-03-15");
    expect(firstDue).toHaveValue("2027-03-15");
    await user.tab();
    expect(firstDue).toHaveValue("2027-03-15");
    await user.click(screen.getByTestId("required-check-save"));

    expect(addRequiredCheck).toHaveBeenCalledWith(
      "21",
      expect.objectContaining({ firstDueDate: "2027-03-15" }),
      expect.any(Function),
    );
  });

  test("a first due date that is not a day keeps Save blocked instead of saving the check without it", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    renderPanel();

    await user.click(await screen.findByTestId("required-check-add"));
    await user.selectOptions(screen.getByTestId("required-check-type"), "701");
    const firstDue = screen.getByTestId("required-check-first-due");
    await user.type(firstDue, "2027-13-45");
    await user.tab();
    expect(firstDue).toHaveValue("2027-13-45");
    await user.click(screen.getByTestId("required-check-save"));

    expect(addRequiredCheck).not.toHaveBeenCalled();
    expect(firstDue).toHaveValue("2027-13-45");
  });

  test("a day picked in the calendar after a first due date that is not a day is the one saved", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    addRequiredCheck.mockImplementation((_id, _payload, callback) =>
      callback({ ...inService, checks: [serviceCheck] }),
    );
    renderPanel();

    await user.click(await screen.findByTestId("required-check-add"));
    await user.selectOptions(screen.getByTestId("required-check-type"), "701");
    const firstDue = screen.getByTestId("required-check-first-due");
    await user.type(firstDue, "2027-13-45");
    await user.tab();
    await user.click(firstDue);
    const calendar = (
      firstDue._flatpickr ||
      firstDue.closest(".cds--date-picker").querySelector("input")._flatpickr
    ).calendarContainer;
    const day = Array.from(calendar.querySelectorAll(".flatpickr-day")).find(
      (element) =>
        element.textContent === "15" &&
        !element.classList.contains("prevMonthDay") &&
        !element.classList.contains("nextMonthDay"),
    );
    const picked = [
      day.dateObj.getFullYear(),
      String(day.dateObj.getMonth() + 1).padStart(2, "0"),
      "15",
    ].join("-");
    await user.click(day);
    expect(firstDue).toHaveValue(picked);
    await user.click(screen.getByTestId("required-check-save"));

    expect(addRequiredCheck).toHaveBeenCalledWith(
      "21",
      expect.objectContaining({ firstDueDate: picked }),
      expect.any(Function),
    );
  });

  test("a first due date picked and then typed over with one that is not a day keeps Save blocked", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    renderPanel();

    await user.click(await screen.findByTestId("required-check-add"));
    await user.selectOptions(screen.getByTestId("required-check-type"), "701");
    const firstDue = screen.getByTestId("required-check-first-due");
    await user.click(firstDue);
    const calendar = (
      firstDue._flatpickr ||
      firstDue.closest(".cds--date-picker").querySelector("input")._flatpickr
    ).calendarContainer;
    const day = Array.from(calendar.querySelectorAll(".flatpickr-day")).find(
      (element) =>
        element.textContent === "15" &&
        !element.classList.contains("prevMonthDay") &&
        !element.classList.contains("nextMonthDay"),
    );
    await user.click(day);
    expect(firstDue).not.toHaveValue("");

    await user.clear(firstDue);
    await user.type(firstDue, "2027-13-45");
    await user.tab();
    expect(firstDue).toHaveValue("2027-13-45");
    await user.click(screen.getByTestId("required-check-save"));

    expect(addRequiredCheck).not.toHaveBeenCalled();
  });

  test("a certificate check sends no interval", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) => callback(inService));
    addRequiredCheck.mockImplementation((_id, _payload, callback) =>
      callback({ ...inService, checks: [calibrationCheck] }),
    );
    renderPanel();

    await user.click(await screen.findByTestId("required-check-add"));
    await user.selectOptions(screen.getByTestId("required-check-type"), "702");
    await user.click(screen.getByText("Certificate validity"));
    expect(
      screen.queryByTestId("required-check-interval"),
    ).not.toBeInTheDocument();
    await user.click(screen.getByTestId("required-check-save"));

    expect(addRequiredCheck).toHaveBeenCalledWith(
      "21",
      expect.objectContaining({
        eventTypeId: "702",
        dueBy: "CERTIFICATE",
        intervalValue: null,
        intervalUnit: null,
      }),
      expect.any(Function),
    );
  });

  test("deactivates a check only after the confirmation", async () => {
    const user = userEvent.setup();
    getServiceStatus.mockImplementation((_id, callback) =>
      callback(outOfService),
    );
    deactivateRequiredCheck.mockImplementation((_id, _checkId, callback) =>
      callback({ ...inService, checks: [serviceCheck] }),
    );
    renderPanel();

    await user.click(await screen.findByTestId("required-check-deactivate-41"));
    expect(deactivateRequiredCheck).not.toHaveBeenCalled();
    const dialog = screen.getByRole("dialog", {
      name: "Deactivate this check?",
    });
    expect(dialog).toHaveTextContent(
      "Calibration stops counting toward the service status.",
    );
    await user.click(
      within(dialog).getByRole("button", { name: /Deactivate$/ }),
    );

    expect(deactivateRequiredCheck).toHaveBeenCalledWith(
      "21",
      "41",
      expect.any(Function),
    );
    await waitFor(() =>
      expect(screen.queryByTestId("required-check-41")).not.toBeInTheDocument(),
    );
  });

  test("without the rights the buttons stay visible but disabled", async () => {
    getServiceStatus.mockImplementation((_id, callback) =>
      callback(outOfService),
    );
    renderPanel({ canSetStatus: false, canManage: false });

    expect(await screen.findByTestId("service-status-take-out")).toBeDisabled();
    expect(screen.getByTestId("required-check-add")).toBeDisabled();
    expect(screen.getByTestId("required-check-edit-41")).toBeDisabled();
    expect(screen.getByTestId("required-check-deactivate-41")).toBeDisabled();
  });
});
