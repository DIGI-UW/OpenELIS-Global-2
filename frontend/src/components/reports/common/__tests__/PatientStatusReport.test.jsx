import React from "react";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

/**
 * The patient report holds the patient the way the results entry page does:
 * choosing one puts the search away and leaves a tag naming them, with a way
 * back to the search and a way to clear. The long result list used to stay on
 * screen under the chosen patient, so nothing said who the report was for.
 */

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
    encodeDate: (date) => date,
  },
}));

vi.mock("../../../utils/Utils", () => utilsMock);

vi.mock("../../../layout/contexts", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification: vi.fn(),
  }),
  ConfigurationContext: React.createContext({
    configurationProperties: { restrictFreeTextRefSiteEntry: "false" },
  }),
}));

const PATIENT = {
  patientPK: "123",
  firstName: "Ada",
  lastName: "Lovelace",
  subjectNumber: "S-1",
};

vi.mock("../../../patient/SearchPatientForm", () => ({
  __esModule: true,
  default: ({ getSelectedPatient }) => (
    <button
      type="button"
      data-testid="mock-patient-search"
      onClick={() => getSelectedPatient(PATIENT)}
    >
      pick a patient
    </button>
  ),
}));

import PatientStatusReport from "../PatientStatusReport";
import NonConformityNotification from "../../study/NonConformityNotification";

const renderReport = () => {
  utilsMock.getFromOpenElisServer.mockImplementation((url, callback) =>
    callback([]),
  );
  return render(
    <IntlProvider locale="en" messages={messages}>
      <PatientStatusReport
        report="patientCILNSP_vreduit"
        id="openreports.patientTestStatus"
      />
    </IntlProvider>,
  );
};

describe("Patient report patient selection", () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it("puts the search away behind a tag naming the patient, and brings it back", async () => {
    const user = userEvent.setup();
    renderReport();

    expect(screen.getByTestId("selected-patient")).toHaveTextContent("None");
    expect(screen.getByTestId("mock-patient-search")).toBeInTheDocument();

    await user.click(screen.getByTestId("mock-patient-search"));

    expect(screen.getByTestId("selected-patient")).toHaveTextContent(
      "Ada Lovelace (S-1)",
    );
    expect(screen.queryByTestId("mock-patient-search")).not.toBeInTheDocument();

    await user.click(screen.getByTestId("select-another-patient"));

    expect(screen.getByTestId("mock-patient-search")).toBeInTheDocument();
    expect(screen.getByTestId("selected-patient")).toHaveTextContent(
      "Ada Lovelace",
    );
  });

  it("clears the patient and shows the search again", async () => {
    const user = userEvent.setup();
    renderReport();

    await user.click(screen.getByTestId("mock-patient-search"));
    await user.click(screen.getByTestId("clear-patient"));

    expect(screen.getByTestId("selected-patient")).toHaveTextContent("None");
    expect(screen.getByTestId("mock-patient-search")).toBeInTheDocument();
    expect(screen.queryByTestId("clear-patient")).not.toBeInTheDocument();
  });
});

describe("Report site", () => {
  let open;

  beforeEach(() => {
    open = vi.spyOn(window, "open").mockImplementation(() => null);
    utilsMock.getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.includes("SAMPLE_PATIENT_REFERRING_CLINIC")) {
        callback([{ id: "3", value: "Kampala Clinic" }]);
      } else if (url.endsWith("refferingSiteId=3")) {
        callback([{ id: "31", value: "Pediatrics" }]);
      } else {
        callback([]);
      }
    });
  });

  afterEach(() => {
    open.mockRestore();
    vi.clearAllMocks();
  });

  const renderPage = (page) =>
    render(
      <IntlProvider locale="en" messages={messages}>
        {page}
      </IntlProvider>,
    );

  const siteBox = () => document.getElementById("siteName");

  const chooseSite = async (user) => {
    await user.type(siteBox(), "kam");
    await user.click(screen.getByText("Kampala Clinic"));
  };

  const print = async (user) => {
    await user.click(
      screen.getByRole("button", { name: "Generate Printable Version" }),
    );
    return new URL(open.mock.lastCall[0], "http://localhost").searchParams;
  };

  it("leaves a cleared site and its department out of the patient report", async () => {
    const user = userEvent.setup();
    renderPage(<PatientStatusReport report="patient" id="report.select.site" />);
    await chooseSite(user);
    await user.selectOptions(
      document.getElementById("requesterDepartmentId"),
      "Pediatrics",
    );
    const chosen = await print(user);
    expect(chosen.get("referringSiteId")).toBe("3");
    expect(chosen.get("referringSiteDepartmentId")).toBe("31");

    await user.clear(siteBox());

    const cleared = await print(user);
    expect(cleared.get("referringSiteId")).toBe("");
    expect(cleared.get("referringSiteDepartmentId")).toBe("");
  });

  it("shows no department while the list for the cleared site loads", async () => {
    const user = userEvent.setup();
    renderPage(<PatientStatusReport report="patient" id="report.select.site" />);
    await chooseSite(user);
    const department = document.getElementById("requesterDepartmentId");
    await user.selectOptions(department, "Pediatrics");
    utilsMock.getFromOpenElisServer.mockImplementation(() => {});
    await user.clear(siteBox());

    expect(department).toHaveValue("");
  });

  it("offers no department of the cleared site", async () => {
    const user = userEvent.setup();
    renderPage(<PatientStatusReport report="patient" id="report.select.site" />);
    await chooseSite(user);
    utilsMock.getFromOpenElisServer.mockImplementation(() => {});
    await user.clear(siteBox());

    expect(screen.queryByRole("option", { name: "Pediatrics" })).toBeNull();
  });

  it("ignores the departments of a site that was cleared before they arrived", async () => {
    const user = userEvent.setup();
    const held = [];
    utilsMock.getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.includes("SAMPLE_PATIENT_REFERRING_CLINIC")) {
        callback([{ id: "3", value: "Kampala Clinic" }]);
      } else if (url.endsWith("refferingSiteId=3")) {
        held.push(callback);
      } else {
        callback([]);
      }
    });
    renderPage(<PatientStatusReport report="patient" id="report.select.site" />);
    await chooseSite(user);
    await user.clear(siteBox());

    act(() => held[0]([{ id: "31", value: "Pediatrics" }]));

    expect(screen.queryByRole("option", { name: "Pediatrics" })).toBeNull();
  });

  it("leaves a cleared site out of the non-conformity notification", async () => {
    const user = userEvent.setup();
    renderPage(
      <NonConformityNotification report="notification" id="report.select.site" />,
    );
    await chooseSite(user);
    expect((await print(user)).get("selectList.selection")).toBe("3");

    await user.clear(siteBox());

    expect((await print(user)).get("selectList.selection")).toBe("");
  });
});
