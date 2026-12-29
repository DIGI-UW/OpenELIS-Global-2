/**
 * The pathology case view on the shared case-view shell.
 *
 * The screen it replaced was a flat form whose pathologist blocks were removed
 * from the page entirely for anyone without the role, so a technician could
 * not tell that a reading step existed at all, and whose stage select, header
 * and summary each described the case in their own way. These tests pin what
 * the shell is for: eleven sections that are always present whatever the
 * status or the role, state that is derived rather than stored, counts taken
 * from the rows themselves, and a save that still posts exactly what it always
 * posted.
 */
import React from "react";
import { vi } from "vitest";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider, createIntl } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../languages/en.json";
import { NotificationContext, ConfigurationContext } from "../layout/contexts";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import PathologyCaseView from "./PathologyCaseView";
import { PATHOLOGY_STAGES, stageDisplayKey } from "./pathologyStages";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    postToOpenElisServerForPDF: vi.fn(),
    hasRole: vi.fn(() => false),
    // The diagnosis search's one request, answered with one entry so the
    // picker is live (an empty dictionary disables it).
    fetchFromOpenElisServer: vi.fn((url) =>
      Promise.resolve(
        url.startsWith("/rest/pathology/conclusionEntries")
          ? {
              items: [{ id: "3", value: "Adenocarcinoma", code: "8140/3" }],
              total: 1,
            }
          : [],
      ),
    ),
  };
});

vi.mock("../common/textMacro/TextMacroService", async (importOriginal) => ({
  ...(await importOriginal()),
  getTextMacros: vi.fn(() => Promise.resolve([])),
}));

import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  postToOpenElisServerJsonResponse,
  hasRole,
} from "../utils/Utils";
import { getTextMacros } from "../common/textMacro/TextMacroService";
import { TEXT_MACRO_CONTEXTS } from "../admin/textMacro/textMacroConfig";

const CASE_ID = "9";
const CASE_URL = "/rest/pathology/caseView/" + CASE_ID;

const intl = createIntl({ locale: "en", messages });

// Listed here rather than read from the module the screen renders from, so a
// section silently renumbered, renamed or dropped fails this file instead of
// agreeing with itself.
const EXPECTED_SECTIONS = [
  [1, "pathology.section.caseInfo"],
  [2, "pathology.stage.grossing"],
  [3, "pathology.stage.decalcification"],
  [4, "pathology.stage.processing"],
  [5, "pathology.stage.embedding"],
  [6, "pathology.stage.microtomy"],
  [7, "pathology.stage.staining"],
  [8, "pathology.stage.coverslipping"],
  [9, "pathology.section.review"],
  [10, "pathology.section.findings"],
  [11, "common.reports"],
];

const sectionHeading = (number, titleKey) =>
  intl.formatMessage(
    { id: "caseView.label.numberedSection" },
    { number, title: messages[titleKey] },
  );

const caseAtStage = (status, overrides = {}) => ({
  pathologySampleId: CASE_ID,
  patientPK: "1",
  labNumber: "ACC9",
  firstName: "Ama",
  lastName: "Doe",
  sex: "F",
  status,
  assignedTechnicianId: "7",
  assignedTechnician: "Tina Tech",
  assignedPathologistId: "8",
  assignedPathologist: "Paula Path",
  grossExam: "",
  // Flagged, so the stage-order and stage-switch tests below see only the rule
  // they are about; the tests of the flag itself set it.
  decalcificationRequired: true,
  microscopyExam: "",
  conclusionText: "",
  reviewNotes: "",
  referToImmunoHistoChemistry: false,
  referredToIhc: false,
  ihcCaseId: null,
  // As the server answers where Under Pathologist Review is switched off: the
  // case is read at Ready for Pathologist, and the reading is open from there
  // until a release; the tests of Begin review and the queue set their own.
  readingStage: "READY_PATHOLOGIST",
  findingsOpen: status === "READY_PATHOLOGIST" || status === "UNDER_REVIEW",
  blocks: [],
  slides: [],
  reports: [],
  requests: [],
  techniques: [],
  conclusions: [],
  immunoHistoChemistryTestIds: [],
  // The fields the case read carries for a move, stated rather than left
  // out: this file's tests are about the sections, so the case names no
  // stage to move to and the bar holds Discard and Save only.
  nextStage: null,
  previousStage: null,
  runReference: null,
  runReferenceEditable: false,
  stageEvents: [],
  // As the server answers for a case that was released when it was signed
  // out; a case set to Completed without a release says so itself.
  releasable: status === "READY_PATHOLOGIST" || status === "UNDER_REVIEW",
  ...overrides,
});

let servedCase;
let tissueCatalogue;
let stainCatalogue;

const addNotification = vi.fn();

const renderCaseView = (configurationProperties) => {
  const tree = (
    <MemoryRouter initialEntries={["/PathologyCaseView/" + CASE_ID]}>
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification,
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
            <Route path="/PathologyCaseView/:pathologySampleId">
              <PathologyCaseView />
            </Route>
          </UserSessionDetailsContext.Provider>
        </NotificationContext.Provider>
      </IntlProvider>
    </MemoryRouter>
  );

  // Without a provider the context serves its own null default, which is the
  // shape a screen rendered outside Layout actually sees.
  return render(
    configurationProperties ? (
      <ConfigurationContext.Provider value={{ configurationProperties }}>
        {tree}
      </ConfigurationContext.Provider>
    ) : (
      tree
    ),
  );
};

const section = (id) => document.getElementById(id);

// The stage the action bar reads out, there once the case has loaded.
const stageReadout = () => document.getElementById("caseStage");

const caseInfoValue = (labelText) => {
  const rows = Array.from(
    section("pathology-section-case-info").querySelectorAll(
      ".cds--structured-list-row",
    ),
  );
  const row = rows.find(
    (candidate) => candidate.children[0].textContent === labelText,
  );
  return row.children[1].textContent;
};

const summaryRow = (labelText) =>
  Array.from(document.querySelectorAll(".case-view__summary-row")).find(
    (candidate) => candidate.children[0].textContent === labelText,
  );

// The row's value, without the label it starts with and without the sentence
// the row adds for a screen reader, which carries its own title text.
const summaryValue = (labelText) => {
  const row = summaryRow(labelText);
  const hidden = row.querySelector(".cds--visually-hidden");
  return row.textContent
    .slice(labelText.length)
    .replace(hidden ? hidden.textContent : "", "");
};

// Scoped to the rail, because the summary row names the same requests for a
// screen reader and would otherwise answer the same query.
const rail = () => within(document.querySelector(".case-view__rail"));

const caseFetchCount = () =>
  getFromOpenElisServer.mock.calls.filter(([url]) => url === CASE_URL).length;

// Rows as the server serves them once it has named them.
const savedBlock = (id, designation, overrides = {}) => ({
  id,
  designation,
  barcode: "ACC9." + designation,
  cassetteState: "CASSETTE",
  active: true,
  location: "",
  ...overrides,
});

const savedSlide = (id, designation, blockId, overrides = {}) => ({
  id,
  designation,
  blockId,
  barcode: "ACC9.A1." + designation,
  active: true,
  location: "",
  ...overrides,
});

// One row of a list, found by the identifier it shows rather than by its
// position, so a hidden deactivated row cannot shift what a test is looking at.
const rowIn = (sectionId, identifier) =>
  within(section(sectionId))
    .getByText(identifier, {
      selector: ".pathology-case-view__row-designation",
    })
    .closest(".pathology-case-view__row");

const queryRowIn = (sectionId, identifier) =>
  within(section(sectionId)).queryByText(identifier, {
    selector: ".pathology-case-view__row-designation",
  });

const pendingRows = (sectionId) =>
  within(section(sectionId)).queryAllByText(
    messages["pathology.label.designationPending"],
    { selector: ".pathology-case-view__row-designation" },
  );

const deactivateCassette = (designation) =>
  intl.formatMessage(
    { id: "pathology.action.deactivateCassette" },
    { designation },
  );

const newCassette = (position) =>
  intl.formatMessage({ id: "pathology.label.newCassette" }, { position });

const newSlide = (position) =>
  intl.formatMessage({ id: "pathology.label.newSlide" }, { position });

const removeName = (name) =>
  intl.formatMessage({ id: "common.removeSelection" }, { name });

const addCassetteButton = () =>
  screen.getByRole("button", {
    name: messages["pathology.action.addCassette"],
  });

// The Add slide of the block it is named after.
const addSlideTo = (designation) =>
  screen.getByRole("button", {
    name: intl.formatMessage(
      { id: "pathology.action.addSlideTo" },
      { designation },
    ),
  });

// The control that opens and closes a block's slides, named after the block.
const slidesToggle = (designation) =>
  screen.getByRole("button", {
    name: intl.formatMessage(
      { id: "pathology.label.slidesOf" },
      { designation },
    ),
  });

// A block's group in the microtomy section: its header and its slides.
const slideGroup = (designation) =>
  slidesToggle(designation).closest(".pathology-case-view__group");

const slideGroupBody = (designation) =>
  document.getElementById(
    slidesToggle(designation).getAttribute("aria-controls"),
  );

// Named after the row it sits in, so the label starts with the field's word.
const stainCombobox = (row) =>
  within(row).getByRole("combobox", {
    name: new RegExp("^" + messages["pathology.label.stain"]),
  });

const reasonField = () =>
  within(screen.getByRole("dialog")).getByLabelText(messages["common.reason"]);

const pressEnter = (element) =>
  fireEvent.keyDown(element, {
    key: "Enter",
    code: "Enter",
    keyCode: 13,
    which: 13,
  });

const saveDraftButton = () =>
  screen.getByRole("button", { name: messages["caseView.action.saveDraft"] });

const postedCase = async () => {
  fireEvent.click(saveDraftButton());
  await waitFor(() =>
    expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
  );
  return JSON.parse(postToOpenElisServerFullResponse.mock.calls.at(-1)[1]);
};

// By its own text: the role query bundled with this Testing Library names a
// disabled button by its title, and Carbon puts an English word before a
// danger button's label.
const buttonWithText = (container, text) =>
  within(container).getByText(text, { selector: "button" });

const showDeactivatedSwitch = (sectionId) =>
  within(section(sectionId)).queryByRole("switch", {
    name: messages["caseView.action.showDeactivated"],
  });

beforeEach(() => {
  getFromOpenElisServer.mockReset();
  postToOpenElisServerFullResponse.mockReset();
  postToOpenElisServerJsonResponse.mockReset();
  addNotification.mockReset();
  hasRole.mockReset();
  hasRole.mockReturnValue(false);
  servedCase = caseAtStage("GROSSING");
  tissueCatalogue = [
    { id: "21", value: "Skin" },
    { id: "22", value: "Bone" },
  ];
  stainCatalogue = [
    { id: "31", value: "H&E" },
    { id: "32", value: "PAS" },
  ];
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url === "/rest/dictionary/category/pathology_tissue_types") {
      return callback(tissueCatalogue);
    }
    if (url === "/rest/dictionary/category/Pathology%20Stains") {
      return callback(stainCatalogue);
    }
    if (url === CASE_URL) {
      // A copy per fetch: the screen stamps the session user onto an
      // unassigned case, and that must not leak into the next fetch.
      return callback({ ...servedCase });
    }
    if (url.startsWith("/rest/paginatedDisplayList/")) {
      return callback({
        displayItems: [],
        paging: { totalPages: 1, currentPage: 1 },
      });
    }
    return callback([]);
  });
});

describe("PathologyCaseView sections", () => {
  it.each(PATHOLOGY_STAGES)(
    "keeps all eleven sections on the page with the case at %s",
    async (status) => {
      servedCase = caseAtStage(status);
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());

      EXPECTED_SECTIONS.forEach(([number, titleKey]) => {
        expect(
          screen.getByText(sectionHeading(number, titleKey)),
        ).toBeInTheDocument();
      });
    },
  );

  it("opens the section the bench is working on and leaves case information collapsed", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      screen.getByRole("button", { name: /1\. Case Information/ }),
    ).toHaveAttribute("aria-expanded", "false");
    expect(
      screen.getByRole("button", { name: /2\. Grossing/ }),
    ).toHaveAttribute("aria-expanded", "true");
  });

  it("names the case in its own page heading", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      screen.getByRole("heading", {
        // Two Sections deep, as every case view in this application sizes
        // its title.
        level: 3,
        name: intl.formatMessage(
          { id: "pathology.label.caseTitle" },
          { labNumber: "ACC9" },
        ),
      }),
    ).toBeInTheDocument();
  });

  it("reads the stage out as the status, in the user's language", async () => {
    servedCase = caseAtStage("MICROTOMY");
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(stageReadout()).toHaveTextContent(
      messages["common.status"] + " " + messages["pathology.stage.microtomy"],
    );
    expect(screen.queryByText("MICROTOMY")).not.toBeInTheDocument();
  });

  it("keeps the grossing description open beside the reading the pathologist is writing", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("READY_PATHOLOGIST");
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      screen.getByRole("button", { name: /2\. Grossing/ }),
    ).toHaveAttribute("aria-expanded", "true");
    expect(
      screen.getByRole("button", { name: /10\. Findings & Conclusion/ }),
    ).toHaveAttribute("aria-expanded", "true");
  });

  it("badges grossing complete on the work recorded there, not on where the case has got to", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("COMPLETED", {
      grossExam: "Firm tan nodule, 20mm",
      blocks: [{ id: "1", blockNumber: 1 }],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      within(section("pathology-section-grossing")).getByText(
        messages["common.complete"],
      ),
    ).toBeInTheDocument();
  });

  // A completed case has been through every bench stage by definition, so if
  // the badge followed the case's position rather than the record, this is
  // where it would be at its most wrong: five sections claiming work while
  // their own bodies say OpenELIS records nothing at them yet, and grossing
  // claiming a description nobody wrote.
  it("badges nothing on a completed case whose bench work was never recorded", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("COMPLETED");
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    [
      "pathology-section-grossing",
      "pathology-section-decalcification",
      "pathology-section-processing",
      "pathology-section-embedding",
      "pathology-section-microtomy",
      "pathology-section-staining",
      "pathology-section-coverslipping",
      "pathology-section-reports",
    ].forEach((id) => {
      expect(
        within(section(id)).queryByText(messages["common.complete"]),
      ).not.toBeInTheDocument();
    });
  });

  it("badges the review section with the requests the case is still waiting on", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("READY_PATHOLOGIST", {
      requests: [
        { id: "1", instruction: "Deeper sections", status: "OPENED" },
        { id: "2", instruction: "Special stain", status: "OPENED" },
      ],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      within(section("pathology-section-review")).getByText(
        intl.formatMessage(
          { id: "pathology.badge.openRequestCount" },
          { count: 2 },
        ),
      ),
    ).toBeInTheDocument();
  });

  // Inversion test: the badge is the request rows counted, and nothing else,
  // so the same two requests with nothing left open on them badge nothing at
  // all rather than announcing a count of none.
  it("badges nothing on a review whose requests have all been closed", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("READY_PATHOLOGIST", {
      requests: [
        { id: "1", instruction: "Deeper sections", status: "COMPLETED" },
        { id: "2", instruction: "Special stain", status: "CANCELLED" },
      ],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      within(section("pathology-section-review")).queryByText(/\d+ open/),
    ).not.toBeInTheDocument();
  });

  // The bench completes requests from a read-only review, so the count is on
  // the header it looks at, in place of the Read only marker; the requests
  // are still named on the rail beside it.
  it("counts the open requests on the review a technician works them from", async () => {
    servedCase = caseAtStage("READY_PATHOLOGIST", {
      requests: [{ id: "1", instruction: "Deeper sections", status: "OPENED" }],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const review = within(section("pathology-section-review"));
    expect(
      review.getByText(
        intl.formatMessage(
          { id: "pathology.badge.openRequestCount" },
          { count: 1 },
        ),
      ),
    ).toBeInTheDocument();
    expect(
      review.queryByText(messages["caseView.badge.readOnly"]),
    ).not.toBeInTheDocument();
    expect(
      rail().getByText(
        intl.formatMessage(
          { id: "pathology.badge.openRequests" },
          { names: "Deeper sections" },
        ),
      ),
    ).toBeInTheDocument();
  });

  it("says a case carries no report at all, rather than counting none", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(summaryValue(messages["pathology.label.report"])).toBe(
      messages["common.none"],
    );
  });

  it("theSummary_showsTheVersionInForce_andACriticalRowOnlyWhenCritical", async () => {
    const reportLabel = messages["pathology.label.report"];
    const criticalLabel = messages["pathology.label.criticalResult"];
    // U3, U5: a final v3 in force over a superseded draft; a critical case.
    servedCase = caseAtStage("COMPLETED", {
      signedOut: true,
      criticalResult: true,
      reports: [
        { id: "13", version: 3, type: "FINAL", state: "CURRENT" },
        { id: "12", version: 2, type: "DRAFT", state: "SUPERSEDED" },
      ],
    });
    const { unmount } = renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(summaryValue(reportLabel)).toBe("v3 Final");
    expect(summaryRow(criticalLabel)).toBeDefined();
    unmount();

    // U2, and no critical row when the case holds none.
    servedCase = caseAtStage("UNDER_REVIEW", {
      criticalResult: false,
      reports: [
        { id: "12", version: 2, type: "DRAFT", state: "CURRENT" },
        { id: "11", version: 1, type: "DRAFT", state: "SUPERSEDED" },
      ],
    });
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(summaryValue(reportLabel)).toBe("v2 Draft");
    expect(summaryRow(criticalLabel)).toBeUndefined();
  });

  it("says a case information field was not recorded instead of printing an empty or null value", async () => {
    servedCase = caseAtStage("GROSSING", {
      requester: null,
      specimenTypes: [],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(caseInfoValue(messages["sample.label.requester"])).toBe(
      messages["caseView.label.notRecorded"],
    );
    expect(caseInfoValue(messages["sample.type"])).toBe(
      messages["caseView.label.notRecorded"],
    );
    expect(section("pathology-section-case-info").textContent).not.toContain(
      "null",
    );
  });

  it("shows the arrival date and every specimen the case arrived with", async () => {
    servedCase = caseAtStage("GROSSING", {
      receivedDate: "2024-06-03",
      specimenTypes: ["Tissue", "Tissue"],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(caseInfoValue(messages["sample.receivedDate"])).toBe("2024-06-03");
    expect(caseInfoValue(messages["sample.type"])).toBe("Tissue, Tissue");
  });

  it("marks a stage the laboratory does not track as not applicable", async () => {
    servedCase = caseAtStage("STAINING");
    renderCaseView({ PATHOLOGY_STAGE_COVERSLIPPING_ENABLED: "false" });

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      rail().getByText(messages["caseView.badge.notApplicable"]),
    ).toBeInTheDocument();
    expect(section("pathology-section-coverslipping").textContent).toContain(
      messages["pathology.locked.stageDisabled"],
    );
  });

  it("marks no stage not applicable when the laboratory tracks them all", async () => {
    servedCase = caseAtStage("STAINING");
    renderCaseView({ PATHOLOGY_STAGE_COVERSLIPPING_ENABLED: "true" });

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      screen.queryByText(messages["caseView.badge.notApplicable"]),
    ).not.toBeInTheDocument();
  });

  it("counts the rows the case actually holds in the summary", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      // A deactivated cassette and slide are kept for the record but are not
      // work in hand, so neither row counts them.
      blocks: [
        { id: "1" },
        { id: "2" },
        { id: "3" },
        { id: "4", active: false },
      ],
      slides: [{ id: "1" }, { id: "2" }, { id: "3", active: false }],
      requests: [
        { id: "1", instruction: "Deeper sections", status: "OPENED" },
        { id: "2", instruction: "Special stain", status: "COMPLETED" },
      ],
      conclusions: [],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(summaryValue(messages["pathology.label.cassettes"])).toBe("3");
    expect(summaryValue(messages["pathology.label.slides"])).toBe("2");
    expect(summaryValue(messages["pathology.label.request"])).toBe(
      intl.formatMessage(
        { id: "pathology.badge.openRequestCount" },
        { count: 1 },
      ),
    );
    expect(summaryValue(messages["pathology.label.conclusion"])).toBe(
      messages["caseView.label.notRecorded"],
    );
  });

  it("names the outstanding requests on the rail rather than counting them", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      requests: [
        { id: "1", instruction: "Deeper sections", status: "OPENED" },
        { id: "2", instruction: "Special stain", status: "OPENED" },
      ],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      rail().getByText(
        intl.formatMessage(
          { id: "pathology.badge.openRequests" },
          { names: "Deeper sections, Special stain" },
        ),
      ),
    ).toBeInTheDocument();
  });

  it("names nothing on the rail when no request is outstanding", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      requests: [
        { id: "2", instruction: "Special stain", status: "COMPLETED" },
      ],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(rail().queryByText(/Open requests:/)).not.toBeInTheDocument();
  });

  it("offers a discard and a save on a case with no next stage, and only lets a discard undo real work", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const actions = document.querySelector(".case-view__action-bar-actions");
    expect(within(actions).getAllByRole("button")).toHaveLength(2);

    const discard = screen.getByRole("button", {
      name: messages["caseView.action.discard"],
    });
    expect(
      screen.getByRole("button", {
        name: messages["caseView.action.saveDraft"],
      }),
    ).toBeInTheDocument();
    expect(discard).toBeDisabled();
    expect(
      screen.queryByText(messages["caseView.label.unsavedChanges"]),
    ).not.toBeInTheDocument();

    const fetchesBefore = caseFetchCount();
    fireEvent.change(
      screen.getByLabelText(messages["pathology.label.grossExam"]),
      { target: { value: "Skin ellipse" } },
    );

    expect(discard).toBeEnabled();
    expect(
      screen.getByText(messages["caseView.label.unsavedChanges"]),
    ).toBeInTheDocument();

    fireEvent.click(discard);

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(
      screen.queryByText(messages["caseView.label.unsavedChanges"]),
    ).not.toBeInTheDocument();
    expect(
      screen.getByLabelText(messages["pathology.label.grossExam"]),
    ).toHaveValue("");
  });

  it("aSaveDraft_neverSendsARelease", async () => {
    // A pathologist on a case that could be signed out: Save draft still
    // only stores the form, and the release is the sign-out's alone.
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", {
      grossExam: "Skin ellipse, 2 cm",
      microscopyExam: "Benign naevus",
      conclusionText: "Benign naevus, completely excised",
      release: true,
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    const fetchesBefore = caseFetchCount();

    fireEvent.click(
      screen.getByRole("button", {
        name: messages["caseView.action.saveDraft"],
      }),
    );

    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const [url, body, callback] =
      postToOpenElisServerFullResponse.mock.calls.at(-1);
    expect(url).toBe(CASE_URL);
    const posted = JSON.parse(body);
    expect(posted).not.toHaveProperty("release");
    expect(posted).not.toHaveProperty("reports");

    await act(async () => {
      await callback({ status: 200, json: async () => ({}) });
    });

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(
      screen.queryByText(messages["caseView.label.unsavedChanges"]),
    ).not.toBeInTheDocument();
  });

  it("reports a save that never reached the server, and lets it be tried again", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const saveDraft = () =>
      screen.getByRole("button", {
        name: messages["caseView.action.saveDraft"],
      });

    fireEvent.click(saveDraft());
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );

    // A network failure is delivered as no response at all.
    const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
    await act(async () => {
      await callback(undefined);
    });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "error" }),
    );
    expect(saveDraft()).toBeEnabled();

    // Inversion of the stuck state: before this, the failure left the screen
    // believing a save was still in flight and swallowed every later click.
    fireEvent.click(saveDraft());
    expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(2);
  });

  it("shows the reading sections to someone who cannot sign the case out, but lets them change nothing", async () => {
    servedCase = caseAtStage("READY_PATHOLOGIST");
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(section("pathology-section-review").textContent).toContain(
      messages["caseView.badge.readOnly"],
    );
    expect(
      screen.getByLabelText(messages["pathology.label.microscopyExam"]),
    ).toBeDisabled();
  });

  it("lets the pathologist write the reading on the same case", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("READY_PATHOLOGIST");
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      screen.getByLabelText(messages["pathology.label.microscopyExam"]),
    ).toBeEnabled();
  });

  it("tells a case still on the bench which stage unlocks the reading, in words", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const awaiting = intl.formatMessage(
      { id: "caseView.locked.awaitingStage" },
      { stage: messages["pathology.stage.readyPathologist"] },
    );
    expect(section("pathology-section-review").textContent).toContain(awaiting);
    expect(section("pathology-section-findings").textContent).toContain(
      awaiting,
    );
    expect(document.body.textContent).not.toContain("READY_PATHOLOGIST");
  });

  it("puts the stage and both assignments in the patient band", async () => {
    servedCase = caseAtStage("MICROTOMY");
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const band = document.querySelector(".patient-header2");
    expect(
      within(band).getByText(messages[stageDisplayKey("MICROTOMY")]),
    ).toBeInTheDocument();
    expect(
      within(band).getByText(
        intl.formatMessage(
          { id: "caseView.label.assignedStaff" },
          { role: messages["assigned.technician.label"], name: "Tina Tech" },
        ),
      ),
    ).toBeInTheDocument();
    expect(
      within(band).getByText(
        intl.formatMessage(
          { id: "caseView.label.assignedStaff" },
          { role: messages["assigned.pathologist.label"], name: "Paula Path" },
        ),
      ),
    ).toBeInTheDocument();
  });

  // The bench reads and writes the macroscopic description while the specimen
  // is in front of them; the blocks record what it was cut into and the
  // technician is an attribution the case usually fills in by itself. Laid
  // out the other way round, as the flat form had it, the description read as
  // a footnote to a dropdown.
  it("puts the macroscopic description first in grossing, the decalcification flag and the cassettes under it and the attribution last", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [{ id: "1" }] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const grossing = section("pathology-section-grossing");
    const order = [
      grossing.querySelector("#grossExam"),
      grossing.querySelector("#decalcificationRequired"),
      within(grossing).getByText(messages["pathology.label.cassettes"]),
      grossing.querySelector("#assignedTechnician"),
    ];
    order.forEach((element) => expect(element).not.toBeNull());
    order.slice(1).forEach((element, index) => {
      expect(
        order[index].compareDocumentPosition(element) &
          Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });
  });

  it("lets an unsaved row be removed and a saved one only deactivated, and offers a deactivated row neither", async () => {
    servedCase = caseAtStage("GROSSING", {
      blocks: [savedBlock("1", "A1"), savedBlock("2", "A2", { active: false })],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addCassetteButton());

    // Numbered among the new rows only, so A1 and the hidden A2 before it
    // leave it the first.
    const unsaved = pendingRows("pathology-section-grossing")[0].closest(
      ".pathology-case-view__row",
    );
    expect(
      within(unsaved).getByRole("button", {
        name: removeName(newCassette(1)),
      }),
    ).toBeInTheDocument();
    expect(
      within(unsaved).queryByText(messages["common.deactivate"], {
        selector: "button",
      }),
    ).toBeNull();

    const saved = rowIn("pathology-section-grossing", "A1");
    expect(
      within(saved).getByRole("button", { name: deactivateCassette("A1") }),
    ).toBeInTheDocument();
    expect(
      within(saved).queryByText(messages["common.remove"], {
        selector: "button",
      }),
    ).toBeNull();

    fireEvent.click(showDeactivatedSwitch("pathology-section-grossing"));
    const deactivated = rowIn("pathology-section-grossing", "A2");
    // Scoped to the row's actions: its disabled fields keep their own toggles.
    expect(
      within(
        deactivated.querySelector(".pathology-case-view__row-actions"),
      ).queryAllByRole("button"),
    ).toHaveLength(0);
  });

  it("names each row's controls after the object the row stands for", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("1", "A1")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addCassetteButton());

    // The embedding list names the same saved cassette's field the same way.
    const grossing = within(section("pathology-section-grossing"));
    expect(
      grossing.getByLabelText(messages["common.storageLocation"] + " A1"),
    ).toBe(document.getElementById("blockLocation0"));
    expect(
      grossing.getByLabelText(
        messages["common.storageLocation"] + " " + newCassette(1),
      ),
    ).toBe(document.getElementById("blockLocation1"));
    expect(
      screen.getByRole("button", { name: removeName(newCassette(1)) }),
    ).toBeInTheDocument();
  });

  it("shows each saved row's barcode and state, and an unsaved one as a cassette with no barcode yet", async () => {
    servedCase = caseAtStage("GROSSING", {
      blocks: [
        savedBlock("1", "A1"),
        savedBlock("2", "A2", { cassetteState: "BLOCK" }),
      ],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addCassetteButton());

    const cassette = rowIn("pathology-section-grossing", "A1");
    expect(within(cassette).getByText("ACC9.A1")).toBeInTheDocument();
    expect(
      within(cassette).getByText(messages["pathology.label.cassette"]),
    ).toBeInTheDocument();
    // The hidden label carries its own separator, so the barcode is heard
    // as "Barcode: ACC9.A1" rather than run into the word before it.
    expect(
      cassette.querySelector(".pathology-case-view__row-barcode").textContent,
    ).toBe(messages["label.barcode"] + ": ACC9.A1");

    const block = rowIn("pathology-section-grossing", "A2");
    expect(
      within(block).getByText(messages["pathology.label.block"]),
    ).toBeInTheDocument();

    const unsaved = pendingRows("pathology-section-grossing")[0].closest(
      ".pathology-case-view__row",
    );
    expect(
      within(unsaved).getByText(messages["pathology.label.cassette"]),
    ).toBeInTheDocument();
    expect(
      unsaved.querySelector(".pathology-case-view__row-barcode"),
    ).toBeNull();
  });

  it("removes only the unsaved row whose own Remove was pressed", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("1", "A1")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addCassetteButton());
    fireEvent.change(document.getElementById("blockLocation1"), {
      target: { value: "Tray 1" },
    });
    fireEvent.click(addCassetteButton());
    fireEvent.change(document.getElementById("blockLocation2"), {
      target: { value: "Tray 2" },
    });

    fireEvent.click(
      screen.getByRole("button", { name: removeName(newCassette(1)) }),
    );

    // Posted exactly as the server reads a new row: no id and no key the
    // screen kept for itself.
    const body = await postedCase();
    expect(body.blocks).toEqual([
      savedBlock("1", "A1"),
      { location: "Tray 2" },
    ]);
  });

  // A key taken from the position would hand the remaining row the removed
  // row's controls, and with them the wrong file shown as attached.
  it("keeps a new slide's own attachment when an earlier new slide is removed", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      blocks: [savedBlock("1", "A1", { cassetteState: "BLOCK" })],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addSlideTo("A1"));
    fireEvent.click(addSlideTo("A1"));

    const second = pendingRows("pathology-section-microtomy")[1].closest(
      ".pathology-case-view__row",
    );
    await act(async () => {
      fireEvent.change(second.querySelector('input[type="file"]'), {
        target: {
          files: [new File(["scan"], "scan-a1.png", { type: "image/png" })],
        },
      });
    });
    expect(within(second).getByText("scan-a1.png")).toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", { name: removeName(newSlide(1)) }),
    );

    const remaining = pendingRows("pathology-section-microtomy");
    expect(remaining).toHaveLength(1);
    expect(
      within(remaining[0].closest(".pathology-case-view__row")).getByText(
        "scan-a1.png",
      ),
    ).toBeInTheDocument();
  });

  // The case is read back after a deactivation, so an edit not yet saved
  // would be thrown away by it without a word.
  it("holds deactivation back while there are unsaved changes, and says why", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("1", "A1")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    const deactivate = () =>
      screen.getByRole("button", { name: deactivateCassette("A1") });
    expect(deactivate()).toBeEnabled();

    fireEvent.change(document.getElementById("grossExam"), {
      target: { value: "Firm tan nodule" },
    });

    expect(deactivate()).toBeDisabled();
    expect(deactivate()).toHaveAttribute(
      "title",
      messages["pathology.locked.saveBeforeDeactivate"],
    );

    const fetchesBefore = caseFetchCount();
    fireEvent.click(
      screen.getByRole("button", { name: messages["caseView.action.discard"] }),
    );

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(deactivate()).toBeEnabled();
    expect(deactivate()).not.toHaveAttribute("title");
  });

  // The read-back after a deactivation would race the save's own read-back.
  it("holds deactivation back while a save is in flight", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("1", "A1")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    const deactivate = () =>
      screen.getByRole("button", { name: deactivateCassette("A1") });

    fireEvent.click(saveDraftButton());
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );

    expect(deactivate()).toBeDisabled();
    expect(deactivate()).toHaveAttribute(
      "title",
      messages["pathology.locked.requestInFlight"],
    );

    const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
    await act(async () => {
      await callback({ status: 200, json: async () => ({}) });
    });

    expect(deactivate()).toBeEnabled();
  });

  it("offers no count input anywhere on the case", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      blocks: [savedBlock("1", "A1")],
      slides: [savedSlide("5", "1", "1")],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(document.querySelectorAll('input[type="number"]')).toHaveLength(0);
    expect(document.getElementById("blocksToAdd")).toBeNull();
    expect(document.getElementById("slidesToAdd")).toBeNull();
    expect(addCassetteButton()).toBeInTheDocument();
  });

  it("adds a cassette the server will name, and posts it with no id at all", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("1", "A1")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addCassetteButton());

    const added = pendingRows("pathology-section-grossing");
    expect(added).toHaveLength(1);
    expect(
      added[0]
        .closest(".pathology-case-view__row")
        .querySelector(".pathology-case-view__row-barcode"),
    ).toBeNull();

    const body = await postedCase();
    expect(body.blocks).toEqual([savedBlock("1", "A1"), { location: "" }]);
    expect(body.blocks[1]).not.toHaveProperty("id");
  });

  it("keeps a deactivated row out of sight until it is asked for, then shows it as deactivated", async () => {
    servedCase = caseAtStage("GROSSING", {
      blocks: [savedBlock("1", "A1"), savedBlock("2", "A2", { active: false })],
    });
    const { unmount } = renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(queryRowIn("pathology-section-grossing", "A2")).toBeNull();
    const toggle = showDeactivatedSwitch("pathology-section-grossing");
    expect(toggle).toBeInTheDocument();

    fireEvent.click(toggle);

    const deactivated = rowIn("pathology-section-grossing", "A2");
    expect(
      within(deactivated).getByText(messages["caseView.badge.deactivated"]),
    ).toBeInTheDocument();
    expect(document.getElementById("blockLocation1")).toBeDisabled();

    unmount();
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("1", "A1")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    expect(showDeactivatedSwitch("pathology-section-grossing")).toBeNull();
  });

  // The server leaves a deactivated slide untouched, so a location or image
  // given to one would be dropped without a word.
  it("lets nothing be changed on a deactivated slide", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      blocks: [savedBlock("1", "A1")],
      slides: [savedSlide("5", "1", "1", { active: false })],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(showDeactivatedSwitch("pathology-section-microtomy"));

    const slide = rowIn("pathology-section-microtomy", "1");
    expect(document.getElementById("slideLocation0")).toBeDisabled();
    expect(
      within(slide).getByText(messages["label.button.uploadfile"], {
        selector: "button",
      }),
    ).toBeDisabled();
  });

  it("deactivates a cassette through a dialog that names it, then reads the case back", async () => {
    servedCase = caseAtStage("GROSSING", {
      blocks: [savedBlock("1", "A1"), savedBlock("2", "A2")],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(
      screen.getByRole("button", { name: deactivateCassette("A2") }),
    );

    const dialog = screen.getByRole("dialog");
    expect(
      within(dialog).getByText(
        intl.formatMessage(
          { id: "pathology.modal.deactivateCassetteHeading" },
          { designation: "A2" },
        ),
      ),
    ).toBeInTheDocument();

    fireEvent.change(reasonField(), {
      target: { value: "  Section folded " },
    });
    fireEvent.click(buttonWithText(dialog, messages["common.deactivate"]));

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    const [url, body, callback] =
      postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/pathology/block/2/deactivate");
    expect(body).toBe('{"reason":"Section folded"}');

    const fetchesBefore = caseFetchCount();
    act(() => callback({ id: 2, designation: "A2", active: false }));

    expect(screen.queryByRole("dialog")).toBeNull();
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: intl.formatMessage(
          { id: "pathology.toast.cassetteDeactivated" },
          { designation: "A2" },
        ),
      }),
    );
  });

  // The audit trail keeps why a retained object stopped being used, so the
  // dialog takes no deactivation without one.
  it("asks for a reason before deactivating, and posts the one given", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("2", "A2")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(
      screen.getByRole("button", { name: deactivateCassette("A2") }),
    );
    const dialog = screen.getByRole("dialog");

    expect(reasonField()).toBeRequired();
    expect(
      within(dialog).queryByText(messages["pathology.locked.reasonRequired"]),
    ).toBeNull();

    fireEvent.click(buttonWithText(dialog, messages["common.deactivate"]));

    expect(
      within(dialog).getByText(messages["pathology.locked.reasonRequired"]),
    ).toBeInTheDocument();
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();

    fireEvent.change(reasonField(), { target: { value: "Section folded" } });
    pressEnter(reasonField());

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    expect(postToOpenElisServerJsonResponse.mock.calls[0][1]).toBe(
      '{"reason":"Section folded"}',
    );
  });

  it("closes the dialog on Escape and on Cancel without deactivating anything, and hands focus back to the row", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("2", "A2")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    const launcher = () =>
      screen.getByRole("button", { name: deactivateCassette("A2") });

    fireEvent.click(launcher());
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    fireEvent.keyDown(document.activeElement, { key: "Escape" });
    expect(screen.queryByRole("dialog")).toBeNull();

    fireEvent.click(launcher());
    fireEvent.click(
      within(screen.getByRole("dialog")).getByRole("button", {
        name: messages["common.cancel"],
      }),
    );
    expect(screen.queryByRole("dialog")).toBeNull();
    await waitFor(() => expect(launcher()).toHaveFocus());

    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
  });

  // The row whose Deactivate was pressed leaves the list on the read-back, so
  // focus goes to the switch that brings it back rather than to the page.
  it("puts focus on the list's show-deactivated switch once the row has gone", async () => {
    servedCase = caseAtStage("GROSSING", {
      blocks: [savedBlock("1", "A1"), savedBlock("2", "A2")],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(
      screen.getByRole("button", { name: deactivateCassette("A2") }),
    );
    fireEvent.change(reasonField(), { target: { value: "Section folded" } });
    fireEvent.click(
      buttonWithText(screen.getByRole("dialog"), messages["common.deactivate"]),
    );

    servedCase = caseAtStage("GROSSING", {
      blocks: [savedBlock("1", "A1"), savedBlock("2", "A2", { active: false })],
    });
    const callback = postToOpenElisServerJsonResponse.mock.calls[0][2];
    act(() => callback({ id: 2, designation: "A2", active: false }));

    await waitFor(() =>
      expect(showDeactivatedSwitch("pathology-section-grossing")).toHaveFocus(),
    );
  });

  // Closing mid-flight would hide the outcome of a request that lands anyway.
  it("stays open while the deactivation is in flight, then closes on its answer", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("2", "A2")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(
      screen.getByRole("button", { name: deactivateCassette("A2") }),
    );
    fireEvent.change(reasonField(), { target: { value: "Section folded" } });
    fireEvent.click(
      buttonWithText(screen.getByRole("dialog"), messages["common.deactivate"]),
    );

    fireEvent.keyDown(document.activeElement, { key: "Escape" });
    fireEvent.click(
      within(screen.getByRole("dialog")).getByText(messages["common.cancel"], {
        selector: "button",
      }),
    );
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    const fetchesBefore = caseFetchCount();
    const callback = postToOpenElisServerJsonResponse.mock.calls[0][2];
    act(() => callback({ id: 2, designation: "A2", active: false }));

    expect(screen.queryByRole("dialog")).toBeNull();
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(addNotification).toHaveBeenCalledTimes(1);
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "success" }),
    );
  });

  // The server's sentence is English and names internal ids; the dialog says
  // what happened in the reader's language and nothing else.
  it("keeps the dialog open and says the deactivation was refused when the server refuses it", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: [savedBlock("2", "A2")] });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(
      screen.getByRole("button", { name: deactivateCassette("A2") }),
    );
    fireEvent.change(reasonField(), { target: { value: "Section folded" } });
    fireEvent.click(
      buttonWithText(screen.getByRole("dialog"), messages["common.deactivate"]),
    );

    const fetchesBefore = caseFetchCount();
    const callback = postToOpenElisServerJsonResponse.mock.calls[0][2];
    act(() => callback({ status: 404, error: "No pathology block with id 2" }));

    const dialog = screen.getByRole("dialog");
    expect(
      within(dialog).getByText(messages["pathology.modal.deactivateFailed"]),
    ).toBeInTheDocument();
    expect(dialog).not.toHaveTextContent("No pathology block with id 2");
    expect(caseFetchCount()).toBe(fetchesBefore);
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("deactivates a slide through the slide endpoint, naming it by its barcode", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      blocks: [savedBlock("1", "A1")],
      slides: [savedSlide("5", "1", "1")],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(
      screen.getByRole("button", {
        name: intl.formatMessage(
          { id: "pathology.action.deactivateSlide" },
          { barcode: "ACC9.A1.1" },
        ),
      }),
    );
    fireEvent.change(reasonField(), { target: { value: "Cracked" } });
    fireEvent.click(
      buttonWithText(screen.getByRole("dialog"), messages["common.deactivate"]),
    );

    expect(postToOpenElisServerJsonResponse.mock.calls[0][0]).toBe(
      "/rest/pathology/slide/5/deactivate",
    );
  });

  // A cassette on the screen is not work recorded until the save names it.
  it("counts an unsaved cassette nowhere: not on the header, the summary or grossing complete", async () => {
    servedCase = caseAtStage("GROSSING", {
      grossExam: "Firm tan nodule, 20mm",
      blocks: [savedBlock("1", "A1", { active: false })],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(addCassetteButton());

    const grossing = within(section("pathology-section-grossing"));
    expect(grossing.queryByText(messages["common.complete"])).toBeNull();
    expect(
      grossing.queryByText(
        intl.formatMessage(
          { id: "pathology.badge.cassetteCount" },
          { count: 1 },
        ),
      ),
    ).toBeNull();
    expect(summaryValue(messages["pathology.label.cassettes"])).toBe("0");
  });

  // The servlet prints every saved label of the case from its accession
  // number; the per-row buttons it replaced sent a block number it could not
  // resolve.
  it("prints the case's own labels, and only once there is a saved row to print", async () => {
    const open = vi.spyOn(window, "open").mockImplementation(() => null);
    try {
      servedCase = caseAtStage("MICROTOMY", {
        labNumber: "AC C&9",
        blocks: [savedBlock("1", "A1")],
        slides: [savedSlide("5", "1", "1", { active: false })],
      });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      fireEvent.click(
        screen.getByRole("button", {
          name: messages["pathology.action.printCassetteLabels"],
        }),
      );

      expect(open).toHaveBeenCalledTimes(1);
      const [url, target] = open.mock.calls[0];
      expect(url).toContain(
        "/LabelMakerServlet?labelType=block&code=AC%20C%269",
      );
      expect(target).toBe("_blank");

      const printSlides = buttonWithText(
        document.body,
        messages["pathology.action.printSlideLabels"],
      );
      expect(printSlides).toBeDisabled();
      expect(printSlides).toHaveAttribute(
        "title",
        messages["pathology.locked.nothingToPrint"],
      );
    } finally {
      open.mockRestore();
    }
  });

  it("says a concurrent save named the same cassette, in the reader's language", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(saveDraftButton());
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];

    await act(async () => {
      await callback({
        status: 409,
        json: async () => ({
          status: 409,
          conflict: "designation",
          error: "duplicate key value violates unique constraint",
        }),
      });
    });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["pathology.error.designationConflict"],
      }),
    );
  });

  // The server's rule text is English and names the case's internal id. On
  // this screen a broken case rule means a row someone else changed first, so
  // the bench is told to reload rather than shown the server's words.
  it("never shows the server's own sentence for a refused save, and says to reload the case", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(saveDraftButton());
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
    const sentence = "block 7 is not on pathology case 9";

    await act(async () => {
      await callback({
        status: 400,
        json: async () => ({ error: sentence }),
      });
    });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["pathology.error.reloadCase"],
      }),
    );
    expect(JSON.stringify(addNotification.mock.calls)).not.toContain(sentence);
  });

  it("reports any other refused save as the ordinary save failure", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    fireEvent.click(saveDraftButton());
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];

    await act(async () => {
      await callback({
        status: 500,
        json: async () => ({ error: "could not execute statement" }),
      });
    });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["error.save.msg"],
      }),
    );
  });

  // Both descriptions and a conclusion written, so the sign-out's earlier
  // reasons are not the reason these tests are about.
  const BOTH_DESCRIPTIONS = Object.freeze({
    grossExam: "Skin ellipse, 2 cm",
    microscopyExam: "Benign naevus",
    conclusionText: "Benign naevus, completely excised",
  });

  const barPrimary = (text) =>
    within(
      document.querySelector(".case-view__action-bar-actions"),
    ).queryByText(text, { selector: "button" });

  // S-7.4: a control the case is not ready for is the pathologist's answer to
  // "why can I not sign this out", so it is shown and disabled rather than
  // removed, and names the one condition that is missing.
  it("shows the sign-out a case is not ready for, disabled and saying why", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", {
      assignedPathologistId: "",
      ...BOTH_DESCRIPTIONS,
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(barPrimary(messages["pathology.action.signOut"])).toBeDisabled();
    // The pathologist is the half that is missing, and saying so is the whole
    // point: the technician on this case is already assigned, so a hint
    // naming both would send its reader to a field that is already filled.
    expect(
      screen.getByText(messages["pathology.locked.releaseNoPathologist"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["pathology.locked.releaseNoTechnician"]),
    ).not.toBeInTheDocument();
  });

  it("lets the pathologist sign out a case that carries both assignments", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", BOTH_DESCRIPTIONS);
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(barPrimary(messages["pathology.action.signOut"])).toBeEnabled();
    expect(
      screen.queryByText(messages["pathology.locked.releaseNoPathologist"]),
    ).not.toBeInTheDocument();
  });

  // A signed-out case is not signed out again, and the server refuses a
  // second release, so the bar offers its reopen instead and Findings holds
  // no release box.
  it("holds the sign-out back on a signed-out case", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("COMPLETED", {
      signedOut: true,
      ...BOTH_DESCRIPTIONS,
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(barPrimary(messages["pathology.action.signOut"])).toBeNull();
    expect(barPrimary(messages["pathology.action.reopen"])).toBeEnabled();
    expect(document.getElementById("release")).toBeNull();
  });

  // The stage control once set Completed without releasing the case. The
  // server still takes one release of such a case, and says so, so the
  // sign-out is offered rather than held back as if it were signed out.
  it("offers the sign-out on a case left at Completed without one", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("COMPLETED", {
      releasable: true,
      signedOut: false,
      findingsOpen: true,
      ...BOTH_DESCRIPTIONS,
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(barPrimary(messages["pathology.action.signOut"])).toBeEnabled();
    expect(barPrimary(messages["pathology.action.reopen"])).toBeNull();
  });

  it("thePayload_carriesTheFlag_andNoReports", async () => {
    // The pinned key set. The three conditional keys absent, and the two id
    // lists not on the case read: they are still sent, as empty lists.
    servedCase = caseAtStage("UNDER_REVIEW", {
      immunoHistoChemistryTestIds: undefined,
      techniques: undefined,
      conclusions: undefined,
      criticalResultFlagged: true,
      reports: [{ id: "13", version: 1, type: "DRAFT", state: "CURRENT" }],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());
    const posted = await postedCase();

    expect(Object.keys(posted).sort()).toEqual([
      "assignedPathologistId",
      "assignedTechnicianId",
      "blocks",
      "conclusionText",
      "conclusions",
      "criticalResultFlagged",
      "decalcificationRequired",
      "grossExam",
      "microscopyExam",
      "referToImmunoHistoChemistry",
      "reviewNotes",
      "slides",
      "techniques",
    ]);
    expect(posted.criticalResultFlagged).toBe(true);
    expect(posted.techniques).toEqual([]);
    expect(posted.conclusions).toEqual([]);
    expect(posted.referToImmunoHistoChemistry).toBe(false);
  });

  // FR-10.10: the summary shows the count, and resting on the row is what
  // names the requests behind it.
  it("names the open requests on the summary row that counts them", async () => {
    servedCase = caseAtStage("MICROTOMY", {
      requests: [
        { id: "1", instruction: "Deeper sections", status: "OPENED" },
        { id: "2", instruction: "Special stain", status: "OPENED" },
      ],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const named = intl.formatMessage(
      { id: "pathology.badge.openRequests" },
      { names: "Deeper sections, Special stain" },
    );
    const row = summaryRow(messages["pathology.label.request"]);

    expect(row).toHaveAttribute("title", named);
    // A title is a hover and nothing more, so the same sentence has to be in
    // the row for a reader who cannot hover anything.
    expect(row).toHaveTextContent(named);
  });
  // The header names what the section holds when it holds anything, derived
  // from the rows, which is the outcome badge the shell asks for and a
  // different claim from Complete. A section with no rows and no rule says
  // nothing.
  it("counts the cassettes in use on the grossing header", async () => {
    servedCase = caseAtStage("COMPLETED", {
      blocks: [{ id: "1" }, { id: "2" }, { id: "3", active: false }],
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      within(section("pathology-section-grossing")).getByText(
        intl.formatMessage(
          { id: "pathology.badge.cassetteCount" },
          { count: 2 },
        ),
      ),
    ).toBeInTheDocument();
  });

  it("puts the sign-out reason beside the primary, where assistive technology reaches it", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", {
      assignedPathologistId: "",
      ...BOTH_DESCRIPTIONS,
    });
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const hint = screen.getByText(
      messages["pathology.locked.releaseNoPathologist"],
    );
    expect(hint.closest(".case-view__action-bar-actions")).not.toBeNull();
    expect(barPrimary(messages["pathology.action.signOut"])).toHaveAttribute(
      "aria-describedby",
      hint.id,
    );
  });

  describe("grossing records whether the specimen needs decalcifying", () => {
    const decalcificationBox = () =>
      screen.getByLabelText(
        messages["pathology.label.decalcificationRequired"],
      );

    const decalcificationHeader = () =>
      screen.getByRole("button", { name: /^3\. Decalcification/ });

    const decalcificationStep = () =>
      rail()
        .getByText(messages["pathology.stage.decalcification"])
        .closest("li");

    it("posts an untouched case as not needing decalcification, and a ticked one as needing it", async () => {
      servedCase = caseAtStage("GROSSING", { decalcificationRequired: false });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      expect(decalcificationBox()).not.toBeChecked();
      expect((await postedCase()).decalcificationRequired).toBe(false);

      const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
      await act(async () => {
        await callback({ status: 200, json: async () => ({}) });
      });

      fireEvent.click(decalcificationBox());
      expect(decalcificationBox()).toBeChecked();
      expect((await postedCase()).decalcificationRequired).toBe(true);
    });

    it("locks decalcification as not required on a specimen grossing did not flag, and marks its rail step not applicable", async () => {
      servedCase = caseAtStage("GROSSING", { decalcificationRequired: false });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());

      expect(decalcificationHeader()).toBeDisabled();
      expect(
        section("pathology-section-decalcification").textContent,
      ).toContain(messages["pathology.locked.decalcNotRequired"]);
      expect(decalcificationStep()).toHaveTextContent(
        messages["caseView.badge.notApplicable"],
      );
    });

    // The flag records what was done to the specimen once the case has gone
    // past the stage, and the server ignores it from then on.
    it("freezes the flag on a case stored past decalcification, and says why", async () => {
      servedCase = caseAtStage("PROCESSING");
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      expect(decalcificationBox()).toBeDisabled();
      expect(decalcificationBox()).toHaveAccessibleDescription(
        messages["pathology.locked.decalcificationPassed"],
      );
    });

    it("leaves the flag editable at grossing and at decalcification", async () => {
      servedCase = caseAtStage("DECALCIFICATION");
      const atDecalcification = renderCaseView();
      await waitFor(() => expect(stageReadout()).not.toBeNull());
      expect(decalcificationBox()).toBeEnabled();
      expect(
        screen.queryByText(messages["pathology.locked.decalcificationPassed"]),
      ).toBeNull();
      atDecalcification.unmount();

      servedCase = caseAtStage("GROSSING");
      renderCaseView();
      await waitFor(() => expect(stageReadout()).not.toBeNull());
      expect(decalcificationBox()).toBeEnabled();
      expect(decalcificationBox()).not.toHaveAccessibleDescription(
        messages["pathology.locked.decalcificationPassed"],
      );
    });

    it("says on the summary whether the specimen needs decalcifying", async () => {
      servedCase = caseAtStage("GROSSING", { decalcificationRequired: true });
      const { unmount } = renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      expect(
        summaryRow(messages["pathology.label.decalcificationRequired"]),
      ).toBeDefined();
      expect(
        summaryValue(messages["pathology.label.decalcificationRequired"]),
      ).toBe(messages["label.yes"]);
      unmount();

      servedCase = caseAtStage("GROSSING", { decalcificationRequired: false });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      expect(
        summaryValue(messages["pathology.label.decalcificationRequired"]),
      ).toBe(messages["label.no"]);
    });
  });

  it("labels the grossing description as the macroscopic description", async () => {
    renderCaseView();

    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      screen.getByLabelText(messages["pathology.label.grossExam"]),
    ).toHaveAttribute("id", "grossExam");
  });

  describe("the tissue each cassette holds", () => {
    // Named after the row it sits in, so the label starts with the field's
    // word.
    const tissueCombobox = (row) =>
      within(row).getByRole("combobox", {
        name: new RegExp("^" + messages["pathology.label.tissueType"]),
      });

    it("shows a cassette's recorded tissue, offers the served ones, and posts the one picked on that cassette alone", async () => {
      servedCase = caseAtStage("GROSSING", {
        blocks: [
          savedBlock("1", "A1", { tissueTypeId: "21" }),
          savedBlock("2", "A2"),
        ],
      });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());

      expect(
        tissueCombobox(rowIn("pathology-section-grossing", "A1")),
      ).toHaveValue("Skin");

      const user = userEvent.setup();
      const a2 = rowIn("pathology-section-grossing", "A2");
      await user.click(tissueCombobox(a2));
      const offered = within(a2).getAllByRole("option");
      expect(offered.map((option) => option.textContent)).toEqual([
        "Skin",
        "Bone",
      ]);
      await user.click(offered[1]);

      const body = await postedCase();
      expect(body.blocks.map((block) => block.tissueTypeId)).toEqual([
        "21",
        "22",
      ]);
    });

    // The served list holds active entries only, so a tissue type retired
    // after a cassette recorded it would otherwise leave the row looking as
    // if nothing had been recorded.
    it("still names a tissue type a cassette holds after the laboratory has retired it, and keeps it on save", async () => {
      servedCase = caseAtStage("GROSSING", {
        blocks: [savedBlock("1", "A1", { tissueTypeId: "23" })],
        tissueTypeNames: { 23: "Cartilage" },
      });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());

      expect(
        tissueCombobox(rowIn("pathology-section-grossing", "A1")),
      ).toHaveValue("Cartilage");
      expect((await postedCase()).blocks[0].tissueTypeId).toBe("23");
    });

    it("holds the picker back without claiming none are configured while the tissue types have not arrived", async () => {
      // What the server helper hands back when the request fails.
      tissueCatalogue = undefined;
      servedCase = caseAtStage("GROSSING", {
        blocks: [savedBlock("1", "A1")],
      });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());

      const a1 = rowIn("pathology-section-grossing", "A1");
      expect(tissueCombobox(a1)).toBeDisabled();
      expect(
        within(a1).queryByText(messages["pathology.empty.noTissueTypes"]),
      ).toBeNull();
    });

    // A refused save tells the bench to reload, and one of the things that
    // can have changed is the tissue type list itself.
    it("reads the tissue types again whenever it reads the case again", async () => {
      servedCase = caseAtStage("GROSSING", {
        blocks: [savedBlock("1", "A1")],
      });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      await postedCase();
      tissueCatalogue = [...tissueCatalogue, { id: "24", value: "Fat" }];
      const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
      await act(async () => {
        await callback({ status: 200, json: async () => ({}) });
      });

      const user = userEvent.setup();
      const a1 = rowIn("pathology-section-grossing", "A1");
      await user.click(tissueCombobox(a1));
      expect(
        within(a1)
          .getAllByRole("option")
          .map((option) => option.textContent),
      ).toEqual(["Skin", "Bone", "Fat"]);
    });

    it("holds the picker back and says why when the laboratory has configured no tissue types, but says nothing on a row locked for its own reasons", async () => {
      tissueCatalogue = [];
      servedCase = caseAtStage("GROSSING", {
        blocks: [
          savedBlock("1", "A1"),
          savedBlock("2", "A2", { active: false }),
        ],
      });
      renderCaseView();

      await waitFor(() => expect(stageReadout()).not.toBeNull());
      fireEvent.click(showDeactivatedSwitch("pathology-section-grossing"));

      const a1 = rowIn("pathology-section-grossing", "A1");
      expect(tissueCombobox(a1)).toBeDisabled();
      expect(
        within(a1).getByText(messages["pathology.empty.noTissueTypes"]),
      ).toBeInTheDocument();

      const a2 = rowIn("pathology-section-grossing", "A2");
      expect(tissueCombobox(a2)).toBeDisabled();
      expect(
        within(a2).queryByText(messages["pathology.empty.noTissueTypes"]),
      ).toBeNull();
    });
  });
});

describe("Embedding section", () => {
  const EMBEDDING = "pathology-section-embedding";

  const embedName = (designation) =>
    intl.formatMessage(
      { id: "pathology.action.embedCassette" },
      { designation },
    );

  const embedButton = (designation) =>
    screen.getByRole("button", { name: embedName(designation) });

  const embeddedOf = (embedded, total) =>
    intl.formatMessage(
      { id: "pathology.badge.embeddedOf" },
      { embedded, total },
    );

  const outstanding = (designations) =>
    intl.formatMessage({ id: "pathology.badge.outstanding" }, { designations });

  // The badge sits in the section's header; the body repeats the count in
  // its banner, so the header is where the badge is looked for.
  const header = () =>
    within(section(EMBEDDING).querySelector(".cds--accordion__heading"));

  const asBlock = (row) => ({ ...row, cassetteState: "BLOCK" });

  const oneOfThree = () => [
    asBlock(savedBlock("1", "A1", { tissueTypeId: "21" })),
    savedBlock("2", "A2"),
    savedBlock("3", "A3"),
  ];

  const openAtEmbedding = async (blocks, overrides = {}) => {
    servedCase = caseAtStage("EMBEDDING", {
      blocks,
      tissueTypeNames: { 21: "Skin" },
      ...overrides,
    });
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());
  };

  it("lists every saved cassette and block with its tissue type, and not a cassette added since the last save", async () => {
    await openAtEmbedding(oneOfThree());

    expect(
      within(rowIn(EMBEDDING, "A1")).getByText("Skin"),
    ).toBeInTheDocument();
    expect(
      within(rowIn(EMBEDDING, "A2")).getByText(
        messages["caseView.label.notRecorded"],
      ),
    ).toBeInTheDocument();

    fireEvent.click(addCassetteButton());

    expect(pendingRows("pathology-section-grossing")).toHaveLength(1);
    expect(pendingRows(EMBEDDING)).toHaveLength(0);
    expect(
      section(EMBEDDING).querySelectorAll(".pathology-case-view__row"),
    ).toHaveLength(3);
  });

  // The grossing list already deactivates these rows; a second button of the
  // same name here would be announced twice. Remove never arises: the list
  // holds saved rows only.
  it("offers Embed on a cassette only, and no Deactivate on any row", async () => {
    await openAtEmbedding(oneOfThree());

    expect(embedButton("A2")).toBeEnabled();
    expect(embedButton("A2")).toHaveAttribute("id", "embedCassette-2");
    expect(
      within(rowIn(EMBEDDING, "A1")).queryByRole("button", {
        name: embedName("A1"),
      }),
    ).toBeNull();
    expect(
      within(section(EMBEDDING)).queryByText(messages["common.deactivate"], {
        selector: "button",
      }),
    ).toBeNull();
  });

  it("posts the cassette's own id, then reads the case back and says it was embedded", async () => {
    await openAtEmbedding(oneOfThree());

    fireEvent.click(embedButton("A2"));

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    const [url, , callback] = postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/pathology/block/2/embed");
    // One embedding at a time, so the read-back answers for one cassette.
    expect(embedButton("A3")).toBeDisabled();

    const fetchesBefore = caseFetchCount();
    act(() => callback(asBlock(savedBlock("2", "A2"))));

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: intl.formatMessage(
          { id: "pathology.toast.embedded" },
          { designation: "A2" },
        ),
      }),
    );
  });

  it("posts nothing for a second Embed while the first is unanswered", async () => {
    await openAtEmbedding(oneOfThree());

    fireEvent.click(embedButton("A2"));
    fireEvent.click(embedButton("A3"));

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
  });

  // A refusal can mean another change landed on the row, so a clean form is
  // read again to show the row as it is stored.
  it("says the embedding failed and reads the case back when the server refuses it", async () => {
    await openAtEmbedding(oneOfThree());

    fireEvent.click(embedButton("A2"));
    const callback = postToOpenElisServerJsonResponse.mock.calls[0][2];
    const fetchesBefore = caseFetchCount();
    act(() => callback({ error: "Block 2 is deactivated", status: 400 }));

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: intl.formatMessage(
          { id: "pathology.toast.embedFailed" },
          { designation: "A2" },
        ),
      }),
    );
    await waitFor(() => expect(embedButton("A2")).toHaveFocus());
  });

  // The bench can type while the request is out; reading the case back then
  // would throw the typing away, so only the embedded row changes.
  it("keeps what was typed while an embedding was answered, and marks the row a block", async () => {
    await openAtEmbedding(oneOfThree());

    fireEvent.click(embedButton("A2"));
    const field = document.getElementById("embeddingLocation2");
    field.focus();
    fireEvent.change(field, { target: { value: "Tray 4" } });
    const fetchesBefore = caseFetchCount();
    act(() =>
      postToOpenElisServerJsonResponse.mock.calls[0][2](
        asBlock(savedBlock("2", "A2")),
      ),
    );
    // The answer's focus move is deferred; let it run before looking.
    await act(() => new Promise((resolve) => setTimeout(resolve, 0)));

    expect(caseFetchCount()).toBe(fetchesBefore);
    expect(field).toHaveValue("Tray 4");
    expect(field, "typing goes on where it was").toHaveFocus();
    expect(
      within(rowIn(EMBEDDING, "A2")).getByText(
        messages["pathology.label.block"],
      ),
    ).toBeInTheDocument();
    expect(
      within(rowIn(EMBEDDING, "A2")).queryByRole("button", {
        name: embedName("A2"),
      }),
    ).toBeNull();
    // Still unsaved, so the next Embed waits for a save.
    expect(embedButton("A3")).toBeDisabled();
    expect(embedButton("A3")).toHaveAttribute(
      "title",
      messages["pathology.locked.saveBeforeEmbed"],
    );
  });

  it("moves focus to the next cassette still waiting, and to the section header once none is", async () => {
    const [a1, a2, a3] = oneOfThree();
    await openAtEmbedding([a1, a2, a3]);

    fireEvent.click(embedButton("A2"));
    servedCase = { ...servedCase, blocks: [a1, asBlock(a2), a3] };
    act(() => postToOpenElisServerJsonResponse.mock.calls[0][2](asBlock(a2)));
    await waitFor(() => expect(embedButton("A3")).toHaveFocus());

    fireEvent.click(embedButton("A3"));
    servedCase = { ...servedCase, blocks: [a1, asBlock(a2), asBlock(a3)] };
    act(() => postToOpenElisServerJsonResponse.mock.calls[1][2](asBlock(a3)));
    await waitFor(() =>
      expect(
        section(EMBEDDING).querySelector("button.cds--accordion__heading"),
      ).toHaveFocus(),
    );
  });

  // The case is read back after an embedding, so an edit not yet saved
  // would be thrown away by it without a word.
  it("holds Embed back while there are unsaved changes, and says why", async () => {
    await openAtEmbedding(oneOfThree());
    expect(embedButton("A2")).toBeEnabled();

    fireEvent.change(document.getElementById("embeddingLocation1"), {
      target: { value: "Rack 3, shelf B" },
    });

    expect(embedButton("A2")).toBeDisabled();
    expect(embedButton("A2")).toHaveAttribute(
      "title",
      messages["pathology.locked.saveBeforeEmbed"],
    );

    fireEvent.click(
      screen.getByRole("button", { name: messages["caseView.action.discard"] }),
    );

    expect(embedButton("A2")).toBeEnabled();
    expect(embedButton("A2")).not.toHaveAttribute("title");
  });

  it("edits the location of the row it is typed into", async () => {
    await openAtEmbedding([
      savedBlock("1", "A1", { active: false }),
      savedBlock("2", "A2"),
    ]);

    fireEvent.change(document.getElementById("embeddingLocation1"), {
      target: { value: "Rack 3, shelf B" },
    });

    const posted = await postedCase();
    expect(posted.blocks.map((block) => block.location)).toEqual([
      "",
      "Rack 3, shelf B",
    ]);
  });

  it("labels the storage location and says it is free text for now", async () => {
    await openAtEmbedding(oneOfThree());

    const field = within(rowIn(EMBEDDING, "A2")).getByLabelText(
      new RegExp("^" + messages["common.storageLocation"]),
    );
    expect(field).toHaveAttribute("id", "embeddingLocation1");
    expect(
      within(rowIn(EMBEDDING, "A2")).getByText(
        messages["pathology.label.storageLocationInterim"],
      ),
    ).toBeInTheDocument();
  });

  it("badges the section with how many are embedded, out of the cassettes in use", async () => {
    const retired = savedBlock("4", "A4", { active: false });
    await openAtEmbedding([...oneOfThree(), retired]);

    expect(header().getByText(embeddedOf(1, 3))).toBeInTheDocument();
  });

  it("badges the section Complete once every cassette is a block", async () => {
    await openAtEmbedding(oneOfThree().map(asBlock));

    expect(header().getByText(messages["common.complete"])).toBeInTheDocument();
    expect(within(section(EMBEDDING)).queryByText(embeddedOf(3, 3))).toBeNull();
  });

  it("badges nothing and says how cassettes arrive when none has been cut", async () => {
    await openAtEmbedding([]);

    expect(
      section(EMBEDDING)
        .querySelector(".cds--accordion__heading")
        .querySelector(".cds--tag"),
    ).toBeNull();
    expect(
      within(section(EMBEDDING)).getByText(
        messages["pathology.empty.noCassettes"],
      ),
    ).toBeInTheDocument();
  });

  it("opens on a warning that counts the cassettes and names the outstanding ones", async () => {
    await openAtEmbedding(oneOfThree());

    const body = within(section(EMBEDDING));
    expect(
      body.getByText(embeddedOf(1, 3), {
        selector: ".cds--inline-notification__title",
      }),
    ).toBeInTheDocument();
    expect(body.getByText(outstanding("A2, A3"))).toBeInTheDocument();
  });

  it("names the outstanding cassettes on the rail at embedding", async () => {
    await openAtEmbedding(oneOfThree());

    expect(rail().getByText(outstanding("A2, A3"))).toBeInTheDocument();
  });

  it("names nothing on the rail for a case still at grossing", async () => {
    servedCase = caseAtStage("GROSSING", { blocks: oneOfThree() });
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(rail().queryByText(outstanding("A2, A3"))).toBeNull();
  });

  it("sums embedding up in the summary and names the outstanding cassettes on the row", async () => {
    await openAtEmbedding(oneOfThree());

    const label = messages["pathology.stage.embedding"];
    expect(summaryValue(label)).toBe(embeddedOf(1, 3));
    expect(summaryRow(label)).toHaveAttribute("title", outstanding("A2, A3"));
  });

  it("keeps a deactivated cassette out of the list until the list's switch is on", async () => {
    await openAtEmbedding([
      ...oneOfThree(),
      savedBlock("4", "A4", { active: false }),
    ]);

    expect(queryRowIn(EMBEDDING, "A4")).toBeNull();

    fireEvent.click(showDeactivatedSwitch(EMBEDDING));

    const deactivated = rowIn(EMBEDDING, "A4");
    expect(
      within(deactivated).getByText(messages["caseView.badge.deactivated"]),
    ).toBeInTheDocument();
    expect(
      within(deactivated).queryByRole("button", { name: embedName("A4") }),
    ).toBeNull();
  });

  it("offers no count input in the embedding section", async () => {
    await openAtEmbedding(oneOfThree());

    expect(section(EMBEDDING).querySelector('input[type="number"]')).toBeNull();
    expect(section(EMBEDDING).querySelector(".cds--number")).toBeNull();
  });
});

describe("Microtomy section", () => {
  const MICROTOMY = "pathology-section-microtomy";
  const asBlock = (row) => ({ ...row, cassetteState: "BLOCK" });

  const slideCount = (count) =>
    intl.formatMessage({ id: "pathology.badge.slideCount" }, { count });

  // The group's own header, apart from the slides under it.
  const groupHeader = (designation) =>
    within(
      slideGroup(designation).querySelector(
        ".pathology-case-view__group-header",
      ),
    );

  const openAtMicrotomy = async (overrides = {}, configurationProperties) => {
    servedCase = caseAtStage("MICROTOMY", overrides);
    renderCaseView(configurationProperties);
    await waitFor(() => expect(stageReadout()).not.toBeNull());
  };

  it("lists each saved block in use with its tissue and the count of its slides, and says so for a block with none", async () => {
    await openAtMicrotomy({
      blocks: [
        asBlock(savedBlock("1", "A1", { tissueTypeId: "21" })),
        asBlock(savedBlock("2", "A2")),
      ],
      slides: [
        savedSlide("5", "1", "1"),
        savedSlide("6", "2", "1"),
        savedSlide("7", "3", "1", { active: false }),
      ],
      tissueTypeNames: { 21: "Skin" },
    });

    expect(groupHeader("A1").getByText("Skin")).toBeInTheDocument();
    expect(groupHeader("A1").getByText(slideCount(2))).toBeInTheDocument();
    expect(groupHeader("A1").getByText("ACC9.A1")).toBeInTheDocument();
    expect(
      groupHeader("A2").getByText(
        messages["pathology.empty.noSlidesUnderBlock"],
      ),
    ).toBeInTheDocument();
    // The tissue says what it is to a screen reader, so "Not recorded" says
    // what is missing.
    expect(
      groupHeader("A2").getByText(messages["caseView.label.notRecorded"]),
    ).toHaveTextContent(
      messages["pathology.label.tissueType"] +
        " " +
        messages["caseView.label.notRecorded"],
    );
    expect(
      within(slideGroupBody("A1")).getAllByText(/^[12]$/, {
        selector: ".pathology-case-view__row-designation",
      }),
    ).toHaveLength(2);
    expect(
      within(section(MICROTOMY)).getByText(
        messages["pathology.label.blockByBlock"],
      ),
    ).toBeInTheDocument();
    // The section header counts the slides of the whole case.
    expect(
      within(
        section(MICROTOMY).querySelector(".cds--accordion__heading"),
      ).getByText(slideCount(2)),
    ).toBeInTheDocument();
  });

  it("adds a slide under the block whose Add slide was pressed, and posts its block, level and stain with no block picker", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1")), asBlock(savedBlock("2", "A2"))],
    });

    fireEvent.click(addSlideTo("A2"));

    const added = pendingRows(MICROTOMY);
    expect(added).toHaveLength(1);
    expect(slideGroupBody("A2")).toContainElement(added[0]);
    const row = added[0].closest(".pathology-case-view__row");
    expect(within(row).getAllByRole("combobox")).toEqual([stainCombobox(row)]);

    fireEvent.change(document.getElementById("slideLevel0"), {
      target: { value: "2" },
    });
    const user = userEvent.setup();
    await user.click(stainCombobox(row));
    await user.click(within(row).getByRole("option", { name: "PAS" }));

    const body = await postedCase();
    expect(body.slides).toEqual([
      { blockId: "2", level: "2", stainId: "32", location: "" },
    ]);
  });

  it("moves focus from the Add slide pressed to the new row's level", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [savedSlide("5", "1", "1")],
    });

    const user = userEvent.setup();
    await user.click(addSlideTo("A1"));

    const added = pendingRows(MICROTOMY)[0].closest(
      ".pathology-case-view__row",
    );
    const level = within(added).getByLabelText(
      new RegExp("^" + messages["pathology.label.level"]),
    );
    await waitFor(() => expect(level).toHaveFocus());
  });

  it("leaves focus where the person is typing when a slide is added", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [savedSlide("5", "1", "1")],
    });

    const existingLevel = document.getElementById("slideLevel0");
    existingLevel.focus();
    fireEvent.click(addSlideTo("A1"));
    await act(() => new Promise((resolve) => setTimeout(resolve, 0)));

    expect(pendingRows(MICROTOMY)).toHaveLength(1);
    expect(existingLevel).toHaveFocus();
  });

  it("holds a cassette's Add slide back until it is embedded, and says why", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1")), savedBlock("2", "A2")],
    });

    expect(addSlideTo("A1")).toBeEnabled();
    expect(addSlideTo("A1")).not.toHaveAttribute("title");
    expect(addSlideTo("A1")).not.toHaveAttribute("aria-describedby");
    expect(document.getElementById("slideGroupHint-1")).toBeNull();
    expect(addSlideTo("A2")).toBeDisabled();
    expect(addSlideTo("A2")).toHaveAttribute(
      "title",
      messages["pathology.locked.embedBeforeSlides"],
    );
    // A disabled button takes no focus, so the reason is written out too,
    // and the button is described by it.
    const hint = groupHeader("A2").getByText(
      messages["pathology.locked.embedBeforeSlides"],
    );
    expect(hint).toHaveAttribute("id", "slideGroupHint-2");
    expect(addSlideTo("A2")).toHaveAttribute(
      "aria-describedby",
      "slideGroupHint-2",
    );
  });

  it("offers every saved row in use once the laboratory has stopped tracking embedding", async () => {
    await openAtMicrotomy(
      { blocks: [savedBlock("2", "A2")] },
      { PATHOLOGY_STAGE_EMBEDDING_ENABLED: "false" },
    );

    expect(addSlideTo("A2")).toBeEnabled();
    fireEvent.click(addSlideTo("A2"));
    expect(pendingRows(MICROTOMY)).toHaveLength(1);
  });

  it("holds every Add slide back on a signed-out case, and says why", async () => {
    servedCase = caseAtStage("COMPLETED", {
      blocks: [asBlock(savedBlock("1", "A1")), savedBlock("2", "A2")],
    });
    renderCaseView({ PATHOLOGY_STAGE_EMBEDDING_ENABLED: "false" });
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    ["A1", "A2"].forEach((designation) => {
      expect(addSlideTo(designation)).toBeDisabled();
      expect(addSlideTo(designation)).toHaveAttribute(
        "title",
        messages["pathology.locked.caseCompleted"],
      );
      const hintId = addSlideTo(designation).getAttribute("aria-describedby");
      expect(document.getElementById(hintId)).toHaveTextContent(
        messages["pathology.locked.caseCompleted"],
      );
      expect(
        groupHeader(designation).getByText(
          messages["pathology.locked.caseCompleted"],
        ),
      ).toBeInTheDocument();
    });
  });

  it("says no cassette has been cut, and offers no Add slide, while the case has no saved cassette in use", async () => {
    await openAtMicrotomy({
      blocks: [savedBlock("1", "A1", { active: false })],
    });

    expect(
      within(section(MICROTOMY)).getByText(
        messages["pathology.empty.noCassettes"],
      ),
    ).toBeInTheDocument();
    expect(
      within(section(MICROTOMY)).queryByText(
        messages["pathology.action.addSlide"],
        { selector: "button" },
      ),
    ).toBeNull();
  });

  it("names a stain a slide holds after the laboratory has retired it, among the served ones", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [savedSlide("5", "1", "1", { stainId: "39" })],
      stainNames: { 39: "Orcein" },
    });

    const row = rowIn(MICROTOMY, "1");
    expect(stainCombobox(row)).toHaveValue("Orcein");
    const user = userEvent.setup();
    await user.click(stainCombobox(row));
    expect(
      within(row)
        .getAllByRole("option")
        .map((option) => option.textContent),
    ).toEqual(["H&E", "PAS", "Orcein"]);
  });

  it("holds the stain picker back and says why when the laboratory has configured no stains", async () => {
    stainCatalogue = [];
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [savedSlide("5", "1", "1")],
    });

    const row = rowIn(MICROTOMY, "1");
    expect(stainCombobox(row)).toBeDisabled();
    expect(
      within(row).getByText(messages["pathology.empty.noStains"]),
    ).toBeInTheDocument();
  });

  it("caps the level at the width the server stores", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [savedSlide("5", "1", "1", { level: "3" })],
    });

    const level = within(rowIn(MICROTOMY, "1")).getByLabelText(
      new RegExp("^" + messages["pathology.label.level"]),
    );
    expect(level).toHaveValue("3");
    expect(level).toHaveAttribute("maxLength", "16");
  });

  it("opens a block holding slides and closes one with none, keeps the slides on the page while closed, and opens a group a slide is added to", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1")), asBlock(savedBlock("2", "A2"))],
      slides: [savedSlide("5", "1", "1")],
    });

    expect(slidesToggle("A1")).toHaveAttribute("aria-expanded", "true");
    expect(slideGroupBody("A1")).not.toHaveAttribute("hidden");
    expect(slidesToggle("A2")).toHaveAttribute("aria-expanded", "false");
    expect(slideGroupBody("A2")).toHaveAttribute("hidden");

    fireEvent.click(slidesToggle("A1"));

    expect(slidesToggle("A1")).toHaveAttribute("aria-expanded", "false");
    expect(slideGroupBody("A1")).toHaveAttribute("hidden");
    expect(queryRowIn(MICROTOMY, "1")).toBeInTheDocument();

    // A slide added to a group the person closed opens it, so the new row
    // is never typed into out of sight.
    fireEvent.click(addSlideTo("A1"));
    expect(slidesToggle("A1")).toHaveAttribute("aria-expanded", "true");
    expect(slideGroupBody("A1")).not.toHaveAttribute("hidden");

    fireEvent.click(addSlideTo("A2"));
    expect(slidesToggle("A2")).toHaveAttribute("aria-expanded", "true");
    expect(slideGroupBody("A2")).not.toHaveAttribute("hidden");
  });

  it("says a block has no slides only when nothing is listed under it", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1")), asBlock(savedBlock("2", "A2"))],
      slides: [
        savedSlide("5", "1", "1", { active: false }),
        // A retired slide cut before slides named their block.
        { id: "6", designation: "7", blockId: null, active: false },
      ],
    });

    const noSlides = messages["pathology.empty.noSlidesUnderBlock"];
    expect(groupHeader("A1").getByText(noSlides)).toBeInTheDocument();

    fireEvent.click(showDeactivatedSwitch(MICROTOMY));

    // A1 lists its retired slide, so it has had one cut.
    expect(slideGroupBody("A1")).toContainElement(rowIn(MICROTOMY, "1"));
    expect(groupHeader("A1").queryByText(noSlides)).toBeNull();
    expect(groupHeader("A1").queryByText(slideCount(0))).toBeNull();
    expect(groupHeader("A2").getByText(noSlides)).toBeInTheDocument();
    const legacy = screen
      .getByRole("button", {
        name: messages["pathology.label.slidesWithoutBlock"],
      })
      .closest(".pathology-case-view__group");
    expect(legacy).toContainElement(rowIn(MICROTOMY, "7"));
    expect(
      within(
        legacy.querySelector(".pathology-case-view__group-header"),
      ).queryByText(noSlides),
    ).toBeNull();
  });

  it("keeps a retired block in sight while it still holds a slide in use, and offers it no Add slide", async () => {
    await openAtMicrotomy({
      blocks: [
        asBlock(savedBlock("1", "A1")),
        asBlock(savedBlock("2", "A2", { active: false })),
        asBlock(savedBlock("3", "A3", { active: false })),
      ],
      slides: [savedSlide("5", "1", "2")],
    });

    expect(
      groupHeader("A2").getByText(messages["caseView.badge.deactivated"]),
    ).toBeInTheDocument();
    expect(slideGroupBody("A2")).toContainElement(rowIn(MICROTOMY, "1"));
    expect(
      groupHeader("A2").queryByText(messages["pathology.action.addSlide"]),
    ).toBeNull();
    // A retired block with no slide in use waits for the switch.
    expect(
      screen.queryByRole("button", {
        name: intl.formatMessage(
          { id: "pathology.label.slidesOf" },
          { designation: "A3" },
        ),
      }),
    ).toBeNull();

    fireEvent.click(showDeactivatedSwitch(MICROTOMY));
    expect(slideGroup("A3")).toBeInTheDocument();
  });

  it("lists the slides no block is recorded for together, last, with no Add slide", async () => {
    await openAtMicrotomy({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [
        savedSlide("5", "1", "1"),
        // A slide cut before slides named their block.
        { id: "6", designation: "7", blockId: null, active: true },
      ],
    });

    const legacyToggle = screen.getByRole("button", {
      name: messages["pathology.label.slidesWithoutBlock"],
    });
    const legacy = legacyToggle.closest(".pathology-case-view__group");
    const groups = section(MICROTOMY).querySelectorAll(
      ".pathology-case-view__group",
    );
    expect(groups[groups.length - 1]).toBe(legacy);
    expect(legacy).toContainElement(rowIn(MICROTOMY, "7"));
    expect(
      within(legacy).queryByText(messages["pathology.action.addSlide"], {
        selector: "button",
      }),
    ).toBeNull();
  });

  it("shows the slides on record read-only once the laboratory has stopped tracking microtomy", async () => {
    servedCase = caseAtStage("STAINING", {
      // A2 is still a cassette, which would hold its Add slide back for a
      // reason of its own on a section the bench can edit.
      blocks: [asBlock(savedBlock("1", "A1")), savedBlock("2", "A2")],
      slides: [savedSlide("5", "1", "1", { level: "1" })],
    });
    renderCaseView({ PATHOLOGY_STAGE_MICROTOMY_ENABLED: "false" });
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const microtomy = section(MICROTOMY);
    expect(
      within(microtomy.querySelector(".cds--accordion__heading")).getByText(
        messages["pathology.locked.stageDisabled"],
      ),
    ).toBeInTheDocument();
    expect(
      within(microtomy).getByText(
        messages["pathology.banner.stageDisabledRows"],
      ),
    ).toBeInTheDocument();
    expect(document.getElementById("slideLevel0")).toBeDisabled();
    expect(document.getElementById("slideLocation0")).toBeDisabled();
    expect(addSlideTo("A1")).toBeDisabled();
    // The badge says why the whole section is read-only, so no block adds a
    // reason of its own.
    ["A1", "A2"].forEach((designation) => {
      expect(addSlideTo(designation)).toBeDisabled();
      expect(addSlideTo(designation)).not.toHaveAttribute("aria-describedby");
    });
    expect(
      microtomy.querySelector(".pathology-case-view__group-hint"),
    ).toBeNull();
    expect(
      within(microtomy).queryByText(messages["common.deactivate"], {
        selector: "button",
      }),
    ).toBeNull();
    // Still not applicable on the rail, and the slide on record still counts.
    expect(
      rail().getByText(messages["pathology.stage.microtomy"]).closest("li"),
    ).toHaveTextContent(messages["caseView.badge.notApplicable"]);
    expect(summaryValue(messages["pathology.label.slides"])).toBe("1");
  });

  it("keeps a switched-off microtomy with no slides locked, saying it is not tracked", async () => {
    servedCase = caseAtStage("STAINING", {
      blocks: [asBlock(savedBlock("1", "A1"))],
    });
    renderCaseView({ PATHOLOGY_STAGE_MICROTOMY_ENABLED: "false" });
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(
      within(section(MICROTOMY)).queryByText(
        messages["pathology.banner.stageDisabledRows"],
      ),
    ).toBeNull();
    expect(
      section(MICROTOMY).querySelector("button.cds--accordion__heading"),
    ).toBeDisabled();
  });
  // FR-7.3 to FR-7.5: a saved slide's printed label is scanned, or typed as
  // printed, against its block, and only a match makes it Verified.
  describe("checking a slide's label against its block", () => {
    const stamp = { verifiedAt: "09/11/2026 10:05", verifiedBy: "Tech, Tina" };

    const twoSlides = (overrides = {}) => ({
      blocks: [asBlock(savedBlock("1", "A1"))],
      slides: [
        savedSlide("5", "1", "1"),
        savedSlide("6", "2", "1", { barcode: "ACC9.A1.2" }),
      ],
      labelVerifications: { 5: stamp },
      ...overrides,
    });

    const verifyName = (slide) =>
      intl.formatMessage({ id: "pathology.action.verifyLabelOf" }, { slide });

    const verifyButton = (slide) =>
      screen.getByRole("button", { name: verifyName(slide) });

    const queryVerifyButton = (slide) =>
      screen.queryByRole("button", { name: verifyName(slide) });

    const verifyBlock = (slideId) =>
      document.getElementById("verifyLabel-" + slideId);

    const confirmButton = (slideId) =>
      buttonWithText(
        verifyBlock(slideId),
        messages["pathology.action.confirmLabel"],
      );

    const scanBlockField = (slideId) =>
      document.getElementById("scanBlock-" + slideId);

    const scanSlideField = (slideId) =>
      document.getElementById("scanSlide-" + slideId);

    const fillScan = (slideId, block, slide) => {
      fireEvent.change(scanBlockField(slideId), { target: { value: block } });
      fireEvent.change(scanSlideField(slideId), { target: { value: slide } });
    };

    const lastVerifyPost = () =>
      postToOpenElisServerJsonResponse.mock.calls.at(-1);

    const answerVerify = async (response) => {
      const callback = lastVerifyPost()[2];
      await act(async () => {
        callback(response);
      });
    };

    const tagOf = (row) =>
      within(row).queryByText(
        new RegExp(
          "^(" +
            messages["pathology.badge.verified"] +
            "|" +
            messages["pathology.badge.unverified"] +
            ")$",
        ),
        { selector: ".cds--tag__label" },
      );

    it("tags each saved slide with a block Verified, naming who checked it and when, or Unverified, and tags no other row", async () => {
      await openAtMicrotomy(
        twoSlides({
          slides: [
            savedSlide("5", "1", "1"),
            savedSlide("6", "2", "1"),
            { id: "8", designation: "9", blockId: null, active: true },
          ],
        }),
      );

      const verified = rowIn(MICROTOMY, "1");
      expect(tagOf(verified)).toHaveTextContent(
        messages["pathology.badge.verified"],
      );
      const verifiedBy = intl.formatMessage(
        { id: "pathology.badge.verifiedBy" },
        { name: "Tech, Tina", date: "09/11/2026 10:05" },
      );
      expect(
        verified.querySelector(".pathology-case-view__label-verification"),
      ).toHaveAttribute("title", verifiedBy);
      // The verifier is said to a screen reader too, not only on hover.
      expect(within(verified).getByText(verifiedBy)).toHaveClass(
        "cds--visually-hidden",
      );
      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.unverified"],
      );
      // A slide cut before slides named their block has nothing to check.
      expect(tagOf(rowIn(MICROTOMY, "9"))).toBeNull();

      fireEvent.click(addSlideTo("A1"));
      const added = pendingRows(MICROTOMY)[0].closest(
        ".pathology-case-view__row",
      );
      expect(tagOf(added)).toBeNull();
    });

    it("keeps the tag on a retired slide", async () => {
      await openAtMicrotomy(
        twoSlides({
          slides: [
            savedSlide("5", "1", "1", { active: false }),
            savedSlide("6", "2", "1", { active: false }),
          ],
        }),
      );

      fireEvent.click(showDeactivatedSwitch(MICROTOMY));

      expect(tagOf(rowIn(MICROTOMY, "1"))).toHaveTextContent(
        messages["pathology.badge.verified"],
      );
      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.unverified"],
      );
    });

    it("opens the check under an unverified slide with the block field in focus, and holds Confirm back until both fields are filled, saying why", async () => {
      await openAtMicrotomy(twoSlides());

      expect(queryVerifyButton("A1.1")).toBeNull();
      const toggle = verifyButton("A1.2");
      expect(toggle).toHaveTextContent(
        messages["pathology.action.verifyLabel"],
      );
      expect(toggle).toHaveAttribute("aria-expanded", "false");
      expect(toggle).toHaveAttribute("aria-controls", "verifyLabel-6");
      expect(verifyBlock("6")).toBeNull();

      const user = userEvent.setup();
      await user.click(toggle);

      expect(toggle).toHaveAttribute("aria-expanded", "true");
      expect(rowIn(MICROTOMY, "2")).toContainElement(verifyBlock("6"));
      await waitFor(() => expect(scanBlockField("6")).toHaveFocus());
      expect(
        within(verifyBlock("6")).getByText(
          messages["pathology.label.scanVerificationHint"],
        ),
      ).toBeInTheDocument();
      expect(
        within(verifyBlock("6")).getByLabelText(
          new RegExp("^" + messages["pathology.label.scanBlock"]),
        ),
      ).toBe(scanBlockField("6"));
      expect(
        within(verifyBlock("6")).getByLabelText(
          new RegExp("^" + messages["pathology.label.scanSlideLabel"]),
        ),
      ).toBe(scanSlideField("6"));

      const hold = messages["pathology.locked.scanBothFields"];
      expect(confirmButton("6")).toBeDisabled();
      expect(confirmButton("6")).toHaveAttribute("title", hold);
      expect(
        document.getElementById(
          confirmButton("6").getAttribute("aria-describedby"),
        ),
      ).toHaveTextContent(hold);

      fireEvent.change(scanBlockField("6"), { target: { value: "ACC9.A1" } });
      expect(confirmButton("6")).toBeDisabled();
      fireEvent.change(scanSlideField("6"), { target: { value: "   " } });
      expect(confirmButton("6")).toBeDisabled();
      fireEvent.change(scanSlideField("6"), {
        target: { value: "ACC9.A1.2" },
      });
      expect(confirmButton("6")).toBeEnabled();
      expect(confirmButton("6")).not.toHaveAttribute("title");
      expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
    });

    it("posts both scans to the slide's check, then marks it Verified, says so, and leaves the form clean without reading the case again", async () => {
      await openAtMicrotomy(twoSlides());
      const fetchesBefore = caseFetchCount();

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", " ACC9.A1 ", "ACC9.A1.2");
      fireEvent.click(confirmButton("6"));

      const [url, body] = lastVerifyPost();
      expect(url).toBe("/rest/pathology/slide/6/verify-label");
      expect(JSON.parse(body)).toEqual({
        block: "ACC9.A1",
        slide: "ACC9.A1.2",
      });

      await answerVerify({
        id: 6,
        designation: "2",
        barcode: "ACC9.A1.2",
        blockId: 1,
        active: true,
        labelVerification: {
          verifiedAt: "09/11/2026 10:07",
          verifiedBy: "Session, Sam",
        },
      });

      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.verified"],
      );
      expect(
        rowIn(MICROTOMY, "2").querySelector(
          ".pathology-case-view__label-verification",
        ),
      ).toHaveAttribute(
        "title",
        intl.formatMessage(
          { id: "pathology.badge.verifiedBy" },
          { name: "Session, Sam", date: "09/11/2026 10:07" },
        ),
      );
      expect(verifyBlock("6")).toBeNull();
      expect(queryVerifyButton("A1.2")).toBeNull();
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "success",
          message: intl.formatMessage(
            { id: "pathology.toast.labelVerified" },
            { slide: "A1.2" },
          ),
        }),
      );
      expect(caseFetchCount()).toBe(fetchesBefore);
      // A check changes nothing a save posts, so it is no unsaved work.
      expect(
        screen.getByRole("button", {
          name: messages["caseView.action.discard"],
        }),
      ).toBeDisabled();
      // No label is left to check, so focus goes to the section's header.
      await waitFor(() =>
        expect(
          section(MICROTOMY).querySelector("button.cds--accordion__heading"),
        ).toHaveFocus(),
      );
    });

    it("moves on from the block field with Enter and confirms from the slide field with Enter, as a scanner ends each read", async () => {
      await openAtMicrotomy(twoSlides());

      fireEvent.click(verifyButton("A1.2"));
      fireEvent.change(scanBlockField("6"), { target: { value: "ACC9.A1" } });
      scanBlockField("6").focus();
      pressEnter(scanBlockField("6"));

      expect(scanSlideField("6")).toHaveFocus();
      expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();

      fireEvent.change(scanSlideField("6"), {
        target: { value: "ACC9.A1.2" },
      });
      pressEnter(scanSlideField("6"));

      expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
      expect(lastVerifyPost()[0]).toBe("/rest/pathology/slide/6/verify-label");
      // A second Enter while the first check is out posts nothing more.
      pressEnter(scanSlideField("6"));
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
      expect(confirmButton("6")).toBeDisabled();
    });

    it("says a label that belongs to another block does not match, naming both, and leaves the slide unverified with its scans in place", async () => {
      await openAtMicrotomy(twoSlides());

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "ACC9.A2.1");
      fireEvent.click(confirmButton("6"));
      await answerVerify({
        status: 409,
        conflict: "label",
        messageKey: "pathology.banner.labelMismatch",
        messageArgs: { slideBarcode: "ACC9.A2.1", blockBarcode: "ACC9.A1" },
        error: "Slide label does not match",
      });

      // Carbon's text inputs carry empty counter alerts of their own.
      const alert = verifyBlock("6").querySelector(".cds--inline-notification");
      expect(alert).toHaveAttribute("role", "alert");
      expect(alert).toHaveClass("cds--inline-notification--error");
      expect(alert).toHaveTextContent(
        messages["pathology.banner.labelMismatchTitle"],
      );
      expect(alert).toHaveTextContent(
        intl.formatMessage(
          { id: "pathology.banner.labelMismatch" },
          { slideBarcode: "ACC9.A2.1", blockBarcode: "ACC9.A1" },
        ),
      );
      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.unverified"],
      );
      expect(scanBlockField("6")).toHaveValue("ACC9.A1");
      expect(scanSlideField("6")).toHaveValue("ACC9.A2.1");
      await waitFor(() => expect(scanSlideField("6")).toHaveFocus());
      expect(addNotification).not.toHaveBeenCalled();
    });

    // A scanner types into the field that holds focus, so after a mismatch
    // the next read must replace the old one, not run on after it.
    it("lets the rescan after a mismatch replace what was scanned, posting only the new read", async () => {
      await openAtMicrotomy(twoSlides());
      const user = userEvent.setup();

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "ACC9.A2.1");
      fireEvent.click(confirmButton("6"));
      await answerVerify({
        status: 409,
        conflict: "label",
        messageKey: "pathology.banner.labelMismatch",
        messageArgs: { slideBarcode: "ACC9.A2.1", blockBarcode: "ACC9.A1" },
      });
      await waitFor(() => expect(scanSlideField("6")).toHaveFocus());

      await user.keyboard("ACC9.A1.2{Enter}");

      expect(scanSlideField("6")).toHaveValue("ACC9.A1.2");
      expect(JSON.parse(lastVerifyPost()[1])).toEqual({
        block: "ACC9.A1",
        slide: "ACC9.A1.2",
      });
    });

    // A scanner ends its read with Enter in the slide field, so focus never
    // leaves it and no focus event selects the old value.
    it("lets the rescan replace what was scanned when the mismatch came from Enter in the slide field", async () => {
      await openAtMicrotomy(twoSlides());
      const user = userEvent.setup();

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "");
      scanSlideField("6").focus();
      await user.keyboard("ACC9.A2.1{Enter}");
      await answerVerify({
        status: 409,
        conflict: "label",
        messageKey: "pathology.banner.labelMismatch",
        messageArgs: { slideBarcode: "ACC9.A2.1", blockBarcode: "ACC9.A1" },
      });
      await waitFor(() => {
        expect(scanSlideField("6")).toHaveFocus();
        expect(scanSlideField("6").selectionEnd).toBe("ACC9.A2.1".length);
        expect(scanSlideField("6").selectionStart).toBe(0);
      });

      await user.keyboard("ACC9.A1.2{Enter}");

      expect(scanSlideField("6")).toHaveValue("ACC9.A1.2");
      expect(JSON.parse(lastVerifyPost()[1])).toEqual({
        block: "ACC9.A1",
        slide: "ACC9.A1.2",
      });
    });

    it("names the slide on its Confirm match and Cancel, so two open checks are told apart", async () => {
      await openAtMicrotomy(twoSlides({ labelVerifications: {} }));

      fireEvent.click(verifyButton("A1.1"));
      fireEvent.click(verifyButton("A1.2"));

      [
        ["5", "A1.1"],
        ["6", "A1.2"],
      ].forEach(([slideId, name]) => {
        expect(confirmButton(slideId)).toHaveTextContent(name);
        expect(
          buttonWithText(verifyBlock(slideId), messages["common.cancel"]),
        ).toHaveTextContent(name);
      });
    });

    // A check landing during the case save races the same slide.
    it("holds Verify and Confirm match while a save is out, saying so", async () => {
      await openAtMicrotomy(twoSlides());

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "ACC9.A1.2");
      // The second slide's level, so there is something to save.
      fireEvent.change(document.getElementById("slideLevel1"), {
        target: { value: "4" },
      });
      fireEvent.click(saveDraftButton());
      await waitFor(() =>
        expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
      );

      const inFlight = messages["pathology.locked.requestInFlight"];
      expect(verifyButton("A1.2")).toBeDisabled();
      expect(verifyButton("A1.2")).toHaveAttribute("title", inFlight);
      expect(confirmButton("6")).toBeDisabled();
      expect(confirmButton("6")).toHaveAttribute("title", inFlight);
      pressEnter(scanSlideField("6"));
      expect(
        postToOpenElisServerJsonResponse.mock.calls.filter(([url]) =>
          String(url).includes("verify-label"),
        ),
      ).toHaveLength(0);
    });

    it("tells a lost race on the slide in its own words and reads a clean case again", async () => {
      await openAtMicrotomy(twoSlides());
      const fetchesBefore = caseFetchCount();

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "ACC9.A1.2");
      fireEvent.click(confirmButton("6"));
      await answerVerify({ status: 409, conflict: "version", error: "x" });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["pathology.toast.verifyFailed"],
        }),
      );
      expect(caseFetchCount()).toBe(fetchesBefore + 1);
    });

    it("tells a refusal the server names in the reader's language", async () => {
      await openAtMicrotomy(twoSlides());

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "ACC9.A1.2");
      fireEvent.click(confirmButton("6"));
      await answerVerify({
        status: 400,
        error: "This slide has been deactivated.",
        messageKey: "pathology.error.slideRetired",
        messageArgs: {},
      });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["pathology.error.slideRetired"],
        }),
      );
      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.unverified"],
      );
    });

    it("asks for the block and the slide as printed where the laboratory has no scanner", async () => {
      await openAtMicrotomy(twoSlides(), {
        PATHOLOGY_SCAN_VERIFICATION_REQUIRED: " false ",
      });

      fireEvent.click(verifyButton("A1.2"));

      const block = within(verifyBlock("6"));
      expect(
        block.getByText(messages["pathology.label.confirmVerificationHint"]),
      ).toBeInTheDocument();
      expect(
        block.queryByText(messages["pathology.label.scanVerificationHint"]),
      ).toBeNull();
      expect(
        block.getByLabelText(
          new RegExp("^" + messages["pathology.label.block"]),
        ),
      ).toBe(scanBlockField("6"));
      expect(
        block.getByLabelText(
          new RegExp("^" + messages["pathology.label.slide"]),
        ),
      ).toBe(scanSlideField("6"));
      expect(
        block.queryByLabelText(
          new RegExp("^" + messages["pathology.label.scanBlock"]),
        ),
      ).toBeNull();
    });

    it("closes the check on Cancel, forgets what was scanned, and gives focus back to Verify", async () => {
      await openAtMicrotomy(twoSlides());

      fireEvent.click(verifyButton("A1.2"));
      fillScan("6", "ACC9.A1", "ACC9.A1.2");
      fireEvent.click(
        buttonWithText(verifyBlock("6"), messages["common.cancel"]),
      );

      expect(verifyBlock("6")).toBeNull();
      expect(verifyButton("A1.2")).toHaveAttribute("aria-expanded", "false");
      await waitFor(() => expect(verifyButton("A1.2")).toHaveFocus());
      fireEvent.click(verifyButton("A1.2"));
      expect(scanBlockField("6")).toHaveValue("");
      expect(scanSlideField("6")).toHaveValue("");
    });

    it("offers no check on a signed-out case", async () => {
      servedCase = caseAtStage("COMPLETED", twoSlides());
      renderCaseView();
      await waitFor(() => expect(stageReadout()).not.toBeNull());

      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.unverified"],
      );
      expect(queryVerifyButton("A1.2")).toBeNull();
    });

    it("offers no check on a section shown only for reading", async () => {
      servedCase = caseAtStage("STAINING", twoSlides());
      renderCaseView({ PATHOLOGY_STAGE_MICROTOMY_ENABLED: "false" });
      await waitFor(() => expect(stageReadout()).not.toBeNull());

      expect(tagOf(rowIn(MICROTOMY, "2"))).toHaveTextContent(
        messages["pathology.badge.unverified"],
      );
      expect(queryVerifyButton("A1.2")).toBeNull();
    });

    it("offers no check on an unsaved, a blockless or a retired slide", async () => {
      await openAtMicrotomy(
        twoSlides({
          slides: [
            savedSlide("6", "2", "1", { active: false }),
            { id: "8", designation: "9", blockId: null, active: true },
          ],
          labelVerifications: {},
        }),
      );

      fireEvent.click(showDeactivatedSwitch(MICROTOMY));
      fireEvent.click(addSlideTo("A1"));

      expect(rowIn(MICROTOMY, "2")).toBeInTheDocument();
      expect(rowIn(MICROTOMY, "9")).toBeInTheDocument();
      expect(pendingRows(MICROTOMY)).toHaveLength(1);
      expect(
        within(section(MICROTOMY)).queryByText(
          messages["pathology.action.verifyLabel"],
          { selector: "button" },
        ),
      ).toBeNull();
    });

    it("opens the section at microtomy on a warning naming every unchecked slide", async () => {
      await openAtMicrotomy(
        twoSlides({
          slides: [
            savedSlide("5", "1", "1"),
            savedSlide("6", "2", "1"),
            savedSlide("7", "3", "1"),
          ],
        }),
      );

      const title = intl.formatMessage(
        { id: "pathology.banner.slidesUnverified" },
        { count: 2 },
      );
      const banner = within(section(MICROTOMY))
        .getByText(title)
        .closest(".cds--inline-notification");
      expect(banner).toHaveClass("cds--inline-notification--warning");
      expect(banner).toHaveTextContent(
        intl.formatMessage(
          { id: "pathology.banner.slidesUnverifiedDetail" },
          { designations: "A1.2, A1.3" },
        ),
      );
    });

    it("shows no unchecked-label warning on a case past microtomy", async () => {
      servedCase = caseAtStage("STAINING", twoSlides());
      renderCaseView();
      await waitFor(() => expect(stageReadout()).not.toBeNull());

      expect(
        within(section(MICROTOMY)).queryByText(
          intl.formatMessage(
            { id: "pathology.banner.slidesUnverified" },
            { count: 1 },
          ),
        ),
      ).toBeNull();
    });
  });
});

// FR-8.1 to FR-8.4: each slide is marked stained, or unsatisfactory, and its
// coverslip passed or failed, from its own row or as a batch of selected
// slides that the confirmation names in full. Before this the two sections
// said OpenELIS recorded nothing at either stage.
describe("Staining and Coverslipping sections", () => {
  const STAINING = "pathology-section-staining";
  const COVERSLIPPING = "pathology-section-coverslipping";
  const asBlock = (row) => ({ ...row, cassetteState: "BLOCK" });

  // Two blocks and three slides: A1.1 stained, A1.2 with a stain saved and
  // nothing recorded, A2.1 with no stain yet.
  const slideWork = (overrides = {}) => ({
    blocks: [asBlock(savedBlock("1", "A1")), asBlock(savedBlock("2", "A2"))],
    slides: [
      savedSlide("5", "1", "1", { stainId: "31", stainStatus: "STAINED" }),
      savedSlide("6", "2", "1", { stainId: "32" }),
      savedSlide("7", "1", "2", { barcode: "ACC9.A2.1" }),
    ],
    stainNames: { 31: "H&E", 32: "PAS" },
    stainStamps: { 5: { at: "16/11/2026 09:00", by: "Tech, Tina" } },
    labelVerifications: {},
    ...overrides,
  });

  const openAt = async (status, overrides = {}, configurationProperties) => {
    servedCase = caseAtStage(status, slideWork(overrides));
    renderCaseView(configurationProperties);
    await waitFor(() => expect(stageReadout()).not.toBeNull());
  };

  const slideRow = (table, id) =>
    document.querySelector(`[data-testid="${table}Row-${id}"]`);

  const named = (key, slide) => intl.formatMessage({ id: key }, { slide });

  const buttonNamed = (key, slide) =>
    screen.getByRole("button", { name: named(key, slide) });

  // Both tables list the same slides, so a selection is found in its own.
  const selectBox = (sectionId, slide) =>
    within(section(sectionId)).getByRole("checkbox", {
      name: slide
        ? named("pathology.label.selectSlide", slide)
        : messages["pathology.label.selectAllSlides"],
    });

  const lastJsonPost = () => postToOpenElisServerJsonResponse.mock.calls.at(-1);

  const answerSlideWork = async (response) => {
    const callback = lastJsonPost()[2];
    await act(async () => {
      callback(response);
    });
  };

  const describedBy = (element) =>
    element
      .getAttribute("aria-describedby")
      .split(" ")
      .map((id) => document.getElementById(id).textContent)
      .join(" ");

  const tagIn = (row, text) =>
    within(row).getByText(text, { selector: ".cds--tag, .cds--tag *" });

  describe("staining", () => {
    it("lists each saved slide named under its block, with its status and who stained it", async () => {
      await openAt("STAINING");

      const stained = within(slideRow("staining", "5"));
      expect(stained.getByText("A1.1")).toBeInTheDocument();
      // The table has no room for the barcode: it is read out with the
      // name and shown on hover, as the Microtomy section shows it.
      const barcode = stained.getByText("ACC9.A1.1");
      expect(barcode.closest(".cds--visually-hidden")).not.toBeNull();
      expect(barcode.closest("td")).toHaveAttribute("title", "ACC9.A1.1");
      expect(
        stained.getByText(messages["pathology.badge.stained"]),
      ).toBeInTheDocument();
      expect(
        stained.getByText(
          intl.formatMessage(
            { id: "pathology.label.stampedBy" },
            { name: "Tech, Tina", date: "16/11/2026 09:00" },
          ),
        ),
      ).toBeInTheDocument();
      expect(slideRow("staining", "7")).toHaveTextContent("A2.1");
    });

    it("shows Pending in the pending color while the bench still owes the stain, through coverslipping", async () => {
      await openAt("COVERSLIPPING");

      expect(
        tagIn(slideRow("staining", "6"), messages["common.pending"]).closest(
          ".cds--tag",
        ),
      ).toHaveClass("cds--tag--purple");
    });

    it("reads a slide with nothing recorded as Not recorded, in gray, once the case is with the pathologist", async () => {
      hasRole.mockReturnValue(true);
      await openAt("READY_PATHOLOGIST");

      expect(
        tagIn(
          slideRow("staining", "6"),
          messages["common.notRecorded"],
        ).closest(".cds--tag"),
      ).toHaveClass("cds--tag--gray");
    });

    it("names each row action by the words it shows and then the slide", async () => {
      await openAt("STAINING");

      ["markStained-6", "markUnsatisfactory-6"].forEach((id) => {
        const button = document.getElementById(id);
        const label = button.getAttribute("aria-label");
        expect(label.startsWith(button.textContent)).toBe(true);
        expect(label).toContain("A1.2");
      });
      expect(
        buttonNamed("pathology.action.markStainedOf", "A1.2"),
      ).toHaveTextContent(messages["pathology.action.markStained"]);
    });

    it("marks one slide stained from its row, posting only that slide, and names it in a success toast", async () => {
      await openAt("STAINING");
      const fetchesBefore = caseFetchCount();

      fireEvent.click(buttonNamed("pathology.action.markStainedOf", "A1.2"));

      const [url, body] = lastJsonPost();
      expect(url).toBe(CASE_URL + "/slides/stain-status");
      expect(JSON.parse(body)).toEqual({ slideIds: ["6"], status: "STAINED" });

      await answerSlideWork({ slides: [{ id: "6", stainStatus: "STAINED" }] });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "success",
          message: intl.formatMessage(
            { id: "pathology.toast.slidesStained" },
            { slides: "A1.2" },
          ),
        }),
      );
      expect(caseFetchCount()).toBe(fetchesBefore + 1);
    });

    it("tells an unsatisfactory mark as information, not as a success", async () => {
      await openAt("STAINING");

      expect(
        screen.queryByRole("button", {
          name: named("pathology.action.markStainedOf", "A1.1"),
        }),
      ).toBeNull();
      fireEvent.click(
        buttonNamed("pathology.action.markUnsatisfactoryOf", "A1.1"),
      );
      expect(JSON.parse(lastJsonPost()[1])).toEqual({
        slideIds: ["5"],
        status: "UNSATISFACTORY",
      });
      await answerSlideWork({ slides: [] });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "info",
          message: intl.formatMessage(
            { id: "pathology.toast.slidesUnsatisfactory" },
            { slides: "A1.1" },
          ),
        }),
      );
    });

    it("moves focus to the next slide still to stain once the case is read back", async () => {
      await openAt("STAINING", {
        slides: [
          savedSlide("5", "1", "1", { stainId: "31" }),
          savedSlide("6", "2", "1", { stainId: "32" }),
        ],
      });

      const button = buttonNamed("pathology.action.markStainedOf", "A1.1");
      button.focus();
      fireEvent.click(button);
      servedCase = caseAtStage(
        "STAINING",
        slideWork({
          slides: [
            savedSlide("5", "1", "1", {
              stainId: "31",
              stainStatus: "STAINED",
            }),
            savedSlide("6", "2", "1", { stainId: "32" }),
          ],
        }),
      );
      await answerSlideWork({ slides: [] });

      await waitFor(() =>
        expect(document.getElementById("markStained-6")).toHaveFocus(),
      );
    });

    it("keeps the table, the selection and every button on the page, held, while a mark is out", async () => {
      await openAt("STAINING");
      fireEvent.click(selectBox(STAINING, "A1.2"));

      fireEvent.click(buttonNamed("pathology.action.markStainedOf", "A1.2"));

      expect(selectBox(STAINING, "A1.2")).toBeChecked();
      expect(document.getElementById("stainingBatchAction")).toBeDisabled();
      expect(document.getElementById("markStained-6")).toBeDisabled();
      expect(document.getElementById("markUnsatisfactory-7")).toBeDisabled();
      expect(document.getElementById("stainingStain2")).toBeDisabled();
      expect(document.getElementById("stainingHold")).toHaveTextContent(
        messages["pathology.locked.requestInFlight"],
      );
    });

    // The save reads the case back, so a stain picked while it is out would
    // be written over by the answer.
    it("holds the staining row's stain picker while a save is out", async () => {
      await openAt("STAINING");

      fireEvent.click(saveDraftButton());
      await waitFor(() =>
        expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
      );

      expect(document.getElementById("stainingStain2")).toBeDisabled();

      const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
      await act(async () => {
        await callback({ status: 200, json: async () => ({}) });
      });

      expect(document.getElementById("stainingStain2")).toBeEnabled();
    });

    it("puts focus back on the button that started a refused mark once the case is read again", async () => {
      await openAt("STAINING");

      const button = document.getElementById("markStained-6");
      button.focus();
      fireEvent.click(button);
      // A browser drops focus from a button once it is disabled; jsdom keeps
      // it there, so the test drops it the way the browser would.
      expect(button).toBeDisabled();
      const elsewhere = document.createElement("input");
      document.body.appendChild(elsewhere);
      elsewhere.focus();
      elsewhere.remove();
      expect(document.activeElement).toBe(document.body);
      await answerSlideWork({
        status: 400,
        messageKey: "pathology.error.stainMissing",
        messageArgs: { designations: "A1.2" },
      });

      await waitFor(() =>
        expect(document.getElementById("markStained-6")).toHaveFocus(),
      );
      expect(document.getElementById("markStained-6")).toBeEnabled();
    });

    it("names every selected slide before a batch is marked stained, ties the question to Confirm, and posts their ids", async () => {
      await openAt("STAINING");

      fireEvent.click(selectBox(STAINING, "A1.1"));
      fireEvent.click(selectBox(STAINING, "A1.2"));
      expect(
        within(section(STAINING)).getByText(
          intl.formatMessage(
            { id: "pathology.label.slidesSelected" },
            { count: 2 },
          ),
        ),
      ).toBeInTheDocument();

      fireEvent.click(document.getElementById("stainingBatchAction"));

      const question = intl.formatMessage(
        { id: "pathology.label.confirmStainBatch" },
        { slides: "A1.1, A1.2" },
      );
      const group = screen.getByRole("group", { name: question });
      expect(group.id).toBe("stainingBatchConfirm");
      const confirm = document.getElementById("stainingBatchConfirmButton");
      expect(describedBy(confirm)).toBe(question);
      expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
      await waitFor(() => expect(confirm).toHaveFocus());

      fireEvent.click(confirm);

      expect(JSON.parse(lastJsonPost()[1])).toEqual({
        slideIds: ["5", "6"],
        status: "STAINED",
      });
      await answerSlideWork({ slides: [] });
      // A1.1 was stained already, so the toast names only the slide it
      // changed.
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          message: intl.formatMessage(
            { id: "pathology.toast.slidesStained" },
            { slides: "A1.2" },
          ),
        }),
      );
      await waitFor(() =>
        expect(document.getElementById("stainingBatchConfirm")).toBeNull(),
      );
      expect(selectBox(STAINING, "A1.2")).not.toBeChecked();
    });

    it("says nothing changed when every slide in a batch already carried the mark", async () => {
      await openAt("STAINING");

      fireEvent.click(selectBox(STAINING, "A1.1"));
      fireEvent.click(document.getElementById("stainingBatchAction"));
      fireEvent.click(document.getElementById("stainingBatchConfirmButton"));
      await answerSlideWork({ slides: [] });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          message: intl.formatMessage(
            { id: "pathology.toast.slidesUnchanged" },
            { slides: "A1.1" },
          ),
        }),
      );
    });

    it("puts focus back on the batch button when the confirmation is cancelled, and posts nothing", async () => {
      await openAt("STAINING");

      fireEvent.click(selectBox(STAINING, "A1.2"));
      fireEvent.click(document.getElementById("stainingBatchAction"));
      fireEvent.click(document.getElementById("stainingBatchCancel"));

      expect(document.getElementById("stainingBatchConfirm")).toBeNull();
      await waitFor(() =>
        expect(document.getElementById("stainingBatchAction")).toHaveFocus(),
      );
      expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
    });

    it("holds the batch back naming each selected slide with no stain saved", async () => {
      await openAt("STAINING");

      fireEvent.click(selectBox(STAINING));
      fireEvent.click(document.getElementById("stainingBatchAction"));

      const confirm = document.getElementById("stainingBatchConfirmButton");
      const reason = intl.formatMessage(
        { id: "pathology.locked.stainMissingFor" },
        { designations: "A2.1" },
      );
      expect(confirm).toBeDisabled();
      expect(confirm).toHaveAttribute("title", reason);
      expect(describedBy(confirm)).toContain(reason);
    });

    it("holds Mark stained on a slide with no stain saved, saying why under it and in its title", async () => {
      await openAt("STAINING");

      const button = document.getElementById("markStained-7");
      expect(button).toBeDisabled();
      expect(button).toHaveAttribute(
        "title",
        messages["pathology.locked.stainMissing"],
      );
      expect(describedBy(button)).toBe(
        messages["pathology.locked.stainMissing"],
      );
      expect(document.getElementById("markUnsatisfactory-7")).toBeEnabled();
    });

    it("holds every mark while the form holds unsaved work, and says so once in a line the buttons point at", async () => {
      await openAt("STAINING");

      const user = userEvent.setup();
      await user.click(document.getElementById("stainingStain2"));
      await user.click(
        within(slideRow("staining", "7")).getByRole("option", { name: "PAS" }),
      );

      const hold = document.getElementById("stainingHold");
      expect(hold).toHaveTextContent(
        messages["pathology.locked.saveBeforeMarking"],
      );
      expect(hold).not.toHaveClass("cds--visually-hidden");
      const button = document.getElementById("markStained-6");
      expect(button).toBeDisabled();
      expect(button.getAttribute("aria-describedby")).toBe("stainingHold");
    });

    it("holds every mark once the case is with the pathologist, and says to return it", async () => {
      hasRole.mockReturnValue(true);
      await openAt("READY_PATHOLOGIST");

      expect(document.getElementById("markStained-6")).toBeDisabled();
      expect(document.getElementById("markUnsatisfactory-5")).toBeDisabled();
      expect(document.getElementById("stainingHold")).toHaveTextContent(
        messages["pathology.locked.slideWorkAfterBench"],
      );
    });

    // Carbon hides its batch bar from assistive technology while nothing is
    // selected, so nothing in it may take focus then.
    it("keeps the batch action out of the tab order until a slide is selected", async () => {
      await openAt("STAINING");

      const batch = document.getElementById("stainingBatchAction");
      expect(batch.closest("[aria-hidden='true']")).not.toBeNull();
      expect(batch).toHaveAttribute("tabindex", "-1");

      fireEvent.click(selectBox(STAINING, "A1.2"));

      expect(batch.closest("[aria-hidden='true']")).toBeNull();
      expect(batch).toHaveAttribute("tabindex", "0");
    });

    // The toolbar carries only the batch bar; idle, it is collapsed by the
    // stylesheet. jsdom has no layout, so only the class is checked here.
    it("marks the toolbar idle until a slide is selected, without taking the batch bar off the page", async () => {
      await openAt("STAINING");

      const toolbar = () =>
        document
          .getElementById("stainingBatchAction")
          .closest(".pathology-case-view__slide-toolbar");
      expect(toolbar()).toHaveClass("pathology-case-view__slide-toolbar--idle");

      fireEvent.click(selectBox(STAINING, "A1.2"));

      expect(toolbar()).not.toHaveClass(
        "pathology-case-view__slide-toolbar--idle",
      );
    });

    it("puts the table in a labelled region a keyboard can reach, to scroll it where the section is narrow", async () => {
      await openAt("STAINING");

      const region = screen.getByRole("region", {
        name: messages["pathology.stage.staining"],
      });
      expect(region.id).toBe("stainingRegion");
      expect(region).toHaveAttribute("tabindex", "0");
      expect(region.querySelector("table")).not.toBeNull();
    });

    it.each([
      ["READY_PATHOLOGIST", "pathology.locked.slideWorkAfterBench"],
      ["COMPLETED", "pathology.locked.caseCompleted"],
    ])(
      "offers no selection and no batch on a case at %s, and keeps each row's buttons held with the reason",
      async (status, reasonKey) => {
        hasRole.mockReturnValue(true);
        await openAt(status);

        [STAINING, COVERSLIPPING].forEach((id) => {
          expect(within(section(id)).queryByRole("checkbox")).toBeNull();
          expect(section(id).querySelector(".cds--batch-actions")).toBeNull();
        });
        expect(document.getElementById("stainingBatchAction")).toBeNull();
        expect(document.getElementById("markStained-6")).toBeDisabled();
        expect(document.getElementById("stainingHold")).toHaveTextContent(
          messages[reasonKey],
        );
      },
    );

    it("keeps the selection and the batch bar on the page, the batch held, while the form holds unsaved work", async () => {
      await openAt("STAINING");
      fireEvent.click(selectBox(STAINING, "A1.2"));

      const user = userEvent.setup();
      await user.click(document.getElementById("stainingStain2"));
      await user.click(
        within(slideRow("staining", "7")).getByRole("option", { name: "PAS" }),
      );

      expect(selectBox(STAINING, "A1.2")).toBeChecked();
      expect(document.getElementById("stainingBatchAction")).toBeDisabled();
      expect(document.getElementById("stainingHold")).toHaveTextContent(
        messages["pathology.locked.saveBeforeMarking"],
      );
    });

    it("names the selected slides in the confirmation and the toast in the order the case lists them", async () => {
      await openAt("STAINING", {
        slides: [
          savedSlide("7", "1", "2", { stainId: "31" }),
          savedSlide("5", "1", "1", { stainId: "31" }),
        ],
      });

      fireEvent.click(selectBox(STAINING, "A1.1"));
      fireEvent.click(selectBox(STAINING, "A2.1"));
      fireEvent.click(document.getElementById("stainingBatchAction"));

      expect(document.getElementById("stainingBatchConfirm")).toHaveTextContent(
        intl.formatMessage(
          { id: "pathology.label.confirmStainBatch" },
          { slides: "A2.1, A1.1" },
        ),
      );
      fireEvent.click(document.getElementById("stainingBatchConfirmButton"));
      expect(JSON.parse(lastJsonPost()[1]).slideIds).toEqual(["7", "5"]);
      await answerSlideWork({ slides: [] });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          message: intl.formatMessage(
            { id: "pathology.toast.slidesStained" },
            { slides: "A2.1, A1.1" },
          ),
        }),
      );
    });

    it("posts a stain picked on the staining row with the save, under a label that names the slide", async () => {
      await openAt("STAINING");

      const picker = screen.getByRole("combobox", {
        name: named("pathology.label.stainFor", "A2.1"),
      });
      expect(picker.id).toBe("stainingStain2");
      const user = userEvent.setup();
      await user.click(picker);
      await user.click(
        within(slideRow("staining", "7")).getByRole("option", { name: "H&E" }),
      );

      const body = await postedCase();
      expect(body.slides[2].stainId).toBe("31");
    });

    // A disabled field greys its helper text below a readable contrast, so a
    // frozen stain is text with the way to change it beside it, not a picker.
    it("shows the stain of a stained slide as text with how to change it on both rows, and a picker again once unsatisfactory", async () => {
      await openAt("STAINING", {
        slides: [
          savedSlide("5", "1", "1", { stainId: "31", stainStatus: "STAINED" }),
          savedSlide("6", "2", "1", {
            stainId: "32",
            stainStatus: "UNSATISFACTORY",
          }),
        ],
      });

      ["stainingStain0", "slideStain0"].forEach((id) => {
        const stain = document.getElementById(id);
        expect(stain.tagName).toBe("SPAN");
        expect(stain).toHaveTextContent("H&E");
        expect(document.getElementById(id + "Hint")).toHaveTextContent(
          messages["pathology.locked.stainFrozen"],
        );
      });
      expect(
        screen.queryByRole("combobox", {
          name: named("pathology.label.stainFor", "A1.1"),
        }),
      ).toBeNull();
      expect(
        within(
          document
            .getElementById("slideStain0")
            .closest(".pathology-case-view__row"),
        ).queryByRole("combobox", { name: /Stain/ }),
      ).toBeNull();
      ["stainingStain1", "slideStain1"].forEach((id) => {
        const picker = document.getElementById(id);
        expect(picker).toHaveAttribute("role", "combobox");
        expect(picker).toBeEnabled();
      });
    });

    it("warns which slides are still to stain while the case stands at staining", async () => {
      await openAt("STAINING");

      const banner = within(section(STAINING))
        .getByText(
          intl.formatMessage(
            { id: "pathology.banner.slidesToStain" },
            { count: 2 },
          ),
        )
        .closest(".cds--inline-notification");
      expect(banner).toHaveClass("cds--inline-notification--warning");
      expect(banner).toHaveTextContent(
        intl.formatMessage(
          { id: "pathology.banner.slidesToStainDetail" },
          { designations: "A1.2, A2.1" },
        ),
      );
    });

    it("names an unsatisfactory slide as holding the case only where the case stands at staining", async () => {
      const unsatisfactory = {
        slides: [
          savedSlide("5", "1", "1", {
            stainId: "31",
            stainStatus: "UNSATISFACTORY",
          }),
        ],
      };
      await openAt("STAINING", unsatisfactory);

      expect(
        within(section(STAINING)).getByText(
          intl.formatMessage(
            { id: "pathology.banner.unsatisfactorySlidesHere" },
            { designations: "A1.1" },
          ),
        ),
      ).toBeInTheDocument();
      expect(
        within(section(STAINING)).getByText(
          messages["pathology.banner.restainOrRecut"],
        ),
      ).toBeInTheDocument();
    });

    it("says an unsatisfactory slide holds a case at coverslipping too, since the coverslip gate asks for a stained slide", async () => {
      await openAt("COVERSLIPPING", {
        slides: [
          savedSlide("5", "1", "1", {
            stainId: "31",
            stainStatus: "UNSATISFACTORY",
          }),
        ],
      });

      expect(
        within(section(STAINING)).getByText(
          intl.formatMessage(
            { id: "pathology.banner.unsatisfactorySlidesHere" },
            { designations: "A1.1" },
          ),
        ),
      ).toBeInTheDocument();
      expect(
        within(section(COVERSLIPPING)).queryByText(
          intl.formatMessage(
            { id: "pathology.banner.unsatisfactorySlidesHere" },
            { designations: "A1.1" },
          ),
        ),
      ).toBeNull();
    });

    it("names an unsatisfactory slide without claiming it holds the case once the case is with the pathologist", async () => {
      hasRole.mockReturnValue(true);
      await openAt("READY_PATHOLOGIST", {
        slides: [
          savedSlide("5", "1", "1", {
            stainId: "31",
            stainStatus: "UNSATISFACTORY",
          }),
        ],
      });

      expect(
        within(section(STAINING)).getByText(
          intl.formatMessage(
            { id: "pathology.banner.unsatisfactorySlides" },
            { designations: "A1.1" },
          ),
        ),
      ).toBeInTheDocument();
    });

    it("lists a deactivated slide only on request, and offers no selection or mark on it", async () => {
      await openAt("STAINING", {
        slides: [
          savedSlide("5", "1", "1", { stainId: "31" }),
          savedSlide("6", "2", "1", { stainId: "32", active: false }),
        ],
      });

      expect(slideRow("staining", "6")).toBeNull();
      fireEvent.click(
        within(section(STAINING)).getByRole("switch", {
          name: messages["caseView.action.showDeactivated"],
        }),
      );

      const retired = within(slideRow("staining", "6"));
      expect(
        retired.getByText(messages["caseView.badge.deactivated"]),
      ).toBeInTheDocument();
      expect(retired.getByRole("checkbox")).toBeDisabled();
      expect(document.getElementById("markStained-6")).toBeNull();
      expect(document.getElementById("markUnsatisfactory-6")).toBeNull();
      expect(document.getElementById("stainingStain1")).toBeDisabled();
    });

    it("shows the slides read-only, with the not-tracked banner, where staining is switched off and a status is on record", async () => {
      await openAt(
        "COVERSLIPPING",
        {},
        { PATHOLOGY_STAGE_STAINING_ENABLED: "false" },
      );

      expect(
        within(section(STAINING)).getByText(
          messages["pathology.banner.stageDisabledRows"],
        ),
      ).toBeInTheDocument();
      expect(slideRow("staining", "5")).toHaveTextContent(
        messages["pathology.badge.stained"],
      );
      expect(within(section(STAINING)).queryByRole("checkbox")).toBeNull();
      expect(document.getElementById("markStained-6")).toBeNull();
      expect(summaryValue(messages["pathology.stage.staining"])).toBe(
        messages["caseView.badge.notApplicable"],
      );
    });

    it("badges the section and fills the summary from the slides", async () => {
      await openAt("STAINING");

      const stainedOf = intl.formatMessage(
        { id: "pathology.badge.stainedOf" },
        { stained: 1, total: 3 },
      );
      expect(within(section(STAINING)).getAllByText(stainedOf).length).toBe(1);
      expect(summaryValue(messages["pathology.stage.staining"])).toBe(
        stainedOf,
      );
    });

    it("shows no count and reads Not recorded on a case that left the bench with nothing recorded, and ticks the rail step", async () => {
      hasRole.mockReturnValue(true);
      await openAt("READY_PATHOLOGIST", {
        slides: [
          savedSlide("5", "1", "1", { stainId: "31" }),
          savedSlide("6", "2", "1", { stainId: "32" }),
        ],
        stainStamps: {},
      });

      expect(
        within(section(STAINING)).queryByText(
          intl.formatMessage(
            { id: "pathology.badge.stainedOf" },
            { stained: 0, total: 2 },
          ),
        ),
      ).toBeNull();
      expect(summaryValue(messages["pathology.stage.staining"])).toBe(
        messages["common.notRecorded"],
      );
      expect(summaryValue(messages["pathology.stage.coverslipping"])).toBe(
        messages["common.notRecorded"],
      );
      expect(
        rail().getByText(messages["pathology.stage.staining"]).closest("li"),
      ).toHaveClass("cds--progress-step--complete");
    });
  });

  describe("coverslipping", () => {
    const checked = (overrides = {}) => ({
      slides: [
        savedSlide("5", "1", "1", {
          stainId: "31",
          stainStatus: "STAINED",
          coverslipQc: "PASS",
        }),
        savedSlide("6", "2", "1", {
          stainId: "32",
          stainStatus: "STAINED",
          coverslipQc: "FAIL",
        }),
        savedSlide("7", "1", "2", { stainId: "31", stainStatus: "STAINED" }),
      ],
      coverslipQcStamps: { 5: { at: "16/11/2026 11:00", by: "Tech, Tina" } },
      ...overrides,
    });

    it("tags each slide's QC Passed, Failed or Awaiting, in words, with who checked it", async () => {
      await openAt("COVERSLIPPING", checked());

      expect(slideRow("coverslipping", "5")).toHaveTextContent(
        messages["pathology.badge.qcPassed"],
      );
      expect(slideRow("coverslipping", "5")).toHaveTextContent("Tech, Tina");
      expect(slideRow("coverslipping", "6")).toHaveTextContent(
        messages["common.failed"],
      );
      expect(
        tagIn(
          slideRow("coverslipping", "7"),
          messages["pathology.badge.qcAwaiting"],
        ).closest(".cds--tag"),
      ).toHaveClass("cds--tag--purple");
      expect(slideRow("coverslipping", "7")).toHaveTextContent("H&E");
    });

    it("passes one slide's coverslip from its row, named by its words then the slide, in a success toast", async () => {
      await openAt("COVERSLIPPING", checked());

      const pass = document.getElementById("qcPass-7");
      expect(pass.getAttribute("aria-label").startsWith(pass.textContent)).toBe(
        true,
      );
      fireEvent.click(buttonNamed("pathology.action.qcPassOf", "A2.1"));

      const [url, body] = lastJsonPost();
      expect(url).toBe(CASE_URL + "/slides/coverslip-qc");
      expect(JSON.parse(body)).toEqual({ slideIds: ["7"], result: "PASS" });
      await answerSlideWork({ slides: [] });
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "success",
          message: intl.formatMessage(
            { id: "pathology.toast.qcPassed" },
            { slides: "A2.1" },
          ),
        }),
      );
    });

    it("fails one slide's coverslip from its row and tells it as information", async () => {
      await openAt("COVERSLIPPING", checked());

      const fail = document.getElementById("qcFail-5");
      expect(fail.getAttribute("aria-label").startsWith(fail.textContent)).toBe(
        true,
      );
      fireEvent.click(fail);
      expect(JSON.parse(lastJsonPost()[1])).toEqual({
        slideIds: ["5"],
        result: "FAIL",
      });
      await answerSlideWork({ slides: [] });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "info",
          message: intl.formatMessage(
            { id: "pathology.toast.qcFailed" },
            { slides: "A1.1" },
          ),
        }),
      );
    });

    it("holds Pass and Fail on an unstained slide while staining is tracked", async () => {
      await openAt("COVERSLIPPING", {
        slides: [savedSlide("7", "1", "2", { stainId: "31" })],
      });

      const pass = document.getElementById("qcPass-7");
      expect(pass).toBeDisabled();
      expect(pass).toHaveAttribute(
        "title",
        messages["pathology.locked.qcBeforeStain"],
      );
      expect(describedBy(pass)).toBe(
        messages["pathology.locked.qcBeforeStain"],
      );
      expect(document.getElementById("qcFail-7")).toBeDisabled();
    });

    it("offers Pass on an unstained slide, and shows no stain status column, where the laboratory does not track staining", async () => {
      await openAt(
        "COVERSLIPPING",
        { slides: [savedSlide("7", "1", "2", { stainId: "31" })] },
        { PATHOLOGY_STAGE_STAINING_ENABLED: "false" },
      );

      expect(document.getElementById("qcPass-7")).toBeEnabled();
      expect(
        within(section(COVERSLIPPING)).queryByText(
          messages["pathology.label.stainStatus"],
        ),
      ).toBeNull();
    });

    it("shows a stain status column where the laboratory tracks staining", async () => {
      await openAt("COVERSLIPPING", checked());

      expect(
        within(section(COVERSLIPPING)).getByText(
          messages["pathology.label.stainStatus"],
        ),
      ).toBeInTheDocument();
    });

    it("names every selected slide before a batch is passed, and posts their ids on Confirm", async () => {
      await openAt("COVERSLIPPING", checked());

      fireEvent.click(selectBox(COVERSLIPPING, "A1.2"));
      fireEvent.click(selectBox(COVERSLIPPING, "A2.1"));
      fireEvent.click(document.getElementById("coverslippingBatchAction"));

      expect(
        document.getElementById("coverslippingBatchConfirm"),
      ).toHaveTextContent(
        intl.formatMessage(
          { id: "pathology.label.confirmQcBatch" },
          { slides: "A1.2, A2.1" },
        ),
      );
      fireEvent.click(
        document.getElementById("coverslippingBatchConfirmButton"),
      );

      expect(JSON.parse(lastJsonPost()[1])).toEqual({
        slideIds: ["6", "7"],
        result: "PASS",
      });
    });

    it("warns which slides await QC while the case stands at coverslipping, and names a failed one as holding the case here", async () => {
      await openAt("COVERSLIPPING", checked());

      const banner = within(section(COVERSLIPPING))
        .getByText(
          intl.formatMessage(
            { id: "pathology.banner.slidesToQc" },
            { count: 2 },
          ),
        )
        .closest(".cds--inline-notification");
      expect(banner).toHaveClass("cds--inline-notification--warning");
      expect(banner).toHaveTextContent(
        intl.formatMessage(
          { id: "pathology.banner.slidesToQcDetail" },
          { designations: "A1.2, A2.1" },
        ),
      );
      expect(
        within(section(COVERSLIPPING)).getByText(
          intl.formatMessage(
            { id: "pathology.banner.failedQcSlidesHere" },
            { designations: "A1.2" },
          ),
        ),
      ).toBeInTheDocument();
      expect(
        within(section(COVERSLIPPING)).getByText(
          messages["pathology.banner.recoverslipOrRecut"],
        ),
      ).toBeInTheDocument();
    });

    it("records the coverslipping batch while the server says it can still be recorded, and posts it with the save", async () => {
      await openAt(
        "COVERSLIPPING",
        checked({
          coverslipRunReferenceEditable: true,
          stageEvents: [
            {
              id: 1,
              stage: "COVERSLIPPING",
              direction: "FORWARD",
              enteredAt: "16/11/2026 10:00",
              enteredBy: "Tech, Tina",
              completedAt: null,
            },
          ],
        }),
      );

      const field = screen.getByLabelText(
        messages["pathology.label.coverslipBatch"],
      );
      expect(describedBy(field)).toBe(
        messages["pathology.label.coverslipBatchOnce"],
      );
      fireEvent.change(field, { target: { value: "CS-2026-1116-01" } });

      const body = await postedCase();
      expect(body.coverslipRunReference).toBe("CS-2026-1116-01");
    });

    it("shows a batch already recorded read-only and never posts it", async () => {
      await openAt(
        "COVERSLIPPING",
        checked({
          coverslipRunReference: "CS-1",
          coverslipRunReferenceEditable: false,
          stageEvents: [
            {
              id: 1,
              stage: "COVERSLIPPING",
              direction: "FORWARD",
              completedAt: null,
            },
          ],
        }),
      );

      const field = screen.getByLabelText(
        messages["pathology.label.coverslipBatch"],
      );
      expect(field).toHaveValue("CS-1");
      expect(field).toHaveAttribute("readonly");
      const body = await postedCase();
      expect(body).not.toHaveProperty("coverslipRunReference");
    });

    // A batch is written once per entry, so after a return and a new entry
    // the field is empty again and the earlier batch is read here.
    it("lists each coverslipping entry with its batch under the field, after a return and a new entry", async () => {
      await openAt(
        "COVERSLIPPING",
        checked({
          coverslipRunReferenceEditable: true,
          stageEvents: [
            {
              id: 1,
              stage: "COVERSLIPPING",
              direction: "FORWARD",
              enteredAt: "16/11/2026 10:00",
              enteredBy: "Tech, Tina",
              completedAt: "16/11/2026 11:00",
              completedBy: "Tech, Tina",
              runReference: "CS-1",
            },
            {
              id: 2,
              stage: "STAINING",
              direction: "RETURN",
              enteredAt: "16/11/2026 11:00",
              enteredBy: "Tech, Tina",
              reason: "Bubbles under the coverslip",
              runReference: "NOT-A-BATCH",
            },
            {
              id: 3,
              stage: "COVERSLIPPING",
              direction: "FORWARD",
              enteredAt: "16/11/2026 12:00",
              enteredBy: "Tech, Tina",
              completedAt: null,
              runReference: "CS-2",
            },
          ],
        }),
      );

      const list = within(section(COVERSLIPPING)).getByRole("region", {
        name: messages["pathology.label.coverslipBatches"],
      });
      const rows = list.querySelectorAll(
        ".cds--structured-list-tbody .cds--structured-list-row",
      );
      expect(rows).toHaveLength(2);
      expect(rows[0]).toHaveTextContent("CS-1");
      expect(rows[0]).toHaveTextContent("16/11/2026 11:00");
      expect(rows[1]).toHaveTextContent("CS-2");
      expect(list).not.toHaveTextContent("NOT-A-BATCH");
      const header = list.querySelector(
        ".cds--structured-list-thead .cds--structured-list-row",
      );
      expect(header).toHaveTextContent(
        messages["pathology.label.coverslipBatch"],
      );
      expect(header).not.toHaveTextContent(
        messages["pathology.label.runReference"],
      );
    });

    it("lists no coverslipping entries on a case that has none", async () => {
      await openAt("COVERSLIPPING", checked({ stageEvents: [] }));

      expect(
        within(section(COVERSLIPPING)).queryByRole("region", {
          name: messages["pathology.label.coverslipBatches"],
        }),
      ).toBeNull();
    });

    it("holds the batch field back on a case that reached coverslipping before entries were kept, and says how to record one", async () => {
      await openAt("COVERSLIPPING", checked({ stageEvents: [] }));

      const field = screen.getByLabelText(
        messages["pathology.label.coverslipBatch"],
      );
      expect(field).toBeDisabled();
      expect(describedBy(field)).toBe(
        messages["pathology.locked.noCoverslipStageEvent"],
      );
    });

    it("badges the section and fills the summary with how many passed", async () => {
      await openAt("COVERSLIPPING", checked());

      const passedOf = intl.formatMessage(
        { id: "pathology.badge.qcPassedOf" },
        { passed: 1, total: 3 },
      );
      expect(
        within(section(COVERSLIPPING)).getByText(passedOf),
      ).toBeInTheDocument();
      expect(summaryValue(messages["pathology.stage.coverslipping"])).toBe(
        passedOf,
      );
    });
  });
});

// FR-10: bench requests are raised and changed one at a time through their
// own endpoints, and the case is read again after each, as a slide mark is.
// The Review section is open to the pathologist, and in bench mode (fields
// read-only, status actions live) to the bench once the case holds a request.
describe("Review section, bench requests", () => {
  const REQUESTS_URL = CASE_URL + "/requests";
  const REVIEW = "pathology-section-review";

  const servedRequest = (overrides) => ({
    kind: null,
    targetBlockId: null,
    targetSlideId: null,
    targetName: null,
    stainId: null,
    stainName: null,
    priority: null,
    cancelReason: null,
    resultBlockId: null,
    resultSlideId: null,
    resultName: null,
    raisedAt: null,
    raisedBy: null,
    ...overrides,
  });

  const openSlideRequest = servedRequest({
    id: 11,
    kind: "SLIDE",
    targetBlockId: 1,
    targetName: "A1",
    priority: "NORMAL",
    instruction: "Two deeper levels",
    status: "OPENED",
    raisedAt: "17/11/2026 09:30",
    raisedBy: "Paula Path",
  });

  const requestOnFile = servedRequest({
    id: 14,
    instruction: "Recut",
    status: "OPENED",
  });

  const withRequests = (status, requests, overrides = {}) =>
    caseAtStage(status, {
      blocks: [savedBlock(1, "A1", { cassetteState: "BLOCK" })],
      requests,
      ...overrides,
    });

  const loaded = () => waitFor(() => expect(stageReadout()).not.toBeNull());

  const reviewHeader = () =>
    document.querySelector("#" + REVIEW + " button.cds--accordion__heading");

  const lastJsonPost = () => postToOpenElisServerJsonResponse.mock.calls.at(-1);

  const answer = async (response) => {
    const callback = lastJsonPost()[2];
    await act(async () => {
      callback(response);
    });
  };

  // Holds every read of the case, so a test can act in the window between a
  // change's answer and the read that follows it.
  const holdCaseReads = () => {
    const held = [];
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        held.push(callback);
        return;
      }
      if (url.startsWith("/rest/paginatedDisplayList/")) {
        return callback({
          displayItems: [],
          paging: { totalPages: 1, currentPage: 1 },
        });
      }
      return callback([]);
    });
    return held;
  };

  const byId = (id) => document.getElementById(id);
  const instruction = () => byId("requestInstruction");
  const raiseButton = () => byId("raiseRequest");

  // Opening the row puts focus on its kind, once the row is on the page.
  const typeBlockRequest = async (text = "One more block from the margin") => {
    fireEvent.click(byId("newRequest"));
    await waitFor(() => expect(byId("requestKind-SLIDE")).toHaveFocus());
    fireEvent.click(
      screen.getByRole("radio", {
        name: messages["pathology.requestKind.block"],
      }),
    );
    fireEvent.change(instruction(), { target: { value: text } });
  };

  it("reads the requests from the case only, fetching no request list of its own", async () => {
    servedCase = withRequests("READY_PATHOLOGIST", [requestOnFile]);
    renderCaseView();
    await loaded();

    const urls = getFromOpenElisServer.mock.calls.map(([url]) => url);
    expect(urls).not.toContain("/rest/displayList/PATHOLOGIST_REQUESTS");
    expect(urls).not.toContain("/rest/displayList/PATHOLOGY_REQUEST_STATUS");
  });

  it("keeps the review locked at a bench stage while the case holds no request", async () => {
    servedCase = withRequests("MICROTOMY", []);
    renderCaseView();
    await loaded();

    expect(reviewHeader()).toBeDisabled();
  });

  it("opens the review to the bench at a bench stage once the case holds a request, with Complete live and no New request", async () => {
    servedCase = withRequests("MICROTOMY", [openSlideRequest]);
    renderCaseView();
    await loaded();

    expect(reviewHeader()).toBeEnabled();
    expect(byId("assignedPathologist")).toBeDisabled();
    expect(byId("completeRequest-11")).toBeEnabled();
    expect(byId("newRequest")).toBeNull();
    expect(
      within(section(REVIEW)).getByText(
        intl.formatMessage(
          { id: "pathology.badge.openRequestCount" },
          { count: 1 },
        ),
      ),
    ).toBeInTheDocument();
  });

  it("offers the pathologist New request and every action while the case is with them", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withRequests("READY_PATHOLOGIST", [openSlideRequest]);
    renderCaseView();
    await loaded();

    expect(byId("newRequest")).toBeEnabled();
    expect(byId("completeRequest-11")).toBeEnabled();
    expect(byId("cancelRequest-11")).toBeEnabled();
    expect(byId("assignedPathologist")).toBeEnabled();
  });

  // A signed-out case takes no request action, but the review's own field
  // follows the reading (S8, S9): read-only for everyone once released, and
  // complete, still revisable, for the pathologist on a case never released.
  it.each([
    ["the pathologist on a released case", true, false, "toBeDisabled"],
    ["anyone else", false, false, "toBeDisabled"],
    ["the pathologist on a case never released", true, true, "toBeEnabled"],
  ])(
    "shows a signed-out case's requests with no action on them, and leaves the pathologist field editable only on a case never released, for %s",
    async (_label, pathologist, findingsOpen, fieldState) => {
      hasRole.mockReturnValue(pathologist);
      servedCase = {
        ...withRequests("COMPLETED", [openSlideRequest]),
        findingsOpen,
      };
      renderCaseView();
      await loaded();

      expect(byId("assignedPathologist"))[fieldState]();
      expect(
        within(section(REVIEW)).getByText("Two deeper levels"),
      ).toBeInTheDocument();
      expect(byId("newRequest")).toBeNull();
      expect(byId("completeRequest-11")).toBeNull();
      expect(byId("cancelRequest-11")).toBeNull();
      expect(
        within(section(REVIEW)).queryByRole("columnheader", {
          name: messages["common.actions"],
        }),
      ).not.toBeInTheDocument();
    },
  );

  it("shows a technician with the case at the pathologist an empty review with no action", async () => {
    servedCase = withRequests("READY_PATHOLOGIST", []);
    renderCaseView();
    await loaded();

    expect(
      within(section(REVIEW)).getByText(messages["pathology.empty.noRequests"]),
    ).toBeInTheDocument();
    expect(byId("newRequest")).toBeNull();
  });

  it("raises a request through its own endpoint, says so, reads the case back and puts focus on New request", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withRequests("READY_PATHOLOGIST", []);
    renderCaseView();
    await loaded();
    const fetchesBefore = caseFetchCount();

    await typeBlockRequest("  One more block from the margin ");
    fireEvent.click(raiseButton());

    const [url, body] = lastJsonPost();
    expect(url).toBe(REQUESTS_URL);
    expect(JSON.parse(body)).toEqual({
      kind: "BLOCK",
      targetBlockId: null,
      targetSlideId: null,
      stainId: null,
      priority: "NORMAL",
      instruction: "One more block from the margin",
    });

    servedCase = withRequests("READY_PATHOLOGIST", [
      servedRequest({
        id: 20,
        kind: "BLOCK",
        priority: "NORMAL",
        instruction: "One more block from the margin",
        status: "OPENED",
      }),
    ]);
    await answer({ id: 20, status: "OPENED" });

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: messages["pathology.toast.requestRaised"],
      }),
    );
    await waitFor(() => expect(instruction()).toBeNull());
    await waitFor(() => expect(byId("newRequest")).toHaveFocus());
  });

  it("completes a request through its status endpoint, naming the status the page showed", async () => {
    servedCase = withRequests("MICROTOMY", [requestOnFile]);
    renderCaseView();
    await loaded();

    fireEvent.click(byId("completeRequest-14"));

    const [url, body] = lastJsonPost();
    expect(url).toBe(REQUESTS_URL + "/14/status");
    expect(JSON.parse(body)).toEqual({
      from: "OPENED",
      status: "COMPLETED",
      cancelReason: null,
      resultBlockId: null,
      resultSlideId: null,
    });

    await answer({ id: 14, status: "COMPLETED" });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: messages["pathology.toast.requestCompleted"],
      }),
    );
  });

  it("says a request changed elsewhere in its own words, and reads the case again", async () => {
    servedCase = withRequests("MICROTOMY", [requestOnFile]);
    renderCaseView();
    await loaded();
    const fetchesBefore = caseFetchCount();

    fireEvent.click(byId("completeRequest-14"));
    await answer({ status: 409, conflict: "request" });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["pathology.error.requestConflict"],
      }),
    );
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
  });

  it("tells a refusal the server names in the reader's language, keeps the request as typed, and puts focus back on Raise request", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withRequests("READY_PATHOLOGIST", []);
    renderCaseView();
    await loaded();

    await typeBlockRequest();
    raiseButton().focus();
    fireEvent.click(raiseButton());
    await answer({
      status: 400,
      messageKey: "pathology.error.requestInstructionTooLong",
    });

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["pathology.error.requestInstructionTooLong"],
      }),
    );
    expect(instruction()).toHaveValue("One more block from the margin");
    await waitFor(() => expect(raiseButton()).toHaveFocus());
  });

  it("holds every request action over unsaved work, saying to save or discard first", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withRequests("READY_PATHOLOGIST", [openSlideRequest]);
    renderCaseView();
    await loaded();

    fireEvent.change(
      screen.getByLabelText(messages["pathology.label.microscopyExam"]),
      { target: { value: "Typed and not saved" } },
    );

    expect(byId("completeRequest-11")).toBeDisabled();
    expect(byId("completeRequest-11")).toHaveAttribute(
      "title",
      messages["pathology.locked.saveBeforeRequest"],
    );
  });

  // An action that re-reads the case keeps its lock until the read lands,
  // and lets go when the read fails. Held is not read-only,
  // so the new request and what was typed stay on the page.
  it("holds Raise request until the case is read again, posts nothing for a second press, and keeps what was typed and focus through a failed read", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withRequests("READY_PATHOLOGIST", []);
    renderCaseView();
    await loaded();
    const heldReads = holdCaseReads();

    await typeBlockRequest();
    raiseButton().focus();
    fireEvent.click(raiseButton());
    await answer({
      status: 400,
      messageKey: "pathology.error.requestInstructionTooLong",
    });

    expect(heldReads).toHaveLength(1);
    expect(raiseButton()).toBeDisabled();
    expect(raiseButton()).toHaveAttribute(
      "title",
      messages["pathology.locked.requestInFlight"],
    );
    fireEvent.click(raiseButton());
    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    expect(instruction()).toBeDisabled();
    expect(instruction()).toHaveValue("One more block from the margin");

    await act(async () => {
      heldReads[0](undefined);
    });

    expect(raiseButton()).toBeEnabled();
    expect(instruction()).toBeEnabled();
    expect(instruction()).toHaveValue("One more block from the margin");
    await waitFor(() => expect(raiseButton()).toHaveFocus());
  });

  // FR-10.2 and FR-10.12: a block or slide row in Microtomy starts a request
  // about itself, opening the review where it is collapsed.
  describe("starting a request from a Microtomy row", () => {
    const withSlide = (status, requests = []) =>
      withRequests(status, requests, {
        slides: [savedSlide("5", "1", "1")],
      });

    const requestStain = (name) =>
      screen.queryByRole("button", {
        name: intl.formatMessage(
          { id: "pathology.action.requestStainOf" },
          { name },
        ),
      });

    const requestSlide = (name) =>
      screen.queryByRole("button", {
        name: intl.formatMessage(
          { id: "pathology.action.requestSlideOf" },
          { name },
        ),
      });

    const kindRadio = (key) =>
      screen.getByRole("radio", { name: messages[key] });

    const collapseReview = () => {
      if (reviewHeader().getAttribute("aria-expanded") === "true") {
        fireEvent.click(reviewHeader());
      }
      expect(reviewHeader()).toHaveAttribute("aria-expanded", "false");
    };

    it("opens a collapsed review on Request stain from a slide row, with the kind and the slide set and focus on the instruction", async () => {
      hasRole.mockReturnValue(true);
      servedCase = withSlide("READY_PATHOLOGIST");
      renderCaseView();
      await loaded();
      collapseReview();

      const button = requestStain("A1.1");
      expect(button).toHaveTextContent(
        messages["pathology.action.requestStain"],
      );
      fireEvent.click(button);

      expect(reviewHeader()).toHaveAttribute("aria-expanded", "true");
      await waitFor(() =>
        expect(kindRadio("pathology.requestKind.stain")).toBeChecked(),
      );
      expect(byId("requestTarget")).toHaveValue("A1.1");
      await waitFor(() => expect(instruction()).toHaveFocus());
      expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
    });

    it("opens a collapsed review on Request slide from a block header, with the kind and the block set and focus on the instruction", async () => {
      hasRole.mockReturnValue(true);
      servedCase = withSlide("UNDER_REVIEW");
      renderCaseView();
      await loaded();
      collapseReview();

      const button = requestSlide("A1");
      expect(button).toHaveTextContent(
        messages["pathology.action.requestSlide"],
      );
      fireEvent.click(button);

      expect(reviewHeader()).toHaveAttribute("aria-expanded", "true");
      await waitFor(() =>
        expect(kindRadio("pathology.requestKind.slide")).toBeChecked(),
      );
      expect(byId("requestTarget")).toHaveValue("A1");
      await waitFor(() => expect(instruction()).toHaveFocus());
    });

    // An open review is left open: a second click on its header would close
    // it over the request being started.
    it("leaves an open review open and sets the request again on the next press", async () => {
      hasRole.mockReturnValue(true);
      servedCase = withSlide("READY_PATHOLOGIST");
      renderCaseView();
      await loaded();
      if (reviewHeader().getAttribute("aria-expanded") === "false") {
        fireEvent.click(reviewHeader());
      }

      fireEvent.click(requestStain("A1.1"));
      expect(reviewHeader()).toHaveAttribute("aria-expanded", "true");
      await waitFor(() => expect(instruction()).toHaveFocus());
      fireEvent.click(requestSlide("A1"));

      expect(reviewHeader()).toHaveAttribute("aria-expanded", "true");
      await waitFor(() =>
        expect(kindRadio("pathology.requestKind.slide")).toBeChecked(),
      );
      expect(byId("requestTarget")).toHaveValue("A1");
    });

    it.each([
      ["at a bench stage", "MICROTOMY", true, [openSlideRequest]],
      ["to anyone but the pathologist", "READY_PATHOLOGIST", false, []],
      [
        "in bench mode with the pathologist",
        "READY_PATHOLOGIST",
        false,
        [openSlideRequest],
      ],
      ["once signed out", "COMPLETED", true, [openSlideRequest]],
    ])(
      "offers neither where the review is not open for a new request: %s",
      async (_label, status, pathologist, requests) => {
        hasRole.mockReturnValue(pathologist);
        servedCase = withSlide(status, requests);
        renderCaseView();
        await loaded();

        expect(slidesToggle("A1")).toBeInTheDocument();
        expect(requestStain("A1.1")).toBeNull();
        expect(requestSlide("A1")).toBeNull();
      },
    );
  });
});

describe("the reading: Review, Findings and the save", () => {
  const REVIEW = "pathology-section-review";
  const FINDINGS = "pathology-section-findings";
  const GROSSING = "pathology-section-grossing";
  const REVIEW_ON = Object.freeze({ readingStage: "UNDER_REVIEW" });
  const EXPECTED_SECTION_IDS = [
    "pathology-section-case-info",
    GROSSING,
    REVIEW,
    FINDINGS,
  ];

  const slideRow = (id, designation, overrides = {}) => ({
    id,
    designation,
    barcode: "ACC9.A1." + designation,
    blockId: 1,
    active: true,
    stainId: "31",
    stainStatus: null,
    coverslipQc: null,
    ...overrides,
  });
  const readCase = (status, overrides = {}) =>
    caseAtStage(status, {
      blocks: [{ id: 1, designation: "A1", barcode: "ACC9.A1", active: true }],
      stainNames: { 31: "H&E", 32: "PAS" },
      ...overrides,
    });

  it("exactly one macroscopic field exists in every row S1 to S9: Grossing's on the bench, none in the queue (text only), Findings' from the reading on", async () => {
    const rows = [
      ["S1", "GROSSING", true, REVIEW_ON, GROSSING],
      ["S2", "GROSSING", true, {}, GROSSING],
      ["S3", "READY_PATHOLOGIST", true, { ...REVIEW_ON, findingsOpen: false }],
      ["S4", "READY_PATHOLOGIST", false, { ...REVIEW_ON, findingsOpen: false }],
      ["S5", "READY_PATHOLOGIST", true, {}, FINDINGS],
      ["S6", "UNDER_REVIEW", true, REVIEW_ON, FINDINGS],
      ["S7", "UNDER_REVIEW", false, REVIEW_ON, FINDINGS],
      [
        "S8",
        "COMPLETED",
        true,
        { ...REVIEW_ON, findingsOpen: false },
        FINDINGS,
      ],
      ["S9", "COMPLETED", true, { ...REVIEW_ON, findingsOpen: true }, FINDINGS],
    ];
    for (const [row, status, pathologist, fields, holder] of rows) {
      hasRole.mockReturnValue(pathologist);
      servedCase = caseAtStage(status, {
        grossExam: "Skin ellipse",
        ...fields,
      });
      const { unmount } = renderCaseView();
      await waitFor(() => expect(stageReadout()).not.toBeNull());

      // Each field by the section that holds it, so a second one says where.
      const holders = Array.from(
        document.querySelectorAll("textarea#grossExam"),
      ).map((field) =>
        EXPECTED_SECTION_IDS.find((id) => section(id).contains(field)),
      );
      expect([row, holders]).toEqual([row, holder ? [holder] : []]);
      if (!holder) {
        expect(
          within(section(GROSSING)).getByTestId("grossing-gross-exam-text"),
        ).toHaveTextContent("Skin ellipse");
      }
      unmount();
    }
  });

  it("the pathologist is found by typing part of a name, and the header shows the new name at once", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW");
    const base = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      url === "/rest/users/Pathologist"
        ? callback([
            { id: "8", value: "Paula Path" },
            { id: "12", value: "Robert Read" },
          ])
        : base(url, callback),
    );
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const input = document.getElementById("assignedPathologist");
    expect(input.tagName).toBe("INPUT");
    fireEvent.focus(input);
    fireEvent.change(input, { target: { value: "ober" } });
    fireEvent.click(await screen.findByText("Robert Read"));

    const band = document.querySelector(".patient-header2");
    expect(
      within(band).getByText(
        intl.formatMessage(
          { id: "caseView.label.assignedStaff" },
          { role: messages["assigned.pathologist.label"], name: "Robert Read" },
        ),
      ),
    ).toBeInTheDocument();
    expect((await postedCase()).assignedPathologistId).toBe("12");
  });

  it("Slides received lists each slide in use with its stain and checks, tags the label check as Microtomy does with no tag for a slide without a block, leaves out a retired slide, and says so when there is none", async () => {
    hasRole.mockReturnValue(true);
    servedCase = readCase("UNDER_REVIEW", {
      slides: [
        slideRow(5, "1", { stainStatus: "STAINED", coverslipQc: "PASS" }),
        slideRow(6, "2", { active: false }),
        slideRow(7, "3", { stainId: "32" }),
        slideRow(8, "9", { blockId: null }),
      ],
      labelVerifications: { 5: { verifiedAt: "x", verifiedBy: "y" } },
    });
    const { unmount } = renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const review = within(section(REVIEW));
    expect(
      review.getByText(
        intl.formatMessage(
          { id: "pathology.label.slidesReceived" },
          { count: 3 },
        ),
      ),
    ).toHaveClass("pathology-case-view__heading");
    const rows = within(review.getByTestId("review-slides-received"))
      .getAllByRole("row")
      .slice(1);
    expect(rows).toHaveLength(3);
    expect(rows[0]).toHaveTextContent("A1.1");
    expect(rows[0]).toHaveTextContent("H&E");
    expect(rows[0]).toHaveTextContent(messages["pathology.badge.verified"]);
    expect(rows[0]).toHaveTextContent(
      intl.formatMessage(
        { id: "pathology.badge.verifiedBy" },
        { name: "y", date: "x" },
      ),
    );
    expect(rows[0]).toHaveTextContent(messages["pathology.badge.stained"]);
    expect(rows[0]).toHaveTextContent(
      intl.formatMessage(
        { id: "pathology.badge.coverslipQcResult" },
        { result: messages["pathology.badge.qcPassed"] },
      ),
    );
    expect(rows[1]).toHaveTextContent("A1.3");
    expect(rows[1]).toHaveTextContent("PAS");
    expect(rows[1]).toHaveTextContent(messages["pathology.badge.unverified"]);
    expect(rows[1]).not.toHaveTextContent(messages["pathology.badge.stained"]);
    expect(rows[2]).toHaveTextContent("9");
    expect(rows[2]).not.toHaveTextContent(
      messages["pathology.badge.unverified"],
    );
    expect(rows[2]).not.toHaveTextContent(messages["pathology.badge.verified"]);
    expect(section(REVIEW)).not.toHaveTextContent("A1.2");
    unmount();

    servedCase = readCase("UNDER_REVIEW", {
      slides: [slideRow(6, "2", { active: false })],
    });
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());
    expect(
      within(section(REVIEW)).getByText(
        messages["pathology.empty.noSlidesReceived"],
      ),
    ).toBeInTheDocument();
    expect(screen.queryByTestId("review-slides-received")).toBeNull();
  });

  it("the never-checked note names the slides and says where to check them, in the queue and under review, and is absent on the bench and when every label was checked", async () => {
    const note = intl.formatMessage(
      { id: "pathology.banner.labelsNeverChecked" },
      { designations: "A1.1, A1.3" },
    );
    const legacy = {
      slides: [slideRow(5, "1"), slideRow(7, "3"), slideRow(8, "4")],
      labelVerifications: { 8: { verifiedAt: "x", verifiedBy: "y" } },
    };
    const cases = [
      ["READY_PATHOLOGIST", { ...REVIEW_ON, ...legacy }, true],
      ["UNDER_REVIEW", { ...REVIEW_ON, ...legacy }, true],
      [
        "COVERSLIPPING",
        {
          ...REVIEW_ON,
          ...legacy,
          requests: [{ id: "1", instruction: "Deeper", status: "OPENED" }],
        },
      ],
      [
        "UNDER_REVIEW",
        {
          ...legacy,
          labelVerifications: { 5: {}, 7: {}, 8: {} },
        },
      ],
    ];
    hasRole.mockReturnValue(true);
    for (const [status, fields, shown] of cases) {
      servedCase = readCase(status, fields);
      const { unmount } = renderCaseView();
      await waitFor(() => expect(stageReadout()).not.toBeNull());
      const banner = screen.queryByTestId("review-labels-never-checked");
      if (shown) {
        expect(banner).toHaveTextContent(note);
      } else {
        expect([status, banner]).toEqual([status, null]);
      }
      unmount();
    }
  });

  it("the two descriptions ask for their own phrase contexts; the text macro config lists the two pathology contexts", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", REVIEW_ON);
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const findings = section(FINDINGS);
    // The phrase list is asked for when a description takes focus.
    act(() => findings.querySelector("textarea#grossExam").focus());
    act(() => findings.querySelector("textarea#microscopyExam").focus());

    await waitFor(() =>
      expect(getTextMacros).toHaveBeenCalledWith(
        "PATHOLOGY_GROSS_DESCRIPTION",
        expect.anything(),
      ),
    );
    expect(getTextMacros).toHaveBeenCalledWith(
      "PATHOLOGY_MICROSCOPIC_DESCRIPTION",
      expect.anything(),
    );
    expect(TEXT_MACRO_CONTEXTS).toEqual(
      expect.arrayContaining([
        "PATHOLOGY_GROSS_DESCRIPTION",
        "PATHOLOGY_MICROSCOPIC_DESCRIPTION",
      ]),
    );
  });

  it("review notes typed are sent with the save", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", REVIEW_ON);
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    const notes = screen.getByLabelText(
      messages["pathology.label.reviewNotes"],
    );
    expect(notes).toHaveAttribute("id", "reviewNotes");
    expect(
      screen.getByText(messages["pathology.label.reviewNotesHelp"]),
    ).toBeInTheDocument();
    fireEvent.change(notes, { target: { value: "Ask about the margin" } });

    expect((await postedCase()).reviewNotes).toBe("Ask about the margin");
  });

  it("a refused save keeps what was typed and the form dirty, and shows each new refusal's sentence", async () => {
    hasRole.mockReturnValue(true);
    servedCase = caseAtStage("UNDER_REVIEW", REVIEW_ON);
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());
    const notes = () =>
      screen.getByLabelText(messages["pathology.label.reviewNotes"]);
    fireEvent.change(notes(), { target: { value: "Typed before the save" } });
    const fetchesBefore = caseFetchCount();

    const refusals = [
      ["pathology.error.findingsLocked", {}],
      ["pathology.error.conclusionTooLong", {}],
      ["pathology.error.conclusionNotInUse", { name: "Old diagnosis" }],
      ["pathology.error.techniqueNotInUse", { name: "Old technique" }],
      ["pathology.error.releaseWithoutDescriptions", {}],
    ];
    for (const [messageKey, messageArgs] of refusals) {
      await postedCase();
      const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
      await act(async () => {
        await callback({
          status: 400,
          json: async () => ({ messageKey, messageArgs }),
        });
      });

      expect(addNotification).toHaveBeenLastCalledWith(
        expect.objectContaining({
          kind: "error",
          message: intl.formatMessage({ id: messageKey }, messageArgs),
        }),
      );
      expect(notes()).toHaveValue("Typed before the save");
      expect(
        screen.getByText(messages["caseView.label.unsavedChanges"]),
      ).toBeInTheDocument();
    }
    expect(caseFetchCount()).toBe(fetchesBefore);
  });

  it("the summary's Conclusion row shows the first coded conclusion's name", async () => {
    servedCase = caseAtStage("UNDER_REVIEW", {
      conclusions: [
        { id: "3", value: "Adenocarcinoma", code: "8140/3" },
        { id: "4", value: "Inflammation", code: "" },
      ],
      conclusionText: "Narrative",
    });
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());

    expect(summaryValue(messages["pathology.label.conclusion"])).toBe(
      "Adenocarcinoma",
    );
  });
});

// Sign-out and reopen from the action bar, and the report senders (D7, D11
// to D15, D20; tables B and P). The new tab is a stand-in for the browser's,
// opened by the real reportTab helper.
describe("sign-out, reopen and the reports from the case view", () => {
  const SIGNED_OUT_FINAL = Object.freeze({
    id: "41",
    version: 3,
    type: "FINAL",
    state: "CURRENT",
    generatedAt: "26/11/2026 10:00",
    generatedBy: "Paula Path",
    fileType: "data:application/pdf",
  });

  const readyToSignOut = (overrides = {}) =>
    caseAtStage("UNDER_REVIEW", {
      readingStage: "UNDER_REVIEW",
      grossExam: "Skin ellipse, 2 cm",
      microscopyExam: "Benign naevus",
      conclusionText: "Benign naevus, completely excised",
      canGenerateReport: true,
      ...overrides,
    });

  const signedOutCase = (overrides = {}) =>
    caseAtStage("COMPLETED", {
      readingStage: "UNDER_REVIEW",
      signedOut: true,
      releasable: false,
      findingsOpen: false,
      grossExam: "Skin ellipse, 2 cm",
      microscopyExam: "Benign naevus",
      conclusionText: "Benign naevus, completely excised",
      canGenerateReport: true,
      reports: [SIGNED_OUT_FINAL],
      ...overrides,
    });

  let tab;
  let openSpy;

  beforeEach(() => {
    tab = {
      opener: {},
      document: {
        title: "",
        body: { appendChild: vi.fn() },
        createTextNode: vi.fn((text) => text),
      },
      location: { replace: vi.fn() },
      close: vi.fn(),
    };
    openSpy = vi.spyOn(window, "open").mockImplementation(() => tab);
  });

  afterEach(() => {
    openSpy.mockRestore();
  });

  const actionGroup = () =>
    document.querySelector(".case-view__action-bar-actions");
  const barButton = (key) =>
    within(actionGroup()).queryByText(messages[key], { selector: "button" });
  const accordionHeader = (sectionId) =>
    document.querySelector("#" + sectionId + " button.cds--accordion__heading");
  const confirmGroup = () => screen.queryByTestId("sign-out-confirm");
  const reopenRow = () => screen.queryByTestId("reopen-row");
  const jsonPostsTo = (path) =>
    postToOpenElisServerJsonResponse.mock.calls.filter(
      ([url]) => url === CASE_URL + path,
    );
  const toastWith = (message) =>
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({ message }),
    );

  // Holds every read of the case after the first, so a test can act in the
  // window between an answer and the read that follows it, and land or fail
  // the read when it chooses.
  const holdCaseReads = () => {
    const pending = [];
    const serve = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === CASE_URL) {
        pending.push(callback);
        return undefined;
      }
      return serve(url, callback);
    });
    return {
      count: () => pending.length,
      land: async () => {
        const callback = pending.shift();
        await act(async () => callback({ ...servedCase }));
      },
      fail: async () => {
        const callback = pending.shift();
        await act(async () => callback(undefined));
      },
    };
  };

  const openSignOut = async () => {
    fireEvent.click(barButton("pathology.action.signOut"));
    await waitFor(() => expect(confirmGroup()).not.toBeNull());
  };

  // The question's own buttons stand in the bar where the primary was.
  const confirmSignOut = () =>
    fireEvent.click(barButton("pathology.action.confirmSignOut"));

  const answerSave = async (status, body) => {
    const callback = postToOpenElisServerFullResponse.mock.calls.at(-1)[2];
    await act(async () => {
      await callback({ status, json: async () => body });
    });
  };

  const answerJson = async (path, response) => {
    const callback = jsonPostsTo(path).at(-1)[2];
    await act(async () => {
      callback(response);
    });
  };

  const loadedAsPathologist = async (served) => {
    hasRole.mockReturnValue(true);
    servedCase = served;
    const rendered = renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());
    return rendered;
  };

  it("signOut_asksFirst_andNamesTheLabNumber", async () => {
    await loadedAsPathologist(readyToSignOut());

    await openSignOut();

    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(openSpy).not.toHaveBeenCalled();
    // The bar is the question while it is open, named by its words.
    const group = screen.getByRole("group", {
      name: intl.formatMessage(
        { id: "pathology.confirm.signOut" },
        { labNumber: "ACC9" },
      ),
    });
    expect(group).toHaveClass("case-view__action-bar");
    expect(group).toContainElement(confirmGroup());
    expect(
      within(group).queryByText(messages["pathology.confirm.signOutCritical"], {
        exact: false,
      }),
    ).toBeNull();
    await waitFor(() =>
      expect(barButton("pathology.action.confirmSignOut")).toHaveFocus(),
    );
  });

  it("signOut_saysACriticalResultWillBeRaised_whenTheFormIsCritical", async () => {
    const { unmount } = await loadedAsPathologist(
      readyToSignOut({
        conclusions: [{ id: "3", value: "Adenocarcinoma", critical: true }],
      }),
    );
    await openSignOut();
    expect(confirmGroup()).toHaveTextContent(
      messages["pathology.confirm.signOutCritical"],
    );
    unmount();

    // The flag alone, with no critical diagnosis, says it too.
    await loadedAsPathologist(readyToSignOut({ criticalResultFlagged: true }));
    await openSignOut();
    expect(confirmGroup()).toHaveTextContent(
      messages["pathology.confirm.signOutCritical"],
    );
  });

  it("confirmed_itOpensTheTabFirst_savesWithRelease_andShowsTheFinal", async () => {
    await loadedAsPathologist(readyToSignOut());
    await openSignOut();

    confirmSignOut();

    // Inside the press, before anything is awaited.
    expect(openSpy).toHaveBeenCalledTimes(1);
    expect(openSpy).toHaveBeenCalledWith("", "_blank");
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    expect(openSpy.mock.invocationCallOrder[0]).toBeLessThan(
      postToOpenElisServerFullResponse.mock.invocationCallOrder[0],
    );
    const [url, body] = postToOpenElisServerFullResponse.mock.calls[0];
    expect(url).toBe(CASE_URL);
    const posted = JSON.parse(body);
    expect(posted.release).toBe(true);
    expect(posted).not.toHaveProperty("reports");
    expect(posted.microscopyExam).toBe("Benign naevus");

    const fetchesBefore = caseFetchCount();
    servedCase = signedOutCase();
    await answerSave(200, { finalReport: SIGNED_OUT_FINAL });

    expect(tab.location.replace).toHaveBeenCalledWith(
      expect.stringContaining(CASE_URL + "/reports/41/file"),
    );
    expect(tab.close).not.toHaveBeenCalled();
    toastWith(
      intl.formatMessage({ id: "pathology.toast.signedOut" }, { version: 3 }),
    );
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(screen.getByTestId("report-row-3")).toBeInTheDocument();
    await waitFor(() =>
      expect(accordionHeader("pathology-section-reports")).toHaveFocus(),
    );
    expect(barButton("pathology.action.reopen")).toBeEnabled();
    expect(barButton("pathology.action.signOut")).toBeNull();
  });

  it("refused_theTabCloses_andWhatWasTypedStays", async () => {
    await loadedAsPathologist(readyToSignOut());
    fireEvent.change(document.getElementById("microscopyExam"), {
      target: { value: "Benign naevus, margins clear" },
    });
    await openSignOut();
    confirmSignOut();
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const fetchesBefore = caseFetchCount();

    await answerSave(400, {
      error: "no conclusion",
      messageKey: "pathology.error.releaseWithoutConclusion",
    });

    expect(tab.close).toHaveBeenCalled();
    expect(tab.location.replace).not.toHaveBeenCalled();
    toastWith(messages["pathology.error.releaseWithoutConclusion"]);
    expect(caseFetchCount()).toBe(fetchesBefore);
    expect(document.getElementById("microscopyExam")).toHaveValue(
      "Benign naevus, margins clear",
    );
    expect(
      screen.getByText(messages["caseView.label.unsavedChanges"]),
    ).toBeInTheDocument();
    expect(confirmGroup()).toBeNull();
    expect(barButton("pathology.action.signOut")).toBeEnabled();
  });

  it("signedOutButTheReportFailed_saysSo", async () => {
    await loadedAsPathologist(readyToSignOut());
    await openSignOut();
    confirmSignOut();
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const fetchesBefore = caseFetchCount();
    servedCase = signedOutCase({ reports: [] });

    await answerSave(200, { finalReportFailed: true });

    expect(tab.close).toHaveBeenCalled();
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "warning",
        message: messages["pathology.toast.signedOutReportFailed"],
      }),
    );
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(barButton("pathology.action.reopen")).toBeEnabled();
  });

  it("aSignedOutCase_offersReopen_andNoSaveDraft", async () => {
    // B9: the pathologist.
    const { unmount } = (() => {
      hasRole.mockReturnValue(true);
      servedCase = signedOutCase();
      return renderCaseView();
    })();
    await waitFor(() => expect(stageReadout()).not.toBeNull());
    expect(barButton("pathology.action.reopen")).toBeEnabled();
    expect(barButton("caseView.action.saveDraft")).toBeNull();
    expect(barButton("caseView.action.discard")).not.toBeNull();
    expect(within(actionGroup()).getAllByRole("button")).toHaveLength(2);
    unmount();

    // B10: anyone else sees no primary and no Save draft.
    hasRole.mockReturnValue(false);
    renderCaseView();
    await waitFor(() => expect(stageReadout()).not.toBeNull());
    expect(barButton("pathology.action.reopen")).toBeNull();
    expect(barButton("caseView.action.saveDraft")).toBeNull();
    expect(within(actionGroup()).getAllByRole("button")).toHaveLength(1);
  });

  const openReopenRow = async () => {
    fireEvent.click(barButton("pathology.action.reopen"));
    await waitFor(() => expect(reopenRow()).not.toBeNull());
  };
  const reopenConfirm = () => barButton("pathology.action.confirmReopen");

  it("reopen_asksForAReason_andIsHeldWithoutOne", async () => {
    await loadedAsPathologist(signedOutCase());

    await openReopenRow();

    const reason = document.getElementById("reopenReason");
    await waitFor(() => expect(reason).toHaveFocus());
    expect(reason).toBeRequired();
    expect(reason).toHaveAttribute("maxlength", "255");
    expect(reopenRow()).toHaveTextContent(
      intl.formatMessage(
        { id: "pathology.helper.reopen" },
        { stage: messages["pathology.stage.underReview"] },
      ),
    );
    expect(reopenConfirm()).toBeDisabled();
    expect(reopenRow()).toHaveTextContent(
      messages["pathology.error.reopenReasonRequired"],
    );

    fireEvent.change(reason, { target: { value: "   " } });
    expect(reopenConfirm()).toBeDisabled();
    fireEvent.change(reason, { target: { value: "Margin misreported" } });
    expect(reopenConfirm()).toBeEnabled();
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
  });

  it("reopened_theCaseIsReadBack_andFindingsCanBeEdited", async () => {
    await loadedAsPathologist(signedOutCase());
    await openReopenRow();
    fireEvent.change(document.getElementById("reopenReason"), {
      target: { value: " Margin misreported " },
    });

    fireEvent.click(reopenConfirm());

    const [url, body] = postToOpenElisServerJsonResponse.mock.calls.at(-1);
    expect(url).toBe(CASE_URL + "/reopen");
    expect(JSON.parse(body)).toEqual({
      from: "COMPLETED",
      reason: "Margin misreported",
    });
    const fetchesBefore = caseFetchCount();
    servedCase = readyToSignOut({
      reports: [{ ...SIGNED_OUT_FINAL, state: "VOIDED" }],
      stageEvents: [],
    });
    await answerJson("/reopen", { status: "UNDER_REVIEW" });

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    await waitFor(() =>
      toastWith(
        intl.formatMessage(
          { id: "pathology.toast.reopenedReportVoided" },
          { version: 3 },
        ),
      ),
    );
    await waitFor(() =>
      expect(accordionHeader("pathology-section-findings")).toHaveFocus(),
    );
    expect(document.getElementById("microscopyExam")).toBeEnabled();
    expect(reopenRow()).toBeNull();
    expect(barButton("pathology.action.signOut")).not.toBeNull();
    expect(barButton("caseView.action.saveDraft")).not.toBeNull();
    expect(
      within(screen.getByTestId("report-row-3")).getByText(
        messages["pathology.report.state.VOIDED"],
      ),
    ).toBeInTheDocument();
  });

  it("aReopenConflict_reloads", async () => {
    await loadedAsPathologist(signedOutCase());
    await openReopenRow();
    fireEvent.change(document.getElementById("reopenReason"), {
      target: { value: "Margin misreported" },
    });
    fireEvent.click(reopenConfirm());
    const fetchesBefore = caseFetchCount();

    await answerJson("/reopen", {
      status: 409,
      conflict: "stage",
      error: "the case is no longer at COMPLETED",
    });

    toastWith(messages["pathology.error.stageConflict"]);
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(reopenRow()).toBeNull();
  });

  it("theReadBackFailing_releasesTheBar", async () => {
    const serveAll = getFromOpenElisServer.getMockImplementation();
    // After a sign-out.
    const { unmount } = await loadedAsPathologist(readyToSignOut());
    await openSignOut();
    confirmSignOut();
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
    );
    const reads = holdCaseReads();
    await answerSave(200, { finalReport: SIGNED_OUT_FINAL });
    expect(reads.count()).toBe(1);
    // The question stays in the bar, held, until the read back.
    expect(barButton("pathology.action.confirmSignOut")).toBeDisabled();
    expect(barButton("pathology.action.signOut")).toBeNull();

    addNotification.mockClear();
    await reads.fail();

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: messages["pathology.error.reloadCase"],
      }),
    );
    expect(barButton("pathology.action.signOut")).toBeEnabled();
    unmount();

    // After a reopen.
    getFromOpenElisServer.mockImplementation(serveAll);
    addNotification.mockClear();
    await loadedAsPathologist(signedOutCase());
    await openReopenRow();
    fireEvent.change(document.getElementById("reopenReason"), {
      target: { value: "Margin misreported" },
    });
    fireEvent.click(reopenConfirm());
    const reopenReads = holdCaseReads();
    await answerJson("/reopen", { status: "UNDER_REVIEW" });
    expect(barButton("pathology.action.confirmReopen")).toBeDisabled();
    expect(barButton("pathology.action.reopen")).toBeNull();

    await reopenReads.fail();

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["pathology.error.reloadCase"],
        }),
      ),
    );
    expect(barButton("pathology.action.reopen")).toBeEnabled();
  });

  it("aSecondPress_whileTheCaseIsReadBack_isNotSent", async () => {
    // On the sign-out path: answered, the read held, pressed again.
    await loadedAsPathologist(readyToSignOut());
    await openSignOut();
    confirmSignOut();
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    const reads = holdCaseReads();
    await answerSave(200, { finalReport: SIGNED_OUT_FINAL });

    // The question is still the bar, its buttons held; Save draft is not
    // there to press.
    expect(confirmGroup()).not.toBeNull();
    expect(barButton("caseView.action.saveDraft")).toBeNull();
    fireEvent.click(barButton("pathology.action.confirmSignOut"));
    expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    await reads.fail();

    // On a report send: answered, the rows' read held, pressed again.
    const generate = screen.getByTestId("report-generate");
    fireEvent.click(generate);
    expect(jsonPostsTo("/reports/generate")).toHaveLength(1);
    await answerJson("/reports/generate", {
      id: "51",
      version: 1,
      type: "DRAFT",
      state: "CURRENT",
    });
    expect(reads.count()).toBe(1);
    expect(generate).toBeDisabled();
    fireEvent.click(generate);
    expect(jsonPostsTo("/reports/generate")).toHaveLength(1);

    await reads.fail();
    expect(generate).toBeEnabled();
  });

  it("aSecondSignOutPress_beforeTheBarIsHeldOnScreen_opensNoTab", async () => {
    // Both clicks land in one batch, before the re-render disables the
    // button, as a fast double click does: the second meets the hold.
    await loadedAsPathologist(readyToSignOut());
    await openSignOut();
    const confirm = barButton("pathology.action.confirmSignOut");

    act(() => {
      confirm.click();
      confirm.click();
    });

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    expect(openSpy).toHaveBeenCalledTimes(1);
    expect(tab.close).not.toHaveBeenCalled();
  });

  it("aSecondGeneratePress_beforeTheBarIsHeldOnScreen_opensNoTab", async () => {
    // Both clicks land in one batch, before the re-render disables the
    // button, as a fast double click does: the second meets the hold.
    await loadedAsPathologist(readyToSignOut());
    const generate = screen.getByTestId("report-generate");

    act(() => {
      generate.click();
      generate.click();
    });

    expect(jsonPostsTo("/reports/generate")).toHaveLength(1);
    expect(openSpy).toHaveBeenCalledTimes(1);
    expect(tab.close).not.toHaveBeenCalled();
  });

  const barButtonNames = () =>
    within(actionGroup())
      .getAllByRole("button")
      .map((button) => button.textContent);

  it("aQuestionInTheBar_leavesOnlyItsOwnButtons_signOut", async () => {
    await loadedAsPathologist(readyToSignOut());
    // Unsaved work, so Discard changes would be live beside the question.
    fireEvent.change(document.getElementById("microscopyExam"), {
      target: { value: "Benign naevus, margins clear" },
    });

    await openSignOut();

    expect(barButtonNames()).toEqual([
      messages["common.cancel"],
      messages["pathology.action.confirmSignOut"],
    ]);
    expect(barButton("pathology.action.confirmSignOut")).toHaveClass(
      "cds--btn--primary",
    );
    expect(barButton("common.cancel")).toHaveClass("cds--btn--ghost");
    expect(
      document.querySelector(".case-view__action-bar-status"),
    ).toContainElement(confirmGroup());
  });

  it("aQuestionInTheBar_leavesOnlyItsOwnButtons_reopen", async () => {
    await loadedAsPathologist(signedOutCase());

    await openReopenRow();

    expect(barButtonNames()).toEqual([
      messages["common.cancel"],
      messages["pathology.action.confirmReopen"],
    ]);
    expect(barButton("pathology.action.confirmReopen")).toHaveClass(
      "cds--btn--primary",
    );
    expect(
      document.querySelector(".case-view__action-bar-status"),
    ).toContainElement(reopenRow());
  });

  it("cancelInTheBar_bringsTheBarBack", async () => {
    const { unmount } = await loadedAsPathologist(readyToSignOut());
    await openSignOut();
    fireEvent.click(barButton("common.cancel"));
    expect(barButtonNames()).toEqual([
      messages["caseView.action.discard"],
      messages["caseView.action.saveDraft"],
      messages["pathology.action.signOut"],
    ]);
    unmount();

    // A signed-out case has no Save draft to bring back.
    await loadedAsPathologist(signedOutCase());
    await openReopenRow();
    fireEvent.click(barButton("common.cancel"));
    expect(barButtonNames()).toEqual([
      messages["caseView.action.discard"],
      messages["pathology.action.reopen"],
    ]);
  });

  it("cancel_closesEitherRow_andSendsNothing", async () => {
    const { unmount } = await loadedAsPathologist(readyToSignOut());
    await openSignOut();
    fireEvent.click(barButton("common.cancel"));
    expect(confirmGroup()).toBeNull();
    // The primary is rendered again, a new element, and takes focus.
    await waitFor(() =>
      expect(barButton("pathology.action.signOut")).toHaveFocus(),
    );
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(openSpy).not.toHaveBeenCalled();
    unmount();

    // The reopen row.
    await loadedAsPathologist(signedOutCase());
    await openReopenRow();
    fireEvent.change(document.getElementById("reopenReason"), {
      target: { value: "Margin misreported" },
    });
    fireEvent.click(barButton("common.cancel"));
    expect(reopenRow()).toBeNull();
    await waitFor(() =>
      expect(barButton("pathology.action.reopen")).toHaveFocus(),
    );
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();

    // Opened again, the reason typed before is gone.
    await openReopenRow();
    expect(document.getElementById("reopenReason")).toHaveValue("");
  });

  it("generate_opensTheTabBeforeTheRequest_andShowsTheVersion", async () => {
    await loadedAsPathologist(readyToSignOut());
    const fetchesBefore = caseFetchCount();

    fireEvent.click(screen.getByTestId("report-generate"));

    // Inside the press, before anything is awaited.
    expect(openSpy).toHaveBeenCalledTimes(1);
    expect(jsonPostsTo("/reports/generate")).toHaveLength(1);
    expect(openSpy.mock.invocationCallOrder[0]).toBeLessThan(
      postToOpenElisServerJsonResponse.mock.invocationCallOrder[0],
    );
    const generated = {
      id: "51",
      version: 1,
      type: "DRAFT",
      state: "CURRENT",
      generatedAt: "26/11/2026 10:00",
      generatedBy: "Paula Path",
    };
    servedCase = readyToSignOut({ reports: [generated] });
    await answerJson("/reports/generate", generated);

    expect(tab.location.replace).toHaveBeenCalledWith(
      expect.stringContaining(CASE_URL + "/reports/51/file"),
    );
    toastWith(
      intl.formatMessage(
        { id: "pathology.toast.reportGenerated" },
        { version: 1 },
      ),
    );
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(screen.getByTestId("report-row-1")).toBeInTheDocument();
  });

  it("aGenerateConflict_closesTheTab_andReloads", async () => {
    await loadedAsPathologist(readyToSignOut());
    fireEvent.click(screen.getByTestId("report-generate"));
    const fetchesBefore = caseFetchCount();

    await answerJson("/reports/generate", {
      status: 409,
      conflict: "report",
      error: "taken",
    });

    expect(tab.close).toHaveBeenCalled();
    expect(tab.location.replace).not.toHaveBeenCalled();
    toastWith(messages["pathology.toast.reportConflict"]);
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
  });

  it("aBlockedPopup_stillGenerates_andSaysWhereTheVersionIs", async () => {
    openSpy.mockImplementation(() => null);
    await loadedAsPathologist(readyToSignOut());

    fireEvent.click(screen.getByTestId("report-generate"));

    expect(jsonPostsTo("/reports/generate")).toHaveLength(1);
    await answerJson("/reports/generate", {
      id: "51",
      version: 2,
      type: "DRAFT",
      state: "CURRENT",
    });
    toastWith(
      intl.formatMessage(
        { id: "pathology.toast.reportInList" },
        { version: 2 },
      ),
    );
  });

  const chooseFile = async () => {
    const input = screen
      .getByTestId("report-upload")
      .querySelector('input[type="file"]');
    const file = new File(["%PDF-1.4"], "outside.pdf", {
      type: "application/pdf",
    });
    await act(async () => {
      fireEvent.change(input, { target: { files: [file] } });
    });
    await waitFor(() => expect(jsonPostsTo("/reports")).toHaveLength(1));
  };

  it("uploadAndWithdraw_goThroughTheHeldPath_andReadTheCaseBack", async () => {
    const upload = {
      id: "61",
      version: 4,
      type: "EXTERNAL",
      state: "CURRENT",
      generatedAt: "26/11/2026 11:00",
      generatedBy: "",
    };
    await loadedAsPathologist(readyToSignOut());

    await chooseFile();
    const posted = JSON.parse(jsonPostsTo("/reports")[0][1]);
    expect(posted.base64Image).toMatch(/^data:application\/pdf;base64,/);
    const reads = holdCaseReads();
    servedCase = readyToSignOut({ reports: [upload] });
    await answerJson("/reports", upload);
    toastWith(
      intl.formatMessage(
        { id: "pathology.toast.reportUploaded" },
        { version: 4 },
      ),
    );
    // Held until the rows are read back.
    expect(screen.getByTestId("report-generate")).toBeDisabled();
    await reads.land();
    expect(screen.getByTestId("report-generate")).toBeEnabled();
    expect(screen.getByTestId("report-row-4")).toBeInTheDocument();

    // Withdraw asks in the row, then sends on the held path.
    fireEvent.click(screen.getByTestId("report-withdraw-4"));
    fireEvent.click(
      await screen.findByText(messages["pathology.action.withdrawReport"], {
        selector: "button[id]:not([data-testid])",
      }),
    );
    expect(jsonPostsTo("/reports/61/withdraw")).toHaveLength(1);
    servedCase = readyToSignOut({ reports: [{ ...upload, state: "VOIDED" }] });
    await answerJson("/reports/61/withdraw", { ...upload, state: "VOIDED" });
    toastWith(
      intl.formatMessage(
        { id: "pathology.toast.reportWithdrawn" },
        { version: 4 },
      ),
    );
    expect(screen.getByTestId("report-generate")).toBeDisabled();
    await reads.land();
    expect(
      within(screen.getByTestId("report-row-4")).getByText(
        messages["pathology.report.state.VOIDED"],
      ),
    ).toBeInTheDocument();

    // A refused upload says why beside the uploader; the list is unchanged.
    await act(async () => {
      postToOpenElisServerJsonResponse.mockClear();
    });
    await chooseFile();
    await answerJson("/reports", {
      status: 400,
      messageKey: "clinicalAttachment.uploadHint",
      error: "bad file",
    });
    expect(
      within(screen.getByTestId("report-upload")).getByRole("alert"),
    ).toHaveTextContent(messages["clinicalAttachment.uploadHint"]);
    await reads.land();
    expect(screen.getAllByTestId(/^report-row-/)).toHaveLength(1);
  });

  it("anUploadWithUnsavedFindings_showsTheRow_andKeepsWhatWasTyped", async () => {
    await loadedAsPathologist(readyToSignOut());
    fireEvent.change(document.getElementById("microscopyExam"), {
      target: { value: "Benign naevus, margins clear" },
    });
    const fetchesBefore = caseFetchCount();

    await chooseFile();
    const upload = {
      id: "61",
      version: 1,
      type: "EXTERNAL",
      state: "CURRENT",
    };
    servedCase = readyToSignOut({ reports: [upload] });
    await answerJson("/reports", upload);

    // The list is read again on its own.
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(screen.getByTestId("report-row-1")).toBeInTheDocument();
    expect(document.getElementById("microscopyExam")).toHaveValue(
      "Benign naevus, margins clear",
    );
    expect(
      screen.getByText(messages["caseView.label.unsavedChanges"]),
    ).toBeInTheDocument();
  });

  it("aReportChange_onACaseReopenedElsewhere_takesTheWholeRead_andSaysSo", async () => {
    // The page still shows the case signed out; a colleague has reopened it.
    await loadedAsPathologist(signedOutCase());
    expect(barButton("pathology.action.reopen")).toBeEnabled();
    const fetchesBefore = caseFetchCount();

    await chooseFile();
    const upload = { id: "61", version: 4, type: "EXTERNAL", state: "CURRENT" };
    servedCase = readyToSignOut({ reports: [SIGNED_OUT_FINAL, upload] });
    await answerJson("/reports", upload);

    toastWith(messages["pathology.toast.reportConflict"]);
    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    await waitFor(() =>
      expect(barButton("pathology.action.signOut")).not.toBeNull(),
    );
    expect(barButton("pathology.action.reopen")).toBeNull();
    expect(stageReadout()).toHaveTextContent(
      messages["pathology.stage.underReview"],
    );
    expect(screen.getByTestId("report-row-4")).toBeInTheDocument();
  });

  it("aReportChange_onACaseChangedElsewhere_withUnsavedWork_refreshesOnlyTheList", async () => {
    await loadedAsPathologist(readyToSignOut());
    fireEvent.change(document.getElementById("microscopyExam"), {
      target: { value: "Benign naevus, margins clear" },
    });

    await chooseFile();
    const upload = { id: "61", version: 1, type: "EXTERNAL", state: "CURRENT" };
    servedCase = signedOutCase({ reports: [upload] });
    await answerJson("/reports", upload);

    expect(screen.getByTestId("report-row-1")).toBeInTheDocument();
    expect(document.getElementById("microscopyExam")).toHaveValue(
      "Benign naevus, margins clear",
    );
    expect(
      screen.getByText(messages["caseView.label.unsavedChanges"]),
    ).toBeInTheDocument();
    expect(barButton("pathology.action.reopen")).toBeNull();
    expect(addNotification).not.toHaveBeenCalledWith(
      expect.objectContaining({
        message: messages["pathology.toast.reportConflict"],
      }),
    );
  });

  it("aBlockedPopup_atSignOut_saysTheFinalIsInTheList", async () => {
    openSpy.mockImplementation(() => null);
    await loadedAsPathologist(readyToSignOut());
    await openSignOut();

    confirmSignOut();
    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );
    servedCase = signedOutCase();
    await answerSave(200, { finalReport: SIGNED_OUT_FINAL });

    toastWith(
      intl.formatMessage(
        { id: "pathology.toast.signedOutReportInList" },
        { version: 3 },
      ),
    );
    expect(addNotification).not.toHaveBeenCalledWith(
      expect.objectContaining({
        message: intl.formatMessage(
          { id: "pathology.toast.signedOut" },
          { version: 3 },
        ),
      }),
    );
  });

  it("thePathologyScreen_neverCallsReportPrint", async () => {
    const { postToOpenElisServerForPDF } = await import("../utils/Utils");
    await loadedAsPathologist(readyToSignOut());

    fireEvent.click(screen.getByTestId("report-generate"));
    await answerJson("/reports/generate", {
      id: "51",
      version: 1,
      type: "DRAFT",
      state: "CURRENT",
    });
    await openSignOut();
    confirmSignOut();
    await answerSave(200, { finalReport: SIGNED_OUT_FINAL });

    expect(postToOpenElisServerForPDF).not.toHaveBeenCalled();
    const urls = [
      ...postToOpenElisServerJsonResponse.mock.calls,
      ...postToOpenElisServerFullResponse.mock.calls,
      ...getFromOpenElisServer.mock.calls,
    ].map(([url]) => url);
    expect(urls.some((url) => /ReportPrint/.test(url))).toBe(false);
  });
});

describe("Review section, second opinions", () => {
  const REVIEW = "pathology-section-review";
  const CONSULTATIONS_URL = CASE_URL + "/consultations";
  const REASONS_URL =
    "/rest/dictionary/category/pathology_consultation_reasons";

  let reasonCatalogue;

  const awaitedRow = (overrides = {}) => ({
    id: 41,
    status: "REQUESTED",
    consultedUserId: "12",
    consultedUser: "Robert Read",
    reason: null,
    preTreatment: false,
    requested: { at: "20/11/2026 10:00", by: "Sam Session" },
    outcome: null,
    outcomeNote: null,
    answered: null,
    ...overrides,
  });

  const withConsultations = (status, consultations, overrides = {}) =>
    caseAtStage(status, {
      takesConsultations: true,
      consultations,
      secondOpinionSuggestedFor: [],
      ...overrides,
    });

  const byId = (id) => document.getElementById(id);
  const panel = () =>
    document.querySelector(".pathology-case-view__consultations");
  const loaded = () => waitFor(() => expect(stageReadout()).not.toBeNull());
  const lastJsonPost = () => postToOpenElisServerJsonResponse.mock.calls.at(-1);
  const answer = async (response) => {
    const callback = lastJsonPost()[2];
    await act(async () => {
      callback(response);
    });
  };
  const reasonReads = () =>
    getFromOpenElisServer.mock.calls.filter(([url]) => url === REASONS_URL)
      .length;

  beforeEach(() => {
    reasonCatalogue = [
      { id: "51", value: "Treatment planning" },
      { id: "52", value: "Retired reason" },
    ];
    const base = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/users/Pathologist") {
        return callback([
          { id: "1", value: "Sam Session" },
          { id: "8", value: "Paula Path" },
          { id: "12", value: "Robert Read" },
        ]);
      }
      if (url === REASONS_URL) {
        return callback(reasonCatalogue);
      }
      return base(url, callback);
    });
  });

  const chooseColleague = async (typed, name) => {
    const input = byId("consultationColleague");
    fireEvent.focus(input);
    fireEvent.change(input, { target: { value: typed } });
    fireEvent.click(await within(panel()).findByText(name));
  };

  const openRequestForm = async () => {
    fireEvent.click(byId("requestConsultation"));
    await waitFor(() => expect(byId("consultationColleague")).not.toBeNull());
  };

  it("the second opinions are the fifth thing in Review, after the bench requests", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withConsultations("READY_PATHOLOGIST", []);
    renderCaseView();
    await loaded();

    const shown = panel();
    expect(section(REVIEW).contains(shown)).toBe(true);
    expect(Array.from(shown.parentElement.children).indexOf(shown)).toBe(4);
    expect(shown.previousElementSibling.contains(byId("newRequest"))).toBe(
      true,
    );
  });

  it("the second opinions are the fifth thing in Review, after the bench requests: a locked Review renders no panel", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withConsultations("GROSSING", [awaitedRow()], {
      takesConsultations: false,
    });
    renderCaseView();
    await loaded();

    expect(panel()).toBeNull();
  });

  it("a request posts to `/consultations`, reads the case back, says so, and a second press posts nothing", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withConsultations("READY_PATHOLOGIST", []);
    renderCaseView();
    await loaded();
    const fetchesBefore = caseFetchCount();

    await openRequestForm();
    await chooseColleague("Read", "Robert Read");
    fireEvent.click(
      within(screen.getByTestId("newConsultationRow")).getByRole("radio", {
        name: messages["label.no"],
      }),
    );
    fireEvent.click(byId("askColleague"));
    fireEvent.click(byId("askColleague"));

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    const [url, body] = lastJsonPost();
    expect(url).toBe(CONSULTATIONS_URL);
    expect(JSON.parse(body)).toEqual({
      consultedUserId: "12",
      reasonId: null,
      preTreatment: false,
    });

    servedCase = withConsultations("READY_PATHOLOGIST", [awaitedRow()]);
    await answer({ id: 41, status: "REQUESTED" });

    expect(caseFetchCount()).toBe(fetchesBefore + 1);
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: messages["pathology.toast.consultationRequested"],
      }),
    );
    await waitFor(() =>
      expect(screen.queryByTestId("newConsultationRow")).toBeNull(),
    );
    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
  });

  it.each(["consultation", "version"])(
    "a second opinion changed elsewhere (409, %s) says so and shows the case as re-read",
    async (conflict) => {
      hasRole.mockReturnValue(true);
      servedCase = withConsultations("READY_PATHOLOGIST", [awaitedRow()]);
      renderCaseView();
      await loaded();
      const fetchesBefore = caseFetchCount();

      fireEvent.click(byId("withdrawConsultation-41"));
      await waitFor(() =>
        expect(byId("consultationWithdrawConfirm-41")).not.toBeNull(),
      );
      fireEvent.click(byId("consultationWithdrawConfirm-41"));

      const [url, body] = lastJsonPost();
      expect(url).toBe(CONSULTATIONS_URL + "/41/withdraw");
      expect(JSON.parse(body)).toEqual({});

      servedCase = withConsultations("READY_PATHOLOGIST", [
        awaitedRow({
          status: "ANSWERED",
          outcome: "DISAGREE",
          answered: { at: "21/11/2026 08:00", by: "Robert Read" },
        }),
      ]);
      await answer({ status: 409, conflict });

      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["pathology.error.consultationConflict"],
        }),
      );
      expect(caseFetchCount()).toBe(fetchesBefore + 1);
      await waitFor(() =>
        expect(
          within(panel()).getAllByText(
            messages["pathology.consultationOutcome.DISAGREE"],
          ).length,
        ).toBeGreaterThan(0),
      );
      expect(byId("withdrawConsultation-41")).toBeNull();
    },
  );

  it("over unsaved work the second-opinion actions are held with the save-first words, and the bench-request words are unchanged", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withConsultations("READY_PATHOLOGIST", [awaitedRow()], {
      blocks: [savedBlock(1, "A1", { cassetteState: "BLOCK" })],
      requests: [
        {
          id: 11,
          kind: "SLIDE",
          targetBlockId: 1,
          targetSlideId: null,
          targetName: "A1",
          stainId: null,
          stainName: null,
          priority: "NORMAL",
          instruction: "Two deeper levels",
          status: "OPENED",
          cancelReason: null,
          resultBlockId: null,
          resultSlideId: null,
          resultName: null,
          raisedAt: null,
          raisedBy: null,
        },
      ],
    });
    renderCaseView();
    await loaded();
    expect(byId("requestConsultation")).toBeEnabled();
    expect(byId("withdrawConsultation-41")).toBeEnabled();

    fireEvent.change(
      screen.getByLabelText(messages["pathology.label.microscopyExam"]),
      { target: { value: "Typed and not saved" } },
    );

    expect(byId("requestConsultation")).toBeDisabled();
    expect(byId("withdrawConsultation-41")).toBeDisabled();
    expect(byId("consultationsHold")).toHaveTextContent(
      messages["pathology.locked.saveBeforeConsultation"],
    );
    expect(byId("completeRequest-11")).toHaveAttribute(
      "title",
      messages["pathology.locked.saveBeforeRequest"],
    );
  });

  it("the Case Summary has a Second opinion row between Requests and Conclusion, with the names in its title while one is awaited", async () => {
    servedCase = withConsultations("READY_PATHOLOGIST", [
      awaitedRow(),
      awaitedRow({ id: 42, consultedUserId: "8", consultedUser: "Paula Path" }),
    ]);
    renderCaseView();
    await loaded();

    const labels = Array.from(
      document.querySelectorAll(".case-view__summary-row"),
    ).map((row) => row.children[0].textContent);
    const at = labels.indexOf(messages["pathology.label.secondOpinion"]);
    expect(labels[at - 1]).toBe(messages["pathology.label.request"]);
    expect(labels[at + 1]).toBe(messages["pathology.label.conclusion"]);

    const label = messages["pathology.label.secondOpinion"];
    expect(summaryValue(label)).toBe(
      messages["pathology.consultationStatus.REQUESTED"],
    );
    expect(summaryRow(label)).toHaveAttribute(
      "title",
      intl.formatMessage(
        { id: "pathology.badge.secondOpinionAwaitedFrom" },
        { names: "Robert Read, Paula Path" },
      ),
    );
  });

  it("the case save still sends exactly the keys it sent before", async () => {
    hasRole.mockReturnValue(true);
    const keysSaved = async (served) => {
      servedCase = served;
      postToOpenElisServerFullResponse.mockClear();
      const { unmount } = renderCaseView();
      await loaded();
      fireEvent.change(byId("reviewNotes"), {
        target: { value: "Noted before the opinion" },
      });
      const posted = await postedCase();
      unmount();
      return Object.keys(posted).sort();
    };

    const before = await keysSaved(caseAtStage("READY_PATHOLOGIST"));
    const withOpinions = await keysSaved(
      withConsultations("READY_PATHOLOGIST", [awaitedRow()], {
        secondOpinionSuggestedFor: ["Adenocarcinoma"],
      }),
    );

    expect(withOpinions).toEqual(before);
    expect(withOpinions.filter((key) => /consult/i.test(key))).toEqual([]);
    // The pinned list of the reading's save, less the pathologist's own
    // immunohistochemistry choice.
    expect(
      withOpinions.filter((key) => key !== "immunoHistoChemistryTestIds"),
    ).toEqual([
      "assignedPathologistId",
      "assignedTechnicianId",
      "blocks",
      "conclusionText",
      "conclusions",
      "criticalResultFlagged",
      "decalcificationRequired",
      "grossExam",
      "microscopyExam",
      "referToImmunoHistoChemistry",
      "reviewNotes",
      "slides",
      "techniques",
    ]);
  });

  it("the reasons are read from their dictionary category with each case read, so one retired since the page loaded is gone after a refusal; the viewer is not offered as a colleague", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withConsultations("READY_PATHOLOGIST", [
      awaitedRow({
        consultedUserId: "8",
        consultedUser: "Paula Path",
        requested: { at: "20/11/2026 10:00", by: "Paula Path" },
      }),
    ]);
    renderCaseView();
    await loaded();
    expect(reasonReads()).toBe(caseFetchCount());

    const reasonOptions = () =>
      Array.from(byId("consultationReason").querySelectorAll("option")).map(
        (option) => option.textContent,
      );
    await openRequestForm();
    expect(reasonOptions()).toContain("Retired reason");

    // The viewer is not among the colleagues; another pathologist is.
    const input = byId("consultationColleague");
    fireEvent.focus(input);
    fireEvent.change(input, { target: { value: "Session" } });
    expect(within(panel()).queryByText("Sam Session")).toBeNull();
    await chooseColleague("Read", "Robert Read");

    // Refused: the reason was retired since the page loaded.
    reasonCatalogue = [{ id: "51", value: "Treatment planning" }];
    fireEvent.click(byId("withdrawConsultation-41"));
    await waitFor(() =>
      expect(byId("consultationWithdrawConfirm-41")).not.toBeNull(),
    );
    fireEvent.click(byId("consultationWithdrawConfirm-41"));
    await answer({ status: 409, conflict: "consultation" });

    expect(reasonReads()).toBe(caseFetchCount());
    await waitFor(() =>
      expect(reasonOptions()).not.toContain("Retired reason"),
    );
    expect(reasonOptions()).toContain("Treatment planning");
  });

  it("on a signed-out case the consulted pathologist can still record the outcome and nobody is offered Request second opinion", async () => {
    hasRole.mockReturnValue(true);
    servedCase = withConsultations(
      "COMPLETED",
      [awaitedRow({ consultedUserId: "1", consultedUser: "Sam Session" })],
      { takesConsultations: false },
    );
    renderCaseView();
    await loaded();

    expect(byId("requestConsultation")).toBeNull();
    expect(byId("withdrawConsultation-41")).toBeNull();
    expect(byId("recordOutcome-41")).toBeEnabled();

    fireEvent.click(byId("recordOutcome-41"));
    await waitFor(() =>
      expect(screen.getByTestId("consultationAnswer-41")).toBeInTheDocument(),
    );
    fireEvent.click(
      within(screen.getByTestId("consultationAnswer-41")).getByRole("radio", {
        name: messages["pathology.consultationOutcome.AGREE"],
      }),
    );
    fireEvent.click(byId("consultationAnswerConfirm-41"));

    const [url, body] = lastJsonPost();
    expect(url).toBe(CONSULTATIONS_URL + "/41/answer");
    expect(JSON.parse(body)).toMatchObject({ outcome: "AGREE" });
  });
});
