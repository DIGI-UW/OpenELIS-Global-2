import { vi } from "vitest";
import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { Router } from "react-router-dom";
import { createMemoryHistory } from "history";
import CaseViewShell from "../CaseViewShell";
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";
import { getFromOpenElisServer } from "../../utils/Utils";
import { loadLabClock, resetLabClock } from "../../utils/labClock";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});

const baseline = {
  id: "case-1",
  accessionNumber: "M9-001",
  domain: "CLINICAL",
  status: "ACTIVE",
  stage: "RECEIVED",
  finalReleaseState: "NOT_RELEASED",
  priority: "ROUTINE",
  canWrite: true,
  canValidate: true,
  canAmend: true,
  labUnit: "Culture lab",
  labUnitId: "10",
  culturePurpose: "DIAGNOSTIC",
  purposes: [{ code: "DIAGNOSTIC" }, { code: "SCREENING" }],
  programs: [],
  samples: [],
  relatedCases: [],
  requiredClinicalFields: ["patientOrigin"],
  orderDetail: {
    patientOrigin: "",
    culturePurpose: "DIAGNOSTIC",
    admissionDate: null,
    clinicalHistory: null,
    numberOfSets: null,
    antibioticExposure: false,
  },
};
const report = {
  initial: [],
  additional: [],
  cultures: [],
  isolates: [],
  notes: [],
  classification: "NOT_APPLICABLE",
  validatedResults: 0,
};
const setup = (search = "", changes = {}) => {
  let saved = { ...baseline, ...changes };
  const service = {
    getCase: vi.fn().mockImplementation(() => Promise.resolve(saved)),
    getTests: vi.fn().mockResolvedValue([]),
    getTimeline: vi.fn().mockResolvedValue([]),
    getIncoming: vi.fn().mockResolvedValue(changes.incoming || []),
    getPatientOrigins: vi.fn().mockResolvedValue({
      options: [{ code: "INPATIENT", label: "Inpatient" }],
    }),
    saveOrderDetail: vi.fn().mockImplementation((id, fields) => {
      saved = { ...saved, orderDetail: fields };
      return Promise.resolve({ orderDetail: fields });
    }),
    getReport: vi.fn().mockResolvedValue(report),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockImplementation(() =>
      Promise.resolve({
        blockers: saved.orderDetail.patientOrigin
          ? []
          : ["CLINICAL_FIELD_REQUIRED:patientOrigin"],
        finalReleaseReady: false,
      }),
    ),
    getCaseAmendments: vi.fn().mockResolvedValue([]),
    getCaseReportVersions: vi.fn().mockResolvedValue([]),
    openCaseAmendment: vi.fn().mockImplementation(() => {
      saved = {
        ...saved,
        canWrite: true,
        canValidate: true,
        finalReleaseState: "AMENDMENT_IN_PROGRESS",
        amendmentOpen: true,
      };
      return Promise.resolve({ id: "amendment-1" });
    }),
    getCultures: vi.fn().mockResolvedValue([]),
    getCultureOptions: vi.fn().mockResolvedValue({ sources: [], media: [] }),
    getCriticalCommunications: vi.fn().mockResolvedValue([]),
  };
  const history = createMemoryHistory({
    initialEntries: [`/Microbiology/cases/case-1${search}`],
  });
  render(
    <ConfigurationContext.Provider
      value={{
        configurationProperties: {
          DEFAULT_DATE_LOCALE: changes.dateLocale || "en-US",
        },
      }}
    >
      <IntlProvider locale="en" messages={messages}>
        <Router history={history}>
          <CaseViewShell caseId="case-1" service={service} />
        </Router>
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );
  return { service, history };
};

describe("canonical case workspace", () => {
  test("says the Program is not set when the case has none", async () => {
    setup();
    expect(await screen.findByText("Program not set")).toBeInTheDocument();
  });
  test("sums up set-collected bottles in the header with their sites", async () => {
    const bottle = (id, cultureSetNumber, bodySite) => ({
      id,
      label: `M9-001-${id}`,
      specimenType: "Blood",
      bodySite,
      collectedInSets: true,
      cultureSetNumber,
    });
    setup("", {
      samples: [
        bottle("1", 1, "Left arm"),
        bottle("2", 1, "Left arm"),
        bottle("3", 2, "Right arm"),
        bottle("4", 2, "Right arm"),
      ],
    });
    const sets = await screen.findByRole("region", { name: "Culture sets" });
    expect(sets).toHaveTextContent("2 sets, 4 bottles");
    expect(sets).toHaveTextContent("Set 1: Left arm");
    expect(sets).toHaveTextContent("Set 2: Right arm");
  });
  test("names the case's Program instead of the not-set text", async () => {
    setup("", {
      programId: "7",
      programs: [{ id: "7", value: "Bacteriology" }],
    });
    expect(await screen.findAllByText("Bacteriology")).not.toHaveLength(0);
    expect(screen.queryByText("Program not set")).not.toBeInTheDocument();
  });
  test("shows the date of birth in the site's date format", async () => {
    setup("", {
      dateLocale: "fr-FR",
      patientName: "Demo Sepsis",
      birthDate: "1968-03-12T12:00:00Z",
    });
    expect(
      await screen.findByText(/Date of birth: 12\/03\/1968/),
    ).toBeInTheDocument();
  });
  test("shows the specimen collection time in the site's date format", async () => {
    getFromOpenElisServer.mockImplementationOnce((url, callback) =>
      callback({ timezone: "Pacific/Kiritimati" }),
    );
    await loadLabClock();
    try {
      setup("?section=case-info", {
        dateLocale: "fr-FR",
        samples: [
          {
            id: "s1",
            accessionNumber: "M9-001-1",
            bodySite: "Blood",
            collectionDate: "2026-11-05T08:27:00Z",
          },
        ],
      });
      expect(
        await screen.findByText("05/11/2026 22:27 GMT+14"),
      ).toBeInTheDocument();
    } finally {
      resetLabClock();
    }
  });
  test.each([
    "",
    "?view=workbench",
    "?section=order-detail",
    "?grain=cultures&section=case-info",
  ])("exposes the same missing clinical fields at %s", async (search) => {
    setup(search);
    expect(await screen.findByLabelText("Patient origin")).toHaveValue("");
    expect(screen.getByLabelText("Clinical history")).toHaveValue("");
    expect(screen.getByLabelText("Culture purpose")).toHaveValue("DIAGNOSTIC");
    expect(
      screen.getByText(/Required before final release: Patient origin/),
    ).toBeInTheDocument();
    expect(screen.queryByText("Case info Complete")).not.toBeInTheDocument();
  });
  test("links a missing-field blocker to the editor and clears it after saving", async () => {
    const { service } = setup("?section=reports");
    const blocker = await screen.findByRole("link", { name: /Patient origin/ });
    fireEvent.click(blocker);
    expect(document.activeElement).toHaveAttribute("id", "case-information");
    fireEvent.change(screen.getByLabelText("Patient origin"), {
      target: { value: "INPATIENT" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save order detail" }));
    await waitFor(() =>
      expect(service.saveOrderDetail).toHaveBeenCalledWith(
        "case-1",
        expect.objectContaining({
          patientOrigin: "INPATIENT",
          admissionDate: null,
          culturePurpose: "DIAGNOSTIC",
        }),
      ),
    );
    fireEvent.click(document.querySelector("#case-scope-REPORT button"));
    await waitFor(() =>
      expect(
        screen.queryByRole("link", { name: /Patient origin/ }),
      ).not.toBeInTheDocument(),
    );
    await waitFor(() =>
      expect(screen.getByLabelText("Patient origin")).toHaveValue("INPATIENT"),
    );
  });
  test("announces waiting incoming results before the clinical fields", async () => {
    const { history } = setup("", {
      incoming: [
        { id: "pending", state: "WAITING" },
        { id: "placed", state: "PLACED" },
      ],
    });
    const pending = await screen.findByRole("status");
    expect(pending).toHaveTextContent("1");
    expect(
      pending.compareDocumentPosition(screen.getByLabelText("Patient origin")) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["microbiology.incoming.open"],
      }),
    );
    expect(history.location.search).toContain("scope=INCOMING");
  });
  test("outside-unit direct links expose context without mutation controls", async () => {
    setup("?view=workbench", {
      canWrite: false,
      canValidate: false,
      canAmend: false,
      readOnlyAccess: true,
    });
    expect(await screen.findByLabelText("Patient origin")).toBeDisabled();
    expect(
      screen.queryByRole("button", { name: "Save order detail" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Transfer case" }),
    ).not.toBeInTheDocument();
  });
  test("opens a reasoned amendment from the ordinary final case", async () => {
    const { service } = setup("", {
      canWrite: false,
      canValidate: false,
      finalReleaseState: "FINAL_RELEASED",
      stage: "FINAL_RELEASED",
    });
    expect(await screen.findByLabelText("Patient origin")).toBeDisabled();
    fireEvent.click(document.querySelector("#case-scope-AMENDMENT button"));
    fireEvent.change(
      screen.getByLabelText(messages["microbiology.amendment.reason"]),
      { target: { value: "Correct identification" } },
    );
    fireEvent.click(
      within(screen.getByTestId("microbiology-amendment-card")).getByRole(
        "button",
        { name: messages["microbiology.amendment.open"] },
      ),
    );
    await waitFor(() =>
      expect(service.openCaseAmendment).toHaveBeenCalledWith("case-1", {
        reason: "Correct identification",
      }),
    );
    await waitFor(() =>
      expect(screen.getByLabelText("Patient origin")).not.toBeDisabled(),
    );
  });
  test("keeps the culture section and lab filter when entering from the bench", async () => {
    const { history } = setup("?grain=bench&labUnitId=10&q=M9&scope=CULTURE");
    await waitFor(() =>
      expect(
        document.querySelector("#case-scope-CULTURE button"),
      ).toHaveAttribute("aria-expanded", "true"),
    );
    fireEvent.click(
      screen.getByRole("link", { name: "Microbiology worklist" }),
    );
    expect(history.location.search).toContain("labUnitId=10");
    expect(history.location.search).toContain("q=M9");
  });
  test.each([
    ["Log critical notification", "Critical communication"],
    ["Open amendment", "Amendments"],
  ])(
    "%s from the case actions scrolls to and focuses its section",
    async (item, section) => {
      const scroll = vi.spyOn(Element.prototype, "scrollIntoView");
      setup("", { finalReleaseState: "FINAL_RELEASED" });
      await userEvent.click(
        await screen.findByRole("button", { name: "Case actions" }),
      );
      await userEvent.click(await screen.findByText(item));
      const heading = await screen.findByRole("button", {
        name: section,
        expanded: true,
      });
      await waitFor(() => expect(heading).toHaveFocus());
      expect(scroll.mock.contexts).toContain(heading);
      scroll.mockRestore();
    },
  );
  test("arriving from the cultures worklist brings the culture section into view", async () => {
    const scroll = vi.spyOn(Element.prototype, "scrollIntoView");
    setup("?grain=cultures");
    const heading = await waitFor(() => {
      const button = document.querySelector("#case-scope-CULTURE button");
      expect(button).toHaveAttribute("aria-expanded", "true");
      return button;
    });
    await waitFor(() => expect(heading).toHaveFocus());
    expect(scroll.mock.contexts).toContain(heading);
    scroll.mockRestore();
  });
  test("placing incoming results brings the incoming section into view", async () => {
    const scroll = vi.spyOn(Element.prototype, "scrollIntoView");
    setup("", { incoming: [{ id: "pending", state: "WAITING" }] });
    await userEvent.click(
      await screen.findByRole("button", {
        name: messages["microbiology.incoming.open"],
      }),
    );
    const heading = await screen.findByRole("button", {
      name: "Incoming results",
      expanded: true,
    });
    await waitFor(() => expect(heading).toHaveFocus());
    expect(scroll.mock.contexts).toContain(heading);
    scroll.mockRestore();
  });
  test("keeps the case information saves disabled while the browser is offline", async () => {
    const onLine = vi
      .spyOn(window.navigator, "onLine", "get")
      .mockReturnValue(false);
    try {
      setup();
      expect(
        await screen.findByRole("button", { name: "Save order detail" }),
      ).toBeDisabled();
      expect(
        screen.getByRole("button", { name: "Save", exact: true }),
      ).toBeDisabled();
    } finally {
      onLine.mockRestore();
    }
  });
});
