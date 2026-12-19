import React from "react";
import { act, render, screen, fireEvent, within } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import EQAParticipantsPage from "../EQAParticipantsPage";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import { getFromOpenElisServer } from "../../utils/Utils";

// Spread the real module: the permission predicate under test must not be
// mocked, or the gate assertions below pass against a stub.
vi.mock("../../utils/Utils", async () => ({
  ...(await vi.importActual("../../utils/Utils")),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

vi.mock("../../common/PageBreadCrumb", () => {
  return {
    default: function MockBreadCrumb() {
      return <div data-testid="breadcrumb">breadcrumb</div>;
    },
  };
});

// Replaced inline utils require

const programSelector = () =>
  screen.getByRole("combobox", {
    name: messages["eqa.enrollment.selectProgram"],
  });

const chooseProgram = (name) => {
  fireEvent.click(programSelector());
  fireEvent.click(screen.getByRole("option", { name }));
};

const mockPrograms = [
  { id: 1, name: "Chemistry PT", isActive: true },
  { id: 2, name: "Hematology PT", isActive: true },
  { id: 3, name: "Inactive Prog", isActive: false },
];

const mockEnrollments = [
  {
    id: 10,
    organizationName: "Hospital A",
    organizationCode: "HA-001",
    district: "Central",
    enrollmentDate: "2025-01-15",
    status: "Active",
    isLocal: true,
    organizationId: 100,
  },
  {
    id: 11,
    organizationName: "Clinic B",
    organizationCode: "CB-002",
    district: "Northern",
    enrollmentDate: "2025-02-01",
    status: "Suspended",
    isLocal: false,
    organizationId: 101,
  },
  {
    id: 12,
    organizationName: "Lab C",
    organizationCode: "LC-003",
    district: "Southern",
    enrollmentDate: "2025-03-10",
    status: "Withdrawn",
    isLocal: false,
    organizationId: 102,
  },
];

const renderPage = ({
  permissions = ["qa.view.eqa", "qa.eqa.provider"],
  roles = [],
} = {}) => {
  return render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{
          userSessionDetails: { authenticated: true, roles, permissions },
          errorLoadingSessionDetails: false,
          isCheckingLogin: () => false,
          logout: vi.fn(),
        }}
      >
        <EQAParticipantsPage />
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );
};

describe("EQAParticipantsPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/eqa/programs") {
        callback(mockPrograms);
      } else if (
        url.includes("/rest/eqa/programs/") &&
        url.includes("/enrollments")
      ) {
        callback(mockEnrollments);
      } else if (url.includes("/rest/eqa/eligible-organizations")) {
        callback([]);
      }
    });
  });

  test("renders page title and subtitle", () => {
    renderPage();
    expect(screen.getByText("Participants")).toBeTruthy();
    expect(
      screen.getByText("Manage organization enrollment in EQA schemes"),
    ).toBeTruthy();
  });

  test("renders breadcrumb", () => {
    renderPage();
    expect(screen.getByTestId("breadcrumb")).toBeTruthy();
  });

  test("shows prompt when no program is selected", () => {
    renderPage();
    expect(
      screen.getByText("Select a scheme to view enrollments"),
    ).toBeTruthy();
  });

  test("populates program selector with active programs only", () => {
    renderPage();
    fireEvent.click(programSelector());
    expect(
      within(
        document.getElementById(
          programSelector().getAttribute("aria-controls"),
        ),
      )
        .getAllByRole("option")
        .map((option) => option.textContent),
    ).toEqual(["Chemistry PT", "Hematology PT"]);
  });

  test("shows enrollments table when program is selected", () => {
    renderPage();
    chooseProgram("Chemistry PT");

    expect(screen.getByText("Hospital A")).toBeTruthy();
    expect(screen.getByText("Clinic B")).toBeTruthy();
    expect(screen.getByText("Lab C")).toBeTruthy();
  });

  test("ignores late enrollments and clears previous rows when switching programs", () => {
    const enrollmentCallbacks = new Map();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/eqa/programs") {
        callback(mockPrograms);
      } else if (url.endsWith("/enrollments")) {
        enrollmentCallbacks.set(url, callback);
      }
    });

    renderPage();
    chooseProgram("Chemistry PT");
    chooseProgram("Hematology PT");

    act(() => {
      enrollmentCallbacks.get("/rest/eqa/programs/2/enrollments")([
        mockEnrollments[1],
      ]);
    });
    expect(screen.getByText("Clinic B")).toBeTruthy();

    act(() => {
      enrollmentCallbacks.get("/rest/eqa/programs/1/enrollments")([
        mockEnrollments[0],
      ]);
    });
    expect(screen.queryByText("Hospital A")).toBeNull();
    expect(screen.getByText("Clinic B")).toBeTruthy();

    chooseProgram("Chemistry PT");
    expect(screen.queryByTestId("enrollments-table")).toBeNull();
  });

  test("renders (This Lab) tag for local organization", () => {
    renderPage();
    chooseProgram("Chemistry PT");

    expect(screen.getByText("This Lab")).toBeTruthy();
  });

  test("renders correct column headers", () => {
    renderPage();
    chooseProgram("Chemistry PT");

    expect(
      screen.getAllByText("Organization Name").length,
    ).toBeGreaterThanOrEqual(1);
    expect(
      screen.getAllByText("Organization Code").length,
    ).toBeGreaterThanOrEqual(1);
    expect(screen.getByText("District")).toBeTruthy();
    expect(screen.getByText("Enrollment Date")).toBeTruthy();
  });

  test("hides enrollment controls from a reader without the provider grant", () => {
    // Provider-lane writes answer 403 for this principal, so the control must
    // not be offered. Reads stay available.
    renderPage({ permissions: ["qa.view.eqa"] });
    chooseProgram("Chemistry PT");
    expect(screen.queryByTestId("enroll-button")).toBeNull();
    // Scoped to the table: WithdrawModal keeps its own Withdraw button in the
    // DOM while closed.
    const rows = within(screen.getByRole("table"));
    for (const control of ["suspend", "withdraw", "reactivate"]) {
      expect(
        rows.queryAllByRole("button", { name: new RegExp(control, "i") }),
      ).toHaveLength(0);
    }
    expect(screen.getByText("Enrollment Date")).toBeTruthy();
  });

  test("shows Enroll Participant button when program is selected", () => {
    renderPage();
    chooseProgram("Chemistry PT");

    expect(screen.getByTestId("enroll-button")).toBeTruthy();
  });

  test("shows empty message when no enrollments", () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/eqa/programs") {
        callback(mockPrograms);
      } else if (url.includes("/enrollments")) {
        callback([]);
      }
    });

    renderPage();
    chooseProgram("Chemistry PT");

    expect(screen.getByTestId("empty-message")).toBeTruthy();
  });

  test("renders status tags with correct types", () => {
    renderPage();
    chooseProgram("Chemistry PT");

    expect(screen.getAllByText("Active").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("Suspended").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("Withdrawn").length).toBeGreaterThanOrEqual(1);
  });

  test("renders status filter dropdown", () => {
    renderPage();
    chooseProgram("Chemistry PT");

    expect(screen.getByTestId("enrollment-status-filter")).toBeTruthy();
  });
});
