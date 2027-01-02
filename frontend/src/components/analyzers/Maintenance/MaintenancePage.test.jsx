import React from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import MaintenancePage from "./MaintenancePage";
import {
  archiveMaintenanceEvent,
  attachMaintenanceCertificate,
  createMaintenanceEvent,
  getMaintenanceInstruments,
  getMaintenanceLog,
  updateMaintenanceEvent,
  verifyMaintenanceEvent,
} from "../../../services/analyzerMaintenanceService";
import { getServiceStatus } from "../../../services/instrumentServiceStatusService";
import messages from "../../../languages/en.json";

vi.mock("../../../services/instrumentServiceStatusService", () => ({
  getServiceStatus: vi.fn(),
  addRequiredCheck: vi.fn(),
  updateRequiredCheck: vi.fn(),
  deactivateRequiredCheck: vi.fn(),
  takeOutOfService: vi.fn(),
  returnToService: vi.fn(),
}));

vi.mock("../../../services/analyzerMaintenanceService", () => ({
  getMaintenanceEventTypes: vi.fn((callback) =>
    callback([
      { id: "701", code: "SERVICE", label: "Service", active: true },
      { id: "702", code: "CALIBRATION", label: "Calibration", active: true },
    ]),
  ),
  getMaintenanceInstruments: vi.fn((callback) =>
    callback([
      {
        id: "21",
        name: "Balance B-03",
        kindLabel: "Analytical balance",
        retired: false,
      },
      { id: "22", name: "Pipette P-17", kindLabel: "Pipette", retired: false },
      {
        id: "23",
        name: "Old centrifuge",
        kindLabel: "Centrifuge",
        retired: true,
      },
    ]),
  ),
  getMaintenanceLog: vi.fn(),
  createMaintenanceEvent: vi.fn(),
  updateMaintenanceEvent: vi.fn(),
  verifyMaintenanceEvent: vi.fn(),
  archiveMaintenanceEvent: vi.fn(),
  unarchiveMaintenanceEvent: vi.fn(),
  attachMaintenanceCertificate: vi.fn(),
  searchMaintenanceUsers: vi.fn((_search, callback) =>
    callback([{ id: "5", displayName: "Tech Maina", loginName: "tmaina" }]),
  ),
  maintenanceCertificateUrl: (id, download) =>
    `/api/OpenELIS-Global/rest/analyzer/maintenance/events/${id}/certificate${download ? "?download=true" : ""}`,
  isRefusal: (response) =>
    !response ||
    (typeof response.status === "number" && response.status >= 400),
}));

const calibration = {
  id: "9001",
  analyzerId: "21",
  analyzerName: "Balance B-03",
  analyzerKind: "Analytical balance",
  eventTypeId: "702",
  eventTypeCode: "CALIBRATION",
  eventType: "Calibration",
  performedDate: "2026-10-14",
  performedByUserId: "5",
  performedByName: "Tech Maina",
  vendor: "Kenya Bureau of Standards",
  outcome: "COMPLETED",
  nextDueDate: "2026-12-31",
  dueState: "OVERDUE",
  certificateNumber: "C-4471",
  certificateIssuer: "Kenya Bureau of Standards",
  certificateFileName: "C-4471.pdf",
  loggedByUserId: "5",
  loggedByName: "Tech Maina",
  loggedAt: "2026-10-14T09:00:00Z",
  archived: false,
  version: "1767000000000",
};
const service = {
  id: "9002",
  analyzerId: "22",
  analyzerName: "Pipette P-17",
  analyzerKind: "Pipette",
  eventTypeId: "701",
  eventType: "Service",
  performedDate: "2026-12-20",
  outcome: "IN_PROGRESS",
  loggedByUserId: "7",
  loggedByName: "Verifier Kiptoo",
  loggedAt: "2026-12-20T09:00:00Z",
  verifiedByUserId: null,
  archived: false,
};

const renderPage = ({
  roles = ["Results"],
  userId = "7",
  path = "/analyzers/maintenance",
} = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { authenticated: true, userId, roles } }}
      >
        <MemoryRouter initialEntries={[path]}>
          <MaintenancePage />
        </MemoryRouter>
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );

describe("MaintenancePage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getMaintenanceLog.mockImplementation((_query, callback) =>
      callback({
        events: [calibration, service],
        overdue: 1,
        dueSoon: 0,
        dueIn30Days: 2,
        outOfService: 1,
      }),
    );
    getServiceStatus.mockImplementation((_id, callback) =>
      callback({
        analyzerId: "21",
        name: "Balance B-03",
        retired: false,
        status: "OUT_OF_SERVICE",
        reasons: [
          {
            code: "checkOverdue",
            date: "2027-01-01",
            checkId: "41",
            eventId: "9001",
            eventTypeLabel: "Calibration",
          },
        ],
        checks: [],
        manualRemoval: null,
      }),
    );
  });

  test("lists every instrument's events with the server's due state and summary counts", async () => {
    renderPage();

    const row = await screen.findByTestId("maintenance-row-9001");
    expect(within(row).getByText("Balance B-03")).toBeInTheDocument();
    expect(within(row).getByText("Completed")).toBeInTheDocument();
    expect(within(row).getByText("C-4471")).toBeInTheDocument();
    expect(screen.getByTestId("maintenance-due-9001")).toHaveTextContent(
      "Overdue",
    );
    expect(screen.getByTestId("maintenance-pdf-9001")).toHaveAttribute(
      "href",
      "/api/OpenELIS-Global/rest/analyzer/maintenance/events/9001/certificate",
    );
    expect(
      screen.queryByTestId("maintenance-due-9002"),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId("maintenance-summary-shown")).toHaveTextContent(
      "Events shown: 2",
    );
    expect(screen.getByTestId("maintenance-summary-overdue")).toHaveTextContent(
      "Overdue: 1",
    );
    expect(screen.getByTestId("maintenance-summary-due30")).toHaveTextContent(
      "Due in the next 30 days: 2",
    );
    expect(
      screen.getByTestId("maintenance-summary-out-of-service"),
    ).toHaveTextContent("1 instrument out of service");
    expect(
      screen.queryByTestId("service-status-panel"),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("columnheader", { name: /Instrument/ }),
    ).toBeInTheDocument();
    expect(getMaintenanceLog).toHaveBeenCalledWith(
      { analyzerIds: [], showArchived: false },
      expect.any(Function),
      expect.anything(),
    );
  });

  test("an instrument picked from the list scopes the log and drops the Instrument column", async () => {
    renderPage({ path: "/analyzers/maintenance?analyzerId=21" });

    expect(
      await screen.findByTestId("maintenance-scope-chip-21"),
    ).toHaveTextContent("Balance B-03");
    expect(getMaintenanceLog).toHaveBeenCalledWith(
      { analyzerIds: ["21"], showArchived: false },
      expect.any(Function),
      expect.anything(),
    );
    expect(
      screen.queryByRole("columnheader", { name: /Instrument/ }),
    ).not.toBeInTheDocument();
  });

  test("one instrument in scope shows its service status panel in place of the summary", async () => {
    const user = userEvent.setup();
    renderPage({ path: "/analyzers/maintenance?analyzerId=21" });

    expect(await screen.findByTestId("service-status-tag")).toHaveTextContent(
      "Out of service",
    );
    expect(getServiceStatus).toHaveBeenCalledWith(
      "21",
      expect.any(Function),
      expect.anything(),
    );
    expect(screen.queryByTestId("maintenance-summary")).not.toBeInTheDocument();
    expect(screen.getByTestId("service-status-take-out")).toBeDisabled();
    expect(screen.getByTestId("required-check-add")).toBeDisabled();

    await user.click(screen.getByTestId("service-status-open-event-9001"));
    expect(
      await screen.findByTestId("maintenance-detail-9001"),
    ).toBeInTheDocument();
  });

  test("opening an event the filters hide clears them and says so", async () => {
    const user = userEvent.setup();
    renderPage({ path: "/analyzers/maintenance?analyzerId=21" });
    await screen.findByTestId("maintenance-row-9001");

    await user.type(
      screen.getByTestId("maintenance-filter-vendor"),
      "Nobody Ltd",
    );
    const from = screen.getByTestId("maintenance-filter-from");
    await user.type(from, "2026-11-01");
    await user.tab();
    await waitFor(() =>
      expect(
        screen.queryByTestId("maintenance-row-9001"),
      ).not.toBeInTheDocument(),
    );

    await user.click(screen.getByTestId("service-status-open-event-9001"));

    expect(
      await screen.findByTestId("maintenance-detail-9001"),
    ).toBeInTheDocument();
    expect(screen.getByTestId("maintenance-filter-vendor")).toHaveValue("");
    expect(screen.getByTestId("maintenance-filter-from")).toHaveValue("");
    expect(screen.getByTestId("maintenance-notice-info")).toHaveTextContent(
      "Filters cleared to show the event.",
    );
  });

  test("opening an event with the table sorted goes to the page that shows it", async () => {
    const user = userEvent.setup();
    const newer = Array.from({ length: 24 }, (_, i) => ({
      ...calibration,
      id: String(9100 + i),
      performedDate: `2026-11-${String(i + 1).padStart(2, "0")}`,
      certificateNumber: null,
      certificateFileName: null,
    }));
    getMaintenanceLog.mockImplementation((_query, callback) =>
      callback({
        events: [...newer, calibration],
        overdue: 1,
        dueSoon: 0,
        dueIn30Days: 0,
        outOfService: 1,
      }),
    );
    renderPage({ path: "/analyzers/maintenance?analyzerId=21" });
    await screen.findByTestId("maintenance-row-9100");

    await user.click(screen.getByRole("button", { name: /^Date/ }));
    expect(
      await screen.findByTestId("maintenance-row-9001"),
    ).toBeInTheDocument();

    await user.click(screen.getByTestId("service-status-open-event-9001"));

    expect(
      await screen.findByTestId("maintenance-detail-9001"),
    ).toBeInTheDocument();
    expect(screen.getByTestId("maintenance-row-9100")).toBeInTheDocument();
  });

  test("a retired instrument in scope has no service status panel", async () => {
    renderPage({ path: "/analyzers/maintenance?analyzerId=23" });

    expect(
      await screen.findByTestId("maintenance-scope-chip-23"),
    ).toBeInTheDocument();
    expect(getServiceStatus).not.toHaveBeenCalled();
    expect(screen.getByTestId("maintenance-summary")).toBeInTheDocument();
  });

  test("a retired instrument stays in the filter, marked retired, so its history can be found", async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByTestId("maintenance-row-9001");

    await user.click(
      screen.getByRole("combobox", { name: /Filter by instrument/ }),
    );
    await user.click(
      await screen.findByRole("option", { name: "Old centrifuge (retired)" }),
    );
    await waitFor(() =>
      expect(getMaintenanceLog).toHaveBeenLastCalledWith(
        { analyzerIds: ["23"], showArchived: false },
        expect.any(Function),
        expect.anything(),
      ),
    );
    expect(screen.getByTestId("maintenance-scope-chip-23")).toHaveTextContent(
      "Old centrifuge (retired)",
    );
  });

  test("a retired instrument in the filter is not offered for a new event, and its verified event takes no correction", async () => {
    const user = userEvent.setup();
    getMaintenanceLog.mockImplementation((_query, callback) =>
      callback({
        events: [
          {
            ...calibration,
            id: "9005",
            analyzerId: "23",
            analyzerName: "Old centrifuge",
            verifiedByUserId: "8",
            verifiedAt: "2026-10-15T08:00:00Z",
          },
        ],
        overdue: 0,
        dueSoon: 0,
        dueIn30Days: 0,
      }),
    );
    renderPage({ path: "/analyzers/maintenance?analyzerId=23" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9005"));

    expect(
      screen.queryByTestId("maintenance-log-correction"),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId("maintenance-archive")).toBeInTheDocument();

    await user.click(screen.getByTestId("maintenance-log-new"));
    const instrument = screen.getByRole("combobox", {
      name: "Instrument (required)",
    });
    expect(instrument).toHaveValue("");
    await user.click(instrument);
    expect(
      screen.queryByRole("option", { name: /Old centrifuge/ }),
    ).not.toBeInTheDocument();
  });

  test("Show archived asks the server for archived events and Has certificate filters the rows", async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByTestId("maintenance-row-9002");

    await user.click(screen.getByRole("switch", { name: "Has certificate" }));
    expect(
      screen.queryByTestId("maintenance-row-9002"),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId("maintenance-row-9001")).toBeInTheDocument();

    await user.click(screen.getByRole("switch", { name: "Show archived" }));
    await waitFor(() =>
      expect(getMaintenanceLog).toHaveBeenLastCalledWith(
        { analyzerIds: [], showArchived: true },
        expect.any(Function),
        expect.anything(),
      ),
    );
  });

  test("a Performed from date on its own narrows the rows, and clearing it shows them again", async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByTestId("maintenance-row-9001");

    await user.type(screen.getByLabelText("Performed from"), "2026-12-01");
    await waitFor(() =>
      expect(
        screen.queryByTestId("maintenance-row-9001"),
      ).not.toBeInTheDocument(),
    );
    expect(screen.getByTestId("maintenance-row-9002")).toBeInTheDocument();
    expect(screen.getByTestId("maintenance-summary-shown")).toHaveTextContent(
      "Events shown: 1",
    );

    await user.clear(screen.getByLabelText("Performed from"));
    expect(
      await screen.findByTestId("maintenance-row-9001"),
    ).toBeInTheDocument();
  });

  test("the log row says what is missing and saves nothing until the required fields are filled", async () => {
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByTestId("maintenance-log-new"));

    await user.click(screen.getByTestId("maintenance-save"));
    expect(screen.getByText("Choose the instrument.")).toBeInTheDocument();
    expect(screen.getByText("Choose the event type.")).toBeInTheDocument();
    expect(screen.getByText("Enter the date performed.")).toBeInTheDocument();
    expect(createMaintenanceEvent).not.toHaveBeenCalled();

    await user.click(
      screen.getByRole("combobox", { name: "Instrument (required)" }),
    );
    await user.click(
      await screen.findByRole("option", {
        name: "Balance B-03 (Analytical balance)",
      }),
    );
    expect(
      screen.queryByRole("option", { name: /Old centrifuge/ }),
    ).not.toBeInTheDocument();
    await user.selectOptions(
      screen.getByLabelText("Event type (required)"),
      "702",
    );
    await user.type(
      screen.getByLabelText("Date performed (required)"),
      "2026-12-01",
    );
    await user.type(
      screen.getByLabelText("Vendor (leave empty if in-house)"),
      "KEBS",
    );
    await user.type(screen.getByLabelText("Certificate number"), "KEBS-1");
    createMaintenanceEvent.mockImplementation((_payload, callback) =>
      callback({ ...calibration, id: "9003" }),
    );
    await user.click(screen.getByTestId("maintenance-save"));

    expect(createMaintenanceEvent).toHaveBeenCalledTimes(1);
    const payload = createMaintenanceEvent.mock.calls[0][0];
    expect(payload).toMatchObject({
      analyzerId: "21",
      eventTypeId: "702",
      performedDate: "2026-12-01",
      outcome: "COMPLETED",
      vendor: "KEBS",
      certificateNumber: "KEBS-1",
      certificateIssuer: "KEBS",
    });
    expect(attachMaintenanceCertificate).not.toHaveBeenCalled();
    expect(
      await screen.findByTestId("maintenance-notice-success"),
    ).toHaveTextContent("Event logged.");
  });

  test("a required check due by certificate validity makes the certificate number and Valid until required for a Completed event", async () => {
    const user = userEvent.setup();
    getMaintenanceInstruments.mockImplementationOnce((callback) =>
      callback([
        {
          id: "21",
          name: "Balance B-03",
          kindLabel: "Analytical balance",
          retired: false,
          certificateTypeIds: ["702"],
        },
      ]),
    );
    renderPage();
    await user.click(await screen.findByTestId("maintenance-log-new"));
    await user.click(
      screen.getByRole("combobox", { name: "Instrument (required)" }),
    );
    await user.click(
      await screen.findByRole("option", {
        name: "Balance B-03 (Analytical balance)",
      }),
    );
    await user.selectOptions(
      screen.getByLabelText("Event type (required)"),
      "701",
    );
    expect(
      screen.getByTestId("maintenance-certificate-legend"),
    ).toHaveTextContent("Certificate (optional)");

    await user.selectOptions(
      screen.getByLabelText("Event type (required)"),
      "702",
    );
    expect(
      screen.getByTestId("maintenance-certificate-legend"),
    ).toHaveTextContent(
      "Certificate (required: a required check is due by certificate validity)",
    );
    await user.type(
      screen.getByLabelText("Date performed (required)"),
      "2026-12-01",
    );
    await user.click(screen.getByTestId("maintenance-save"));

    expect(createMaintenanceEvent).not.toHaveBeenCalled();
    expect(
      screen.getByText(
        "A certificate-based check needs the certificate number.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText("A certificate-based check needs the valid-until date."),
    ).toBeInTheDocument();

    await user.type(screen.getByLabelText("Certificate number *"), "KEBS-9");
    await user.type(
      screen.getByLabelText("Valid until / Next due *"),
      "2027-12-01",
    );
    createMaintenanceEvent.mockImplementation((_payload, callback) =>
      callback({ ...calibration, id: "9004" }),
    );
    await user.click(screen.getByTestId("maintenance-save"));

    expect(createMaintenanceEvent).toHaveBeenCalledWith(
      expect.objectContaining({
        analyzerId: "21",
        eventTypeId: "702",
        certificateNumber: "KEBS-9",
        nextDueDate: "2027-12-01",
      }),
      expect.any(Function),
    );
  });

  test("a certificate that is not a PDF is refused before anything is sent", async () => {
    const user = userEvent.setup({ applyAccept: false });
    renderPage();
    await user.click(await screen.findByTestId("maintenance-log-new"));

    const input = screen
      .getByTestId("maintenance-certificate-file")
      .querySelector("input[type=file]");
    await user.upload(
      input,
      new File(["png"], "photo.png", { type: "image/png" }),
    );
    expect(
      screen.getByTestId("maintenance-certificate-file-error"),
    ).toHaveTextContent("The certificate file must be a PDF.");
    expect(
      screen.getByRole("button", { name: /^Remove file/ }),
    ).toBeInTheDocument();
  });

  test("a second person with Validation rights verifies; the one who logged it is told why they cannot", async () => {
    const user = userEvent.setup();
    verifyMaintenanceEvent.mockImplementation((_id, _version, callback) =>
      callback({ ...calibration, verifiedByUserId: "7" }),
    );
    renderPage({ roles: ["Validation"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));

    expect(screen.queryByTestId("maintenance-log-new")).not.toBeInTheDocument();
    expect(screen.queryByTestId("maintenance-archive")).not.toBeInTheDocument();
    await user.click(screen.getByTestId("maintenance-verify"));
    expect(verifyMaintenanceEvent).toHaveBeenCalledWith(
      "9001",
      "1767000000000",
      expect.any(Function),
    );
    expect(
      await screen.findByTestId("maintenance-notice-success"),
    ).toHaveTextContent("Event verified.");
  });

  test("the certificate's PDF is offered as two separate links, view and download", async () => {
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));

    const links = within(
      screen.getByTestId("maintenance-certificate-links"),
    ).getAllByRole("link");
    expect(links).toHaveLength(2);
    expect(links[0]).toHaveTextContent(/^View certificate PDF$/);
    expect(links[0]).toHaveAttribute("target", "_blank");
    expect(links[0].getAttribute("href")).toMatch(
      /\/events\/9001\/certificate$/,
    );
    expect(links[1]).toHaveTextContent(/^Download C-4471\.pdf$/);
    expect(links[1].getAttribute("href")).toMatch(/download=true$/);
  });

  test("the person who performed or logged an event is not offered Verify", async () => {
    const user = userEvent.setup();
    renderPage({ roles: ["Validation", "Results"], userId: "5" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));

    expect(screen.queryByTestId("maintenance-verify")).not.toBeInTheDocument();
    expect(screen.getByTestId("maintenance-verify-own")).toHaveTextContent(
      "You cannot verify an event you performed or logged.",
    );
  });

  test("a verified event is not edited; its correction starts from its fields and names it", async () => {
    const user = userEvent.setup();
    getMaintenanceLog.mockImplementation((_query, callback) =>
      callback({
        events: [
          {
            ...calibration,
            verifiedByUserId: "8",
            verifiedByName: "Verifier Kiptoo",
            verifiedAt: "2026-10-15T08:00:00Z",
          },
        ],
        overdue: 1,
        dueSoon: 0,
        dueIn30Days: 0,
      }),
    );
    createMaintenanceEvent.mockImplementation((_payload, callback) =>
      callback({ ...calibration, id: "9004", correctsEventId: "9001" }),
    );
    renderPage({ roles: ["Results"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));

    expect(
      screen.queryByTestId("maintenance-edit-fields"),
    ).not.toBeInTheDocument();
    await user.click(screen.getByTestId("maintenance-log-correction"));
    expect(
      screen.getByText(
        "This event corrects the verified event of 2026-10-14. The verified event stays as it was.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("combobox", { name: "Instrument (required)" }),
    ).toBeDisabled();
    expect(screen.getByLabelText("Certificate number")).toHaveValue("C-4471");
    expect(screen.getByLabelText("Notes")).toHaveValue("");

    await user.clear(screen.getByLabelText("Certificate number"));
    await user.type(screen.getByLabelText("Certificate number"), "C-4471-R1");
    await user.click(screen.getByTestId("maintenance-save"));

    expect(createMaintenanceEvent).toHaveBeenCalledTimes(1);
    expect(createMaintenanceEvent.mock.calls[0][0]).toMatchObject({
      analyzerId: "21",
      eventTypeId: "702",
      correctsEventId: "9001",
      performedDate: "2026-10-14",
      nextDueDate: "2026-12-31",
      vendor: "Kenya Bureau of Standards",
      certificateNumber: "C-4471-R1",
      certificateIssuer: "Kenya Bureau of Standards",
    });
  });

  test("archiving asks first, and a refusal is shown in the user's words", async () => {
    const user = userEvent.setup();
    archiveMaintenanceEvent.mockImplementation((_id, callback) =>
      callback({
        status: 400,
        messageKey: "analyzer.maintenance.error.alreadyArchived",
      }),
    );
    renderPage({ roles: ["Results"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9002"));

    await user.click(screen.getByTestId("maintenance-archive"));
    expect(archiveMaintenanceEvent).not.toHaveBeenCalled();
    const dialog = screen.getByRole("dialog", { name: "Archive this event?" });
    await user.click(
      within(dialog).getByRole("button", { name: /Archive event/ }),
    );
    expect(archiveMaintenanceEvent).toHaveBeenCalledWith(
      "9002",
      expect.any(Function),
    );
    expect(
      await screen.findByTestId("maintenance-notice-error"),
    ).toHaveTextContent("The event is already archived.");
  });

  test("a verify refused because the event changed says so and reloads the log", async () => {
    const user = userEvent.setup();
    verifyMaintenanceEvent.mockImplementation((_id, _version, callback) =>
      callback({
        status: 400,
        messageKey: "analyzer.maintenance.error.changedSinceOpened",
      }),
    );
    renderPage({ roles: ["Validation"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));
    const loads = getMaintenanceLog.mock.calls.length;

    await user.click(screen.getByTestId("maintenance-verify"));

    expect(
      await screen.findByTestId("maintenance-notice-error"),
    ).toHaveTextContent(
      "The event changed after you opened it. Check it again, then verify.",
    );
    await waitFor(() =>
      expect(getMaintenanceLog.mock.calls.length).toBeGreaterThan(loads),
    );
  });

  test("a PDF the server refuses keeps the saved event, and the next Save attaches to it instead of logging it again", async () => {
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByTestId("maintenance-log-new"));
    await user.click(
      screen.getByRole("combobox", { name: "Instrument (required)" }),
    );
    await user.click(
      await screen.findByRole("option", {
        name: "Balance B-03 (Analytical balance)",
      }),
    );
    await user.selectOptions(
      screen.getByLabelText("Event type (required)"),
      "702",
    );
    await user.type(
      screen.getByLabelText("Date performed (required)"),
      "2026-12-01",
    );
    await user.upload(
      screen
        .getByTestId("maintenance-certificate-file")
        .querySelector("input[type=file]"),
      new File(["not a pdf"], "renamed.pdf", { type: "application/pdf" }),
    );
    createMaintenanceEvent.mockImplementation((_payload, callback) =>
      callback({ ...calibration, id: "9003" }),
    );
    attachMaintenanceCertificate.mockImplementationOnce(
      (_id, _file, callback) =>
        callback({
          status: 400,
          messageKey: "analyzer.maintenance.error.certificateNotPdf",
        }),
    );
    await user.click(screen.getByTestId("maintenance-save"));

    const refusal = await screen.findByTestId("maintenance-form-refusal");
    expect(refusal).toHaveTextContent(
      "The event was saved but the certificate was not attached.",
    );
    expect(refusal).not.toHaveTextContent("The event was not saved");
    expect(refusal).toHaveTextContent("no second event is logged");

    updateMaintenanceEvent.mockImplementation((_id, _payload, callback) =>
      callback({ ...calibration, id: "9003" }),
    );
    attachMaintenanceCertificate.mockImplementationOnce(
      (_id, _file, callback) =>
        callback({ ...calibration, id: "9003", certificateFileName: "ok.pdf" }),
    );
    await user.click(screen.getByTestId("maintenance-save"));

    expect(
      await screen.findByTestId("maintenance-notice-success"),
    ).toHaveTextContent("Event updated.");
    expect(createMaintenanceEvent).toHaveBeenCalledTimes(1);
    expect(updateMaintenanceEvent).toHaveBeenCalledWith(
      "9003",
      expect.objectContaining({
        analyzerId: "21",
        eventTypeId: "702",
        version: "1767000000000",
      }),
      expect.any(Function),
    );
    expect(attachMaintenanceCertificate).toHaveBeenCalledTimes(2);
    expect(attachMaintenanceCertificate.mock.calls[1][0]).toBe("9003");
  });

  test("a certificate refused because the event changed while it uploaded sends the user back to the event, not to Save", async () => {
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByTestId("maintenance-log-new"));
    await user.click(
      screen.getByRole("combobox", { name: "Instrument (required)" }),
    );
    await user.click(
      await screen.findByRole("option", {
        name: "Balance B-03 (Analytical balance)",
      }),
    );
    await user.selectOptions(
      screen.getByLabelText("Event type (required)"),
      "702",
    );
    await user.type(
      screen.getByLabelText("Date performed (required)"),
      "2026-12-01",
    );
    await user.upload(
      screen
        .getByTestId("maintenance-certificate-file")
        .querySelector("input[type=file]"),
      new File(["%PDF-1.4"], "late.pdf", { type: "application/pdf" }),
    );
    createMaintenanceEvent.mockImplementation((_payload, callback) =>
      callback({ ...calibration, id: "9003" }),
    );
    attachMaintenanceCertificate.mockImplementationOnce(
      (_id, _file, callback) =>
        callback({
          status: 400,
          messageKey: "analyzer.maintenance.error.changedBeforeSave",
        }),
    );
    const loads = getMaintenanceLog.mock.calls.length;

    await user.click(screen.getByTestId("maintenance-save"));

    const refusal = await screen.findByTestId("maintenance-form-refusal");
    expect(refusal).toHaveTextContent(
      messages["analyzer.maintenance.certificate.notAttached"],
    );
    expect(refusal).toHaveTextContent(
      messages["analyzer.maintenance.certificate.changedWhileAttaching"],
    );
    expect(refusal).not.toHaveTextContent(
      messages["analyzer.maintenance.certificate.retry"],
    );
    await waitFor(() =>
      expect(getMaintenanceLog.mock.calls.length).toBeGreaterThan(loads),
    );
  });

  test("a downtime or cost too large to store is named before saving", async () => {
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByTestId("maintenance-log-new"));
    await user.click(
      screen.getByRole("combobox", { name: "Instrument (required)" }),
    );
    await user.click(
      await screen.findByRole("option", {
        name: "Balance B-03 (Analytical balance)",
      }),
    );
    await user.selectOptions(
      screen.getByLabelText("Event type (required)"),
      "702",
    );
    await user.type(
      screen.getByLabelText("Date performed (required)"),
      "2026-12-01",
    );

    await user.type(screen.getByLabelText("Cost"), "99999999999");
    await user.click(screen.getByTestId("maintenance-save"));

    expect(
      screen.getByText(
        "Downtime is at most 999999.99 hours and cost at most 9999999999.99.",
      ),
    ).toBeInTheDocument();
    expect(createMaintenanceEvent).not.toHaveBeenCalled();
  });

  test("when the list shrinks below the page shown, the page steps back instead of showing an empty table", async () => {
    const user = userEvent.setup();
    const many = Array.from({ length: 21 }, (_, index) => ({
      ...service,
      id: `80${String(index).padStart(2, "0")}`,
      performedDate: `2026-11-${String(index + 1).padStart(2, "0")}`,
    }));
    getMaintenanceLog.mockImplementation((_query, callback) =>
      callback({ events: many, overdue: 0, dueSoon: 0, dueIn30Days: 0 }),
    );
    archiveMaintenanceEvent.mockImplementation((id, callback) => {
      getMaintenanceLog.mockImplementation((_query, reload) =>
        reload({
          events: many.filter((event) => event.id !== id),
          overdue: 0,
          dueSoon: 0,
          dueIn30Days: 0,
        }),
      );
      callback({ ...many.find((event) => event.id === id), archived: true });
    });
    renderPage({ roles: ["Results"], userId: "7" });
    await screen.findAllByTestId(/^maintenance-row-80/);
    await user.click(screen.getByRole("button", { name: "Next page" }));
    const lastRow = screen
      .getAllByTestId(/^maintenance-row-edit-80/)
      .map((button) => button.getAttribute("data-testid"));
    expect(lastRow).toHaveLength(1);

    await user.click(screen.getByTestId(lastRow[0]));
    await user.click(screen.getByTestId("maintenance-archive"));
    const dialog = screen.getByRole("dialog", { name: "Archive this event?" });
    await user.click(
      within(dialog).getByRole("button", { name: /Archive event/ }),
    );

    await waitFor(() =>
      expect(screen.getAllByTestId(/^maintenance-row-edit-80/).length).toBe(20),
    );
  });

  test("an edit sends the version it was opened at, and a save refused because the event changed since says so and reloads the log", async () => {
    const user = userEvent.setup();
    updateMaintenanceEvent.mockImplementation((_id, _payload, callback) =>
      callback({
        status: 400,
        messageKey: "analyzer.maintenance.error.changedBeforeSave",
      }),
    );
    renderPage({ roles: ["Results"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));
    await user.click(screen.getByTestId("maintenance-edit-fields"));
    const loads = getMaintenanceLog.mock.calls.length;

    await user.type(screen.getByLabelText("Notes"), "Fan filter replaced");
    await user.click(screen.getByTestId("maintenance-save"));

    expect(updateMaintenanceEvent).toHaveBeenCalledWith(
      "9001",
      expect.objectContaining({
        notes: "Fan filter replaced",
        version: "1767000000000",
      }),
      expect.any(Function),
    );
    expect(
      await screen.findByTestId("maintenance-form-refusal"),
    ).toHaveTextContent(
      "The event changed after you opened it, so your changes were not saved.",
    );
    await waitFor(() =>
      expect(getMaintenanceLog.mock.calls.length).toBeGreaterThan(loads),
    );
  });

  test("a due date that is not a day keeps Save blocked instead of saving the event without its due date", async () => {
    const user = userEvent.setup();
    renderPage({ roles: ["Results"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));
    await user.click(screen.getByTestId("maintenance-edit-fields"));
    const due = screen.getByLabelText("Valid until / Next due");
    expect(due).toHaveValue("2026-12-31");

    await user.clear(due);
    await user.type(due, "2027-13-04");
    await user.tab();
    expect(due).toHaveValue("2027-13-04");
    await user.click(screen.getByTestId("maintenance-save"));

    expect(updateMaintenanceEvent).not.toHaveBeenCalled();
    expect(due).toHaveValue("2027-13-04");
  });

  test("a day picked in the calendar after a due date that is not a day is the one saved", async () => {
    const user = userEvent.setup();
    updateMaintenanceEvent.mockImplementation((_id, payload, callback) =>
      callback({ ...calibration, ...payload }),
    );
    renderPage({ roles: ["Results"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));
    await user.click(screen.getByTestId("maintenance-edit-fields"));
    const due = screen.getByLabelText("Valid until / Next due");

    await user.clear(due);
    await user.type(due, "2027-13-04");
    await user.tab();
    expect(due).toHaveValue("2027-13-04");
    await user.click(due);
    const calendar = (
      due._flatpickr ||
      due.closest(".cds--date-picker").querySelector("input")._flatpickr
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
    expect(due).toHaveValue(picked);
    await user.click(screen.getByTestId("maintenance-save"));

    expect(updateMaintenanceEvent).toHaveBeenCalledWith(
      "9001",
      expect.objectContaining({ nextDueDate: picked }),
      expect.any(Function),
    );
  });

  test("a due date typed over the one shown is kept as typed and saved", async () => {
    const user = userEvent.setup();
    updateMaintenanceEvent.mockImplementation((_id, payload, callback) =>
      callback({ ...calibration, ...payload }),
    );
    renderPage({ roles: ["Results"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));
    await user.click(screen.getByTestId("maintenance-edit-fields"));
    const due = screen.getByLabelText("Valid until / Next due");

    await user.type(due, "2027-05-01", {
      initialSelectionStart: 0,
      initialSelectionEnd: "2026-12-31".length,
    });
    expect(due).toHaveValue("2027-05-01");
    await user.tab();
    await user.click(screen.getByTestId("maintenance-save"));

    expect(updateMaintenanceEvent).toHaveBeenCalledWith(
      "9001",
      expect.objectContaining({ nextDueDate: "2027-05-01" }),
      expect.any(Function),
    );
  });
});
