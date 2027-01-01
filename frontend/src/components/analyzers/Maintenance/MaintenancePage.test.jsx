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
  getMaintenanceLog,
  verifyMaintenanceEvent,
} from "../../../services/analyzerMaintenanceService";
import messages from "../../../languages/en.json";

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
    verifyMaintenanceEvent.mockImplementation((_id, callback) =>
      callback({ ...calibration, verifiedByUserId: "7" }),
    );
    renderPage({ roles: ["Validation"], userId: "7" });
    await user.click(await screen.findByTestId("maintenance-row-edit-9001"));

    expect(screen.queryByTestId("maintenance-log-new")).not.toBeInTheDocument();
    expect(screen.queryByTestId("maintenance-archive")).not.toBeInTheDocument();
    await user.click(screen.getByTestId("maintenance-verify"));
    expect(verifyMaintenanceEvent).toHaveBeenCalledWith(
      "9001",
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
});
