import React from "react";
import { vi } from "vitest";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/Layout";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import CytologyCaseView from "./CytologyCaseView";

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

vi.mock("../common/QuestionnaireResponse", () => ({ default: () => null }));

import { getFromOpenElisServer } from "../utils/Utils";

const CASE_ID = "6";
const CASE_URL = "/rest/cytology/caseView/" + CASE_ID;

const renderCaseView = ({ messageOverrides = {} } = {}) =>
  render(
    <MemoryRouter initialEntries={["/CytologyCaseView/" + CASE_ID]}>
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
            <Route path="/CytologyCaseView/:cytologySampleId">
              <CytologyCaseView />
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
        status: "PREPARING_SLIDES",
        assignedTechnicianId: null,
        slides: [],
        reports: [],
        blocks: [],
        requests: [],
        techniques: [],
        conclusions: [],
      });
    }
    if (url === "/rest/users/Results/labUnit/Cytology") {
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

describe("CytologyCaseView rollout", () => {
  test("exports a component for OGC-284 rollout", () => {
    expect(CytologyCaseView).toBeTruthy();
  });
});

describe("the prior anatomic-pathology results under the patient band", () => {
  // Every other read answers [], which the panel reads as could not load.
  it("renders the prior results panel directly after the patient header and asks this case's endpoint", async () => {
    getFromOpenElisServer.mockClear();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        return callback({
          labNumber: "CY6",
          patientPK: "1",
          lastName: "B",
          firstName: "A",
          status: "PREPARING_SLIDES",
          assignedTechnicianId: "1",
          slides: [],
          reports: [],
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

const SQUAMOUS_RESULTS = [
  { id: "SQ1", value: "ASC-US" },
  { id: "SQ2", value: "LSIL" },
];
const GLANDULAR_RESULTS = [
  { id: "GL1", value: "AGC" },
  { id: "GL2", value: "AIS" },
];
const DIAGNOSIS_TAG_CASES = [
  {
    category: "EPITHELIAL_CELL_ABNORMALITY",
    results: [...SQUAMOUS_RESULTS, ...GLANDULAR_RESULTS],
    pairs: [
      ["ASC-US", "LSIL"],
      ["AGC", "AIS"],
    ],
    extraLists: {
      "/rest/displayList/CYTOLOGY_DIAGNOSIS_RESULT_EPITHELIAL_CELL_SQUAMOUS":
        SQUAMOUS_RESULTS,
      "/rest/displayList/CYTOLOGY_DIAGNOSIS_RESULT_EPITHELIAL_CELL_GLANDULAR":
        GLANDULAR_RESULTS,
    },
  },
  {
    category: "NON_NEOPLASTIC_CELLULAR_VARIATIONS",
    results: [
      { id: "N1", value: "Metaplasia" },
      { id: "N2", value: "Hyperkeratosis" },
    ],
    pairs: [["Metaplasia", "Hyperkeratosis"]],
  },
  {
    category: "REACTIVE_CELLULAR_CHANGES",
    results: [
      { id: "R1", value: "Inflammation" },
      { id: "R2", value: "Radiation" },
    ],
    pairs: [["Inflammation", "Radiation"]],
  },
  {
    category: "ORGANISMS",
    results: [
      { id: "O1", value: "Trichomonas" },
      { id: "O2", value: "Candida" },
    ],
    pairs: [["Trichomonas", "Candida"]],
  },
  {
    category: "OTHER",
    results: [
      { id: "OT1", value: "Endometrial cells" },
      { id: "OT2", value: "Benign atypia" },
    ],
    pairs: [["Endometrial cells", "Benign atypia"]],
  },
];

describe("stable list keys", () => {
  it("preserves select option and radio DOM identity when earlier items are removed", async () => {
    const callbacks = {};
    const lists = {
      "/rest/displayList/CYTOLOGY_STATUS": [
        { id: "PREPARING_SLIDES", value: "Preparing Slides" },
        { id: "SCREENING", value: "Screening" },
      ],
      "/rest/users/Results/labUnit/Cytology": [
        { id: "10", value: "Tech One" },
        { id: "20", value: "Tech Two" },
      ],
      "/rest/users/Cytopathologist": [
        { id: "30", value: "Cyto One" },
        { id: "40", value: "Cyto Two" },
      ],
      "/rest/displayList/CYTOLOGY_REPORT_TYPES": [
        { id: "CYTOLOGY", value: "Cytology" },
        { id: "FOLLOW_UP", value: "Follow Up" },
      ],
      "/rest/displayList/CYTOLOGY_SPECIMEN_ADEQUACY_SATISFACTION": [
        { id: "SATISFACTORY_FOR_EVALUATION", value: "Satisfactory" },
        { id: "UN_SATISFACTORY_FOR_EVALUATION", value: "Unsatisfactory" },
      ],
      "/rest/displayList/CYTOLOGY_SATISFACTORY_FOR_EVALUATION": [
        { id: "ADEQ_1", value: "Endocervical present" },
        { id: "ADEQ_2", value: "Endocervical absent" },
      ],
    };

    getFromOpenElisServer.mockImplementation((url, callback) => {
      callbacks[url] = callback;
      if (url === CASE_URL) {
        return callback({
          labNumber: "CY6",
          patientPK: "1",
          lastName: "B",
          firstName: "A",
          status: "PREPARING_SLIDES",
          assignedTechnicianId: "10",
          assignedPathologistId: "30",
          slides: [],
          reports: [],
          specimenAdequacy: {
            satisfaction: "SATISFACTORY_FOR_EVALUATION",
            values: [{ id: "ADEQ_1", value: "Endocervical present" }],
          },
          diagnosis: {
            negativeDiagnosis: true,
            diagnosisResultsMaps: [],
          },
        });
      }
      if (lists[url]) {
        return callback(lists[url]);
      }
      return callback([]);
    });

    const { container } = renderCaseView();
    await waitFor(() =>
      expect(
        container.querySelector('#status option[value="SCREENING"]'),
      ).not.toBeNull(),
    );

    const statusOpt = container.querySelector(
      '#status option[value="SCREENING"]',
    );
    const techOpt = container.querySelector(
      '#assignedTechnician option[value="20"]',
    );
    const pathOpt = container.querySelector(
      '#assignedPathologist option[value="40"]',
    );
    const reportOpt = container.querySelector(
      '#report option[value="FOLLOW_UP"]',
    );
    const adequacyOpt = container.querySelector(
      '#specimenAdequacy option[value="UN_SATISFACTORY_FOR_EVALUATION"]',
    );
    const radioInput = container.querySelector('input[value="ADEQ_2"]');
    [statusOpt, techOpt, pathOpt, reportOpt, adequacyOpt, radioInput].forEach(
      (node) => expect(node).not.toBeNull(),
    );

    act(() => {
      Object.entries(lists).forEach(([url, items]) => {
        callbacks[url](items.slice(1));
      });
    });

    expect(container.querySelector('#status option[value="SCREENING"]')).toBe(
      statusOpt,
    );
    expect(
      container.querySelector('#assignedTechnician option[value="20"]'),
    ).toBe(techOpt);
    expect(
      container.querySelector('#assignedPathologist option[value="40"]'),
    ).toBe(pathOpt);
    expect(container.querySelector('#report option[value="FOLLOW_UP"]')).toBe(
      reportOpt,
    );
    expect(
      container.querySelector(
        '#specimenAdequacy option[value="UN_SATISFACTORY_FOR_EVALUATION"]',
      ),
    ).toBe(adequacyOpt);
    expect(container.querySelector('input[value="ADEQ_2"]')).toBe(radioInput);
  });

  it.each(DIAGNOSIS_TAG_CASES)(
    "preserves $category diagnosis tag DOM identity when an earlier tag is removed",
    async ({ category, results, pairs, extraLists = {} }) => {
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url === CASE_URL) {
          return callback({
            labNumber: "CY6",
            patientPK: "1",
            lastName: "B",
            firstName: "A",
            status: "PREPARING_SLIDES",
            assignedTechnicianId: "10",
            slides: [],
            reports: [],
            diagnosis: {
              negativeDiagnosis: false,
              diagnosisResultsMaps: [
                {
                  category,
                  resultType: "DICTIONARY",
                  results,
                },
              ],
            },
          });
        }
        if (extraLists[url]) {
          return callback(extraLists[url]);
        }
        return callback([]);
      });

      renderCaseView();
      await waitFor(() =>
        expect(screen.getByText(pairs[0][1])).toBeInTheDocument(),
      );

      const tagPairs = pairs.map(([first, second]) => {
        const secondTag = screen.getByText(second).closest(".cds--tag");
        const firstClose = screen
          .getByText(first)
          .closest(".cds--tag")
          .querySelector("button");
        expect(secondTag).not.toBeNull();
        expect(firstClose).not.toBeNull();
        return { second, secondTag, firstClose };
      });

      tagPairs.forEach(({ firstClose }) => fireEvent.click(firstClose));

      tagPairs.forEach(({ second, secondTag }) => {
        expect(screen.getByText(second).closest(".cds--tag")).toBe(secondTag);
      });
    },
  );

  it("preserves unsatisfactory adequacy tag DOM identity when an earlier tag is removed", async () => {
    let caseCallback;
    const baseCase = {
      labNumber: "CY6",
      patientPK: "1",
      lastName: "B",
      firstName: "A",
      status: "PREPARING_SLIDES",
      assignedTechnicianId: "10",
      slides: [],
      reports: [],
      specimenAdequacy: {
        satisfaction: "UN_SATISFACTORY_FOR_EVALUATION",
        values: [
          { id: "U1", value: "Broken slide" },
          { id: "U2", value: "Scant cellularity" },
        ],
      },
    };
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        caseCallback = callback;
        return callback(baseCase);
      }
      return callback([]);
    });

    renderCaseView();
    await waitFor(() => screen.getByText("Scant cellularity"));
    const secondTag = screen
      .getByText("Scant cellularity")
      .closest(".cds--tag");
    expect(secondTag).not.toBeNull();

    act(() =>
      caseCallback({
        ...baseCase,
        specimenAdequacy: {
          ...baseCase.specimenAdequacy,
          values: baseCase.specimenAdequacy.values.slice(1),
        },
      }),
    );

    expect(screen.getByText("Scant cellularity").closest(".cds--tag")).toBe(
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
