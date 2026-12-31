import React from "react";
import { vi } from "vitest";
import { act, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import ImmunohistochemistryCaseView from "./ImmunohistochemistryCaseView";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
    postToOpenElisServerForPDF: vi.fn(),
    hasRole: vi.fn(() => true),
  };
});

// Both fetch and render a world of their own that the referral display does
// not depend on.
vi.mock("../resultPage/unified/UnifiedResults", () => ({
  default: () => null,
}));
vi.mock("../common/QuestionnaireResponse", () => ({ default: () => null }));

import { getFromOpenElisServer } from "../utils/Utils";

const CASE_ID = "4";
const CASE_URL = "/rest/immunohistochemistry/caseView/" + CASE_ID;

const renderCaseView = ({ messageOverrides = {} } = {}) =>
  render(
    <MemoryRouter initialEntries={["/ImmunohistochemistryCaseView/" + CASE_ID]}>
      <IntlProvider locale="en" messages={{ ...messages, ...messageOverrides }}>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <UserSessionDetailsContext.Provider
            value={{
              userSessionDetails: {
                userId: "1",
                firstName: "Sam",
                lastName: "Session",
                roles: [],
              },
            }}
          >
            <Route path="/ImmunohistochemistryCaseView/:immunohistochemistrySampleId">
              <ImmunohistochemistryCaseView />
            </Route>
          </UserSessionDetailsContext.Provider>
        </NotificationContext.Provider>
      </IntlProvider>
    </MemoryRouter>,
  );

it("leaves an unassigned case unassigned even when the current user is eligible", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url === CASE_URL) {
      return callback({
        labNumber: "CASE1",
        patientPK: "1",
        status: "IN_PROGRESS",
        assignedTechnicianId: null,
        slides: [],
        reports: [],
        blocks: [],
        requests: [],
        techniques: [],
        conclusions: [],
      });
    }
    if (url === "/rest/users/Results/labUnit/Immunohistochemistry") {
      return callback([{ id: "1", value: "Eligible technician" }]);
    }
    if (url.startsWith("/rest/paginatedDisplayList/")) {
      return callback({
        displayItems: [],
        paging: { totalPages: 1, currentPage: 1 },
      });
    }
    return callback([]);
  });
  renderCaseView();
  await waitFor(() =>
    expect(screen.getByText("Eligible technician")).toBeInTheDocument(),
  );
  expect(document.getElementById("assignedTechnician").value).toBe("");
});

describe("ImmunohistochemistryCaseView rollout", () => {
  test("exports a component for OGC-284 rollout", () => {
    expect(ImmunohistochemistryCaseView).toBeTruthy();
  });
});

describe("the pathology reading a referred case carries", () => {
  // A macroscopic description runs to paragraphs. Shown as a tag, it was cut
  // to one line with an ellipsis and the pathologist could not read the rest.
  it("shows the whole macroscopic description as text, not as a tag, and labels it as the macroscopic description", async () => {
    const description = "Grey-white firm nodule, cut surface whorled. "
      .repeat(8)
      .slice(0, 300)
      .trim();
    expect(description).toHaveLength(300);
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          // Spelt as the case DTO spells it.
          reffered: true,
          status: "IN_PROGRESS",
          assignedTechnicianId: "1",
          assignedPathologistId: "1",
          grossExam: description,
          microscopyExam: "",
          blocks: [],
          slides: [],
          reports: [],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    renderCaseView();

    const text = await waitFor(() => screen.getByText(description));
    expect(text.closest(".cds--tag")).toBeNull();
    expect(
      screen.getByText(messages["pathology.label.grossExam"], { exact: false }),
    ).toBeInTheDocument();
  });

  // A slide's level and stain are what the pathologist reads it by; the
  // referred list showed only its name and location.
  it("shows each referred slide's level and the name of its stain", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          reffered: true,
          status: "IN_PROGRESS",
          assignedTechnicianId: "1",
          assignedPathologistId: "1",
          grossExam: "",
          microscopyExam: "",
          blocks: [
            { id: 1, designation: "A1", cassetteState: "BLOCK", active: true },
          ],
          slides: [
            {
              id: 5,
              designation: "1",
              blockId: 1,
              level: "2",
              stainId: "31",
              active: true,
              location: "Tray 4",
            },
          ],
          stainNames: { 31: "PAS" },
          reports: [],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    renderCaseView();

    const level = await waitFor(() =>
      screen.getByLabelText(messages["pathology.label.level"]),
    );
    expect(level).toHaveValue("2");
    expect(level).toBeDisabled();
    expect(
      screen.getByLabelText(messages["pathology.label.stain"]),
    ).toHaveValue("PAS");
    expect(screen.getByDisplayValue("A1.1")).toBeInTheDocument();
  });
  // Whether each referred slide's label was checked against its block at
  // microtomy, read only here.
  it("tags each referred slide Verified or Unverified, naming who checked it, and tags none with no block on record", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          reffered: true,
          status: "IN_PROGRESS",
          assignedTechnicianId: "1",
          assignedPathologistId: "1",
          grossExam: "",
          microscopyExam: "",
          blocks: [
            { id: 1, designation: "A1", cassetteState: "BLOCK", active: true },
          ],
          slides: [
            { id: 5, designation: "1", blockId: 1, active: true },
            { id: 6, designation: "2", blockId: 1, active: true },
            { id: 7, designation: "9", blockId: null, active: true },
          ],
          labelVerifications: {
            5: { verifiedAt: "09/11/2026 10:05", verifiedBy: "Tech, Tina" },
          },
          reports: [],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    renderCaseView();

    const slideCell = (name) =>
      screen.getByDisplayValue(name).closest(".cds--css-grid-column");
    await waitFor(() => screen.getByDisplayValue("A1.1"));

    expect(slideCell("A1.1")).toHaveTextContent(
      messages["pathology.badge.verified"],
    );
    expect(
      slideCell("A1.1").querySelector(
        ".pathology-case-view__label-verification",
      ),
    ).toHaveAttribute("title", "Verified by Tech, Tina on 09/11/2026 10:05");
    expect(slideCell("A1.2")).toHaveTextContent(
      messages["pathology.badge.unverified"],
    );
    expect(slideCell("9").querySelector(".cds--tag")).toBeNull();
  });

  // How far each referred slide got at staining and coverslipping, read
  // only here, and nothing for a slide with neither recorded.
  it("tags each referred slide with its stain status and a named coverslip QC, and tags neither where none was recorded", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          reffered: true,
          status: "IN_PROGRESS",
          assignedTechnicianId: "1",
          assignedPathologistId: "1",
          grossExam: "",
          microscopyExam: "",
          blocks: [
            { id: 1, designation: "A1", cassetteState: "BLOCK", active: true },
          ],
          slides: [
            {
              id: 5,
              designation: "1",
              blockId: 1,
              active: true,
              stainStatus: "STAINED",
              coverslipQc: "PASS",
            },
            {
              id: 6,
              designation: "2",
              blockId: 1,
              active: true,
              stainStatus: "UNSATISFACTORY",
            },
            { id: 7, designation: "9", blockId: null, active: true },
          ],
          labelVerifications: {},
          reports: [],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    renderCaseView();

    const slideCell = (name) =>
      screen.getByDisplayValue(name).closest(".cds--css-grid-column");
    await waitFor(() => screen.getByDisplayValue("A1.1"));

    expect(slideCell("A1.1")).toHaveTextContent(
      messages["pathology.badge.stained"],
    );
    // Away from its column a QC result says what passed.
    expect(slideCell("A1.1")).toHaveTextContent(
      messages["pathology.badge.coverslipQcResult"].replace(
        "{result}",
        messages["pathology.badge.qcPassed"],
      ),
    );
    expect(slideCell("A1.2")).toHaveTextContent(
      messages["pathology.badge.unsatisfactory"],
    );
    expect(slideCell("A1.2")).not.toHaveTextContent(
      messages["pathology.badge.qcAwaiting"],
    );
    expect(slideCell("9").querySelector(".cds--tag")).toBeNull();
  });

  // The referred case serves each request that is not cancelled as its id
  // and instruction. Two requests may ask for the same thing in the same
  // words, so a tag is keyed on the request, not on what it says.
  it("tags the instruction of every request the referred case serves, keyed on the request", async () => {
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => {});
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          reffered: true,
          status: "IN_PROGRESS",
          assignedTechnicianId: "1",
          assignedPathologistId: "1",
          grossExam: "",
          microscopyExam: "",
          blocks: [],
          slides: [],
          reports: [],
          requests: [
            { id: 21, value: "Two deeper levels" },
            { id: 22, value: "Two deeper levels" },
            { id: 23, value: "PAS on A1.1" },
          ],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    renderCaseView();

    await waitFor(() => screen.getByText("PAS on A1.1"));
    expect(screen.getAllByText("Two deeper levels")).toHaveLength(2);
    screen
      .getAllByText(/Two deeper levels|PAS on A1\.1/)
      .forEach((label) => expect(label.closest(".cds--tag")).not.toBeNull());
    expect(
      consoleError.mock.calls.filter((args) => /\bkey\b/.test(args.join(" "))),
    ).toEqual([]);
    consoleError.mockRestore();
  });
});

describe("the prior anatomic-pathology results under the patient band", () => {
  it("renders the prior results panel directly after the patient header and asks this case's endpoint", async () => {
    // The tests above leave their calls on the shared mock.
    getFromOpenElisServer.mockClear();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          patientPK: "1",
          lastName: "B",
          firstName: "A",
          status: "IN_PROGRESS",
          assignedTechnicianId: "1",
          assignedPathologistId: "1",
          blocks: [],
          slides: [],
          reports: [],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    renderCaseView();
    await waitFor(() =>
      expect(document.querySelector(".patient-header2")).not.toBeNull(),
    );

    const panel = screen.getByTestId("prior-results").closest(".prior-results");
    expect(panel.previousElementSibling).toContainElement(
      document.querySelector(".patient-header2"),
    );
    expect(
      getFromOpenElisServer.mock.calls.filter(
        ([url]) => url === CASE_URL + "/priorResults",
      ),
    ).toHaveLength(1);
  });
});

describe("stable list keys", () => {
  it("renders technique and conclusion tags without key warnings and preserves identity", async () => {
    const originalError = console.error.bind(console);
    const keyWarnings = [];
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation((...args) => {
        if (/\bkey\b/.test(args.join(" "))) {
          keyWarnings.push(args);
          return;
        }
        originalError(...args);
      });
    let caseCallback;
    const baseCase = {
      labNumber: "ACC4",
      reffered: true,
      status: "IN_PROGRESS",
      assignedTechnicianId: "1",
      assignedPathologistId: "1",
      grossExam: "",
      microscopyExam: "",
      blocks: [],
      slides: [],
      reports: [],
      requests: [],
      techniques: [
        { id: "11", value: "H&E" },
        { id: "12", value: "PAS" },
      ],
      conclusions: [
        { id: "21", value: "Benign" },
        { id: "22", value: "Atypical" },
      ],
    };
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        caseCallback = callback;
        return callback(baseCase);
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    try {
      renderCaseView();
      await waitFor(() => screen.getByText("PAS"));
      const pasTag = screen.getByText("PAS").closest(".cds--tag");
      const atypicalTag = screen.getByText("Atypical").closest(".cds--tag");
      expect(pasTag).not.toBeNull();
      expect(atypicalTag).not.toBeNull();

      act(() =>
        caseCallback({
          ...baseCase,
          techniques: baseCase.techniques.slice(1),
          conclusions: baseCase.conclusions.slice(1),
        }),
      );

      expect(screen.getByText("PAS").closest(".cds--tag")).toBe(pasTag);
      expect(screen.getByText("Atypical").closest(".cds--tag")).toBe(
        atypicalTag,
      );
      expect(keyWarnings).toEqual([]);
    } finally {
      consoleError.mockRestore();
    }
  });

  it("preserves select option DOM identity when earlier items are removed", async () => {
    const callbacks = {};
    const lists = {
      "/rest/displayList/IMMUNOHISTOCHEMISTRY_STATUS": [
        { id: "IN_PROGRESS", value: "In Progress" },
        { id: "READY_PATHOLOGIST", value: "Ready for Pathologist" },
      ],
      "/rest/users/Results/labUnit/Immunohistochemistry": [
        { id: "10", value: "Tech One" },
        { id: "20", value: "Tech Two" },
      ],
      "/rest/users/Pathologist": [
        { id: "30", value: "Path One" },
        { id: "40", value: "Path Two" },
      ],
      "/rest/displayList/IMMUNOHISTOCHEMISTRY_REPORT_TYPES": [
        { id: "BREAST_CANCER_HORMONE_RECEPTOR", value: "Breast Cancer" },
        { id: "IMMUNOHISTOCHEMISTRY", value: "IHC" },
      ],
      "/rest/displayList/IHC_BREAST_CANCER_REPORT_INTENSITY": [
        { id: "INT_1", value: "Mild" },
        { id: "INT_2", value: "Strong" },
      ],
      "/rest/displayList/IHC_BREAST_CANCER_REPORT_MOLE_SUBTYPE": [
        { id: "SUB_1", value: "Luminal A" },
        { id: "SUB_2", value: "HER2 Enriched" },
      ],
    };

    getFromOpenElisServer.mockImplementation((url, callback) => {
      callbacks[url] = callback;
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          reffered: false,
          status: "IN_PROGRESS",
          assignedTechnicianId: "10",
          assignedPathologistId: "30",
          blocks: [],
          slides: [],
          reports: [{ id: 1, reportType: "BREAST_CANCER_HORMONE_RECEPTOR" }],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (lists[url]) {
        return callback(lists[url]);
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    const { container } = renderCaseView();
    await waitFor(() =>
      expect(container.querySelector('[id="0_toggle"]')).not.toBeNull(),
    );
    fireEvent.click(container.querySelector('[id="0_toggle"]'));
    await waitFor(() =>
      expect(
        container.querySelector('#erIntensity_0 option[value="Strong"]'),
      ).not.toBeNull(),
    );

    const statusOpt = container.querySelector(
      '#status option[value="READY_PATHOLOGIST"]',
    );
    const techOpt = container.querySelector(
      '#assignedTechnician option[value="20"]',
    );
    const pathOpt = container.querySelector(
      '#assignedPathologist option[value="40"]',
    );
    const reportOpt = container.querySelector(
      '#report option[value="IMMUNOHISTOCHEMISTRY"]',
    );
    const erOpt = container.querySelector(
      '#erIntensity_0 option[value="Strong"]',
    );
    const prOpt = container.querySelector(
      '#prIntensity_0 option[value="Strong"]',
    );
    const subtypeOpt = container.querySelector(
      '#molecularSubType_0 option[value="HER2 Enriched"]',
    );

    [statusOpt, techOpt, pathOpt, reportOpt, erOpt, prOpt, subtypeOpt].forEach(
      (node) => expect(node).not.toBeNull(),
    );

    act(() => {
      Object.entries(lists).forEach(([url, items]) => {
        callbacks[url](items.slice(1));
      });
    });

    expect(
      container.querySelector('#status option[value="READY_PATHOLOGIST"]'),
    ).toBe(statusOpt);
    expect(
      container.querySelector('#assignedTechnician option[value="20"]'),
    ).toBe(techOpt);
    expect(
      container.querySelector('#assignedPathologist option[value="40"]'),
    ).toBe(pathOpt);
    expect(
      container.querySelector('#report option[value="IMMUNOHISTOCHEMISTRY"]'),
    ).toBe(reportOpt);
    expect(
      container.querySelector('#erIntensity_0 option[value="Strong"]'),
    ).toBe(erOpt);
    expect(
      container.querySelector('#prIntensity_0 option[value="Strong"]'),
    ).toBe(prOpt);
    expect(
      container.querySelector(
        '#molecularSubType_0 option[value="HER2 Enriched"]',
      ),
    ).toBe(subtypeOpt);
  });

  it("preserves coded conclusion tag DOM identity when an earlier tag is removed", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "ACC4",
          reffered: false,
          status: "IN_PROGRESS",
          assignedTechnicianId: "10",
          assignedPathologistId: "30",
          blocks: [],
          slides: [],
          reports: [{ id: 1, reportType: "IMMUNOHISTOCHEMISTRY" }],
          requests: [],
          techniques: [],
          conclusions: [],
        });
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [
            { id: "C1", value: "Positive control valid" },
            { id: "C2", value: "Focal staining" },
          ],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });

    const { container } = renderCaseView();
    await waitFor(() =>
      expect(container.querySelector('[id="0_toggle"]')).not.toBeNull(),
    );
    fireEvent.click(container.querySelector('[id="0_toggle"]'));
    const input = await waitFor(() =>
      container.querySelector("#conclusion-input"),
    );
    expect(input).not.toBeNull();
    await userEvent.click(input);
    await userEvent.click(
      await screen.findByRole("option", { name: "Positive control valid" }),
    );
    await userEvent.click(
      await screen.findByRole("option", { name: "Focal staining" }),
    );
    await userEvent.keyboard("{Escape}");

    const secondTag = screen.getByText("Focal staining").closest(".cds--tag");
    const firstClose = screen
      .getByText("Positive control valid")
      .closest(".cds--tag")
      .querySelector("button");
    expect(secondTag).not.toBeNull();
    expect(firstClose).not.toBeNull();

    fireEvent.click(firstClose);

    expect(screen.getByText("Focal staining").closest(".cds--tag")).toBe(
      secondTag,
    );
  });
});

describe("the loading spinner", () => {
  it("shows the translated dashboard.loading text while the first load is pending", () => {
    getFromOpenElisServer.mockImplementation(() => {});

    renderCaseView({
      messageOverrides: { "dashboard.loading": "Cargando panel..." },
    });

    expect(screen.getByText("Cargando panel...")).toBeInTheDocument();
  });
});
