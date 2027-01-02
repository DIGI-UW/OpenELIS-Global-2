import React from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import CaseNonconformancePanel from "../CaseNonconformancePanel";
import MicrobiologyService from "../MicrobiologyService";
import { getFromOpenElisServer } from "../../utils/Utils";
vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});

const categories = [
  {
    id: "10",
    name: "Pre-analytical",
    types: [
      { id: "11", name: "Specimen lost" },
      { id: "12", name: "Incorrect container" },
    ],
  },
];

const renderPanel = (props = {}) => {
  const service = {
    getNceCategories: vi.fn().mockResolvedValue(categories),
    getNceReportingUnits: vi
      .fn()
      .mockResolvedValue([{ id: "7", value: "Microbiology" }]),
    getIsolateOptions: vi.fn().mockResolvedValue({
      referralOrganizations: [{ id: "4", value: "QMRL" }],
    }),
    reportCaseNonconformance: vi.fn().mockResolvedValue({
      nceNumber: "NCE-2026-00001",
      affectedCaseIds: ["case-1"],
    }),
  };
  const onComplete = vi.fn();
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseNonconformancePanel
        caseId="case-1"
        mode="report-nce"
        service={service}
        onComplete={onComplete}
        onCancel={vi.fn()}
        {...props}
      />
    </IntlProvider>,
  );
  return { service, onComplete };
};

const chooseReportingUnit = async (user, name) => {
  const unit = screen.getByRole("combobox", { name: /^Reporting unit/ });
  await user.type(unit, name.slice(0, 5).toLowerCase());
  await user.click(screen.getByRole("option", { name }));
};

describe("CaseNonconformancePanel", () => {
  it("marks the fields Report NCE needs and finds the reporting unit by typing", async () => {
    const user = userEvent.setup();
    renderPanel();

    const category = await screen.findByLabelText(/^Category/);
    expect(category).toHaveAttribute("aria-required", "true");
    expect(screen.getByLabelText(/^Description/)).toHaveAttribute(
      "aria-required",
      "true",
    );
    const unit = screen.getByRole("combobox", { name: /^Reporting unit/ });
    expect(unit).toHaveAttribute("aria-required", "true");
    expect(screen.getByText("Severity").parentElement).toHaveTextContent(
      "Severity *",
    );

    await user.type(unit, "MICRO");
    expect(screen.getAllByRole("option").map((o) => o.textContent)).toContain(
      "Microbiology",
    );
  });

  it("reports a case NCE through labeled Carbon controls", async () => {
    const user = userEvent.setup();
    const { service, onComplete } = renderPanel();

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await user.selectOptions(screen.getByLabelText("Type"), "12");
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(
      screen.getByLabelText(/^Description/),
      "Container arrived cracked",
    );
    await user.click(screen.getByRole("radio", { name: "Flag only" }));
    expect(
      screen.queryByText(messages["microbiology.nce.rejectTests.aliquots"]),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Report NCE" }));

    await waitFor(() =>
      expect(service.reportCaseNonconformance).toHaveBeenCalledWith("case-1", {
        categoryId: "10",
        typeId: "12",
        reportingUnitId: 7,
        severity: "MAJOR",
        title: "",
        description: "Container arrived cracked",
        immediateAction: "",
        disposition: "FLAG_ONLY",
        eventType: "NONCONFORMANCE",
      }),
    );
    expect(onComplete).toHaveBeenCalledWith({
      nceNumber: "NCE-2026-00001",
      affectedCaseIds: ["case-1"],
    });
  });

  it("finds the pre-analytical category and the specimen-lost type by key in any language", async () => {
    const french = [
      {
        id: "3",
        name: "Échantillon",
        displayKey: "nce.category.sample",
        types: [],
      },
      {
        id: "10",
        name: "Pré-analytique",
        displayKey: "nce.category.preanalytical",
        types: [
          { id: "12", name: "Contenant incorrect" },
          {
            id: "11",
            name: "Échantillon perdu",
            displayKey: "microbiology.uat.nce.specimenLost",
          },
        ],
      },
    ];
    renderPanel({
      service: {
        getNceCategories: vi.fn().mockResolvedValue(french),
        getNceReportingUnits: vi.fn().mockResolvedValue([]),
      },
    });
    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
  });

  it("presets the French specimen-lost type by its key", async () => {
    const french = [
      {
        id: "10",
        name: "Pré-analytique",
        displayKey: "nce.category.preanalytical",
        types: [
          {
            id: "11",
            name: "Échantillon perdu",
            displayKey: "microbiology.uat.nce.specimenLost",
          },
        ],
      },
    ];
    renderPanel({
      mode: "mark-lost",
      service: {
        getNceCategories: vi.fn().mockResolvedValue(french),
        getNceReportingUnits: vi.fn().mockResolvedValue([]),
      },
    });
    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    expect(screen.getByLabelText("Type")).toHaveValue("11");
  });

  it("presets specimen loss and rejects the shared specimen", async () => {
    const user = userEvent.setup();
    const { service } = renderPanel({ mode: "mark-lost" });

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    expect(screen.getByLabelText("Type")).toHaveValue("11");
    expect(
      screen.getByRole("radio", { name: "Reject affected tests" }),
    ).toBeChecked();
    expect(
      screen.getByText(messages["microbiology.nce.rejectTests.aliquots"]),
    ).toBeInTheDocument();
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(
      screen.getByLabelText(/^Description/),
      "Specimen cannot be located",
    );
    await user.click(screen.getByRole("button", { name: "Mark lost" }));

    await waitFor(() =>
      expect(service.reportCaseNonconformance).toHaveBeenCalledWith(
        "case-1",
        expect.objectContaining({
          categoryId: "10",
          typeId: "11",
          disposition: "REJECT_TEST",
          eventType: "SPECIMEN_LOST",
        }),
      ),
    );
  });

  it("creates a scoped AST retest from an NCE disposition", async () => {
    const user = userEvent.setup();
    const { service } = renderPanel({
      isolates: [{ id: "iso-1", isolateLabel: "ISO-1" }],
    });
    service.getAstRunsForIsolate = vi.fn().mockResolvedValue([
      {
        id: "run-1",
        status: "REVIEWED",
        technique: "VITEK_2",
        orderedAntibiotics: [{ antibioticId: "abx-2" }],
      },
    ]);
    service.getAntibiotics = vi
      .fn()
      .mockResolvedValue([{ id: "abx-2", label: "Meropenem" }]);

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await user.selectOptions(screen.getByLabelText("Type"), "12");
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(
      screen.getByLabelText(/^Description/),
      "Discordant carbapenem result",
    );
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    await user.selectOptions(
      await screen.findByLabelText("AST run to retest"),
      "run-1",
    );
    await user.click(screen.getByRole("radio", { name: "Single antibiotic" }));
    await user.selectOptions(
      screen.getByLabelText("Antibiotic to repeat"),
      "abx-2",
    );
    await user.click(screen.getByRole("button", { name: "Report NCE" }));

    await waitFor(() =>
      expect(service.reportCaseNonconformance).toHaveBeenCalledWith("case-1", {
        categoryId: "10",
        typeId: "12",
        reportingUnitId: 7,
        severity: "MAJOR",
        title: "",
        description: "Discordant carbapenem result",
        immediateAction: "",
        disposition: "RETEST",
        eventType: "NONCONFORMANCE",
        sourceAstRunId: "run-1",
        astTechnique: "VITEK_2",
        orderedAntibioticIds: ["abx-2"],
        performingLabId: "",
        referenceLabNumber: "",
      }),
    );
  });

  it("a retest starts at the laboratory its source run was done at", async () => {
    const user = userEvent.setup();
    const { service } = renderPanel({
      isolates: [{ id: "iso-1", isolateLabel: "ISO-1" }],
    });
    service.getAstRunsForIsolate = vi.fn().mockResolvedValue([
      {
        id: "run-1",
        status: "REVIEWED",
        technique: "VITEK_2",
        orderedAntibiotics: [],
        performingLabId: "4",
        referenceLabNumber: "QM-1",
      },
    ]);
    service.getAntibiotics = vi.fn().mockResolvedValue([]);

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(screen.getByLabelText(/^Description/), "Inoculum low");
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    await user.selectOptions(
      await screen.findByLabelText("AST run to retest"),
      "run-1",
    );
    expect(
      screen.getByLabelText(messages["order.tests.testedElsewhere.lab"]),
    ).toHaveValue("4");
    await user.click(screen.getByRole("button", { name: "Report NCE" }));

    await waitFor(() =>
      expect(service.reportCaseNonconformance).toHaveBeenCalledWith(
        "case-1",
        expect.objectContaining({
          disposition: "RETEST",
          performingLabId: "4",
          referenceLabNumber: "QM-1",
        }),
      ),
    );
  });

  it("stays open and says why when the server refuses a retest", async () => {
    const user = userEvent.setup();
    const { service, onComplete } = renderPanel({
      isolates: [{ id: "iso-1", isolateLabel: "ISO-1" }],
    });
    service.getAstRunsForIsolate = vi.fn().mockResolvedValue([
      {
        id: "run-1",
        status: "REVIEWED",
        technique: "VITEK_2",
        orderedAntibiotics: [],
        performingLabId: "9",
      },
    ]);
    service.getAntibiotics = vi.fn().mockResolvedValue([]);
    service.reportCaseNonconformance.mockResolvedValue({
      status: 400,
      error: "MICROBIOLOGY_VALIDATION_ERROR",
      message: "MICROBIOLOGY_PERFORMING_LAB",
    });

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(screen.getByLabelText(/^Description/), "Inoculum low");
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    await user.selectOptions(
      await screen.findByLabelText("AST run to retest"),
      "run-1",
    );
    await user.click(screen.getByRole("button", { name: "Report NCE" }));

    expect(
      await screen.findByText(
        messages["microbiology.m6.error.MICROBIOLOGY_PERFORMING_LAB"],
      ),
    ).toBeInTheDocument();
    expect(onComplete).not.toHaveBeenCalled();
  });

  it("stays open with the general message when the server refuses a specimen loss", async () => {
    const user = userEvent.setup();
    const { service, onComplete } = renderPanel({ mode: "mark-lost" });
    service.reportCaseNonconformance.mockResolvedValue({
      status: 409,
      message: "SPECIMEN_ALREADY_REJECTED",
    });

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(
      screen.getByLabelText(/^Description/),
      "Specimen cannot be located",
    );
    await user.click(screen.getByRole("button", { name: "Mark lost" }));

    expect(
      await screen.findByText(messages["microbiology.nce.submitError"]),
    ).toBeInTheDocument();
    expect(onComplete).not.toHaveBeenCalled();
  });

  it.each([
    [
      "FINAL_CASE_LOCKED",
      "This case has a released final report. Open an amendment before changing it.",
    ],
    [
      "TERMINAL_CASE_LOCKED",
      "This case was rejected, cancelled or its specimen was lost, so it is closed.",
    ],
  ])(
    "says why a locked case cannot be marked lost (%s)",
    async (message, text) => {
      const user = userEvent.setup();
      const { service, onComplete } = renderPanel({ mode: "mark-lost" });
      service.reportCaseNonconformance.mockResolvedValue({
        status: 409,
        message,
      });

      expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
      await chooseReportingUnit(user, "Microbiology");
      await user.click(screen.getByRole("radio", { name: "Major" }));
      await user.type(screen.getByLabelText(/^Description/), "Lost in transit");
      await user.click(screen.getByRole("button", { name: "Mark lost" }));

      expect(await screen.findByText(text)).toBeInTheDocument();
      expect(onComplete).not.toHaveBeenCalled();
    },
  );

  it("says the specimen is not collected yet when it cannot be marked lost for that reason", async () => {
    const user = userEvent.setup();
    const { service, onComplete } = renderPanel({ mode: "mark-lost" });
    service.reportCaseNonconformance.mockResolvedValue({
      status: 400,
      error: "MICROBIOLOGY_VALIDATION_ERROR",
      message: "MICROBIOLOGY_SPECIMEN_NOT_COLLECTED",
    });

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await chooseReportingUnit(user, "Microbiology");
    await user.click(screen.getByRole("radio", { name: "Major" }));
    await user.type(screen.getByLabelText(/^Description/), "Never arrived");
    await user.click(screen.getByRole("button", { name: "Mark lost" }));

    expect(
      await screen.findByText(
        "The specimen has not been collected yet. Record its collection first.",
      ),
    ).toBeInTheDocument();
    expect(onComplete).not.toHaveBeenCalled();
  });

  it("offers the reviewed runs to retest when the laboratory list cannot be loaded", async () => {
    const user = userEvent.setup();
    const { service } = renderPanel({
      isolates: [{ id: "iso-1", isolateLabel: "ISO-1" }],
    });
    service.getIsolateOptions = vi.fn().mockRejectedValue(new Error("down"));
    service.getAstRunsForIsolate = vi.fn().mockResolvedValue([
      {
        id: "run-1",
        status: "REVIEWED",
        technique: "VITEK_2",
        orderedAntibiotics: [],
      },
    ]);
    service.getAntibiotics = vi.fn().mockResolvedValue([]);

    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    await user.selectOptions(
      await screen.findByLabelText("AST run to retest"),
      "run-1",
    );
    expect(
      screen.queryByText(messages["microbiology.nce.retestLoadError"]),
    ).toBeNull();
  });

  it("names a missing specimen-lost configuration instead of guessing", async () => {
    const service = {
      getNceCategories: vi
        .fn()
        .mockResolvedValue([{ id: "10", name: "Pre-analytical", types: [] }]),
      getNceReportingUnits: vi.fn().mockResolvedValue([]),
      reportCaseNonconformance: vi.fn(),
    };

    renderPanel({ mode: "mark-lost", service });

    expect(
      await screen.findByText(
        "The active NCE configuration does not include a Specimen lost type.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Mark lost" })).toBeDisabled();
  });
});
it("keeps Report NCE disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    renderPanel();
    expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
    expect(screen.getByRole("button", { name: "Report NCE" })).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});

it("says the NCE categories could not be loaded when the server gives no answer", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(undefined),
  );
  try {
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseNonconformancePanel
          caseId="case-1"
          mode="report-nce"
          service={MicrobiologyService}
          onComplete={vi.fn()}
          onCancel={vi.fn()}
        />
      </IntlProvider>,
    );
    expect(
      await screen.findByText(
        messages["microbiology.nce.configurationLoadError"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(messages["microbiology.case.loadError"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["microbiology.nce.errorTitle"]),
    ).toBeNull();
  } finally {
    getFromOpenElisServer.mockReset();
  }
});

it("says the reviewed AST runs could not be loaded instead of offering none", async () => {
  const user = userEvent.setup();
  const { service } = renderPanel({
    isolates: [{ id: "iso-1", isolateLabel: "ISO-1" }],
  });
  service.getAstRunsForIsolate = MicrobiologyService.getAstRunsForIsolate;
  service.getAntibiotics = MicrobiologyService.getAntibiotics;
  expect(await screen.findByLabelText(/^Category/)).toHaveValue("10");
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(undefined),
  );
  try {
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    expect(
      await screen.findByText(messages["microbiology.nce.retestLoadError"]),
    ).toBeInTheDocument();
    expect(
      screen.getByText(messages["microbiology.case.loadError"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["microbiology.nce.errorTitle"]),
    ).toBeNull();
    getFromOpenElisServer.mockImplementation((url, callback) => callback([]));
    await user.click(screen.getByRole("radio", { name: "Flag only" }));
    expect(
      screen.queryByText(messages["microbiology.nce.retestLoadError"]),
    ).toBeNull();
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    await waitFor(() =>
      expect(
        screen.queryByText(messages["microbiology.nce.retestLoadError"]),
      ).toBeNull(),
    );
    expect(
      screen.queryByText(messages["microbiology.case.loadError"]),
    ).toBeNull();
  } finally {
    getFromOpenElisServer.mockReset();
  }
});

it("keeps the configuration load error beside the retest one and after it clears", async () => {
  const user = userEvent.setup();
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(undefined),
  );
  try {
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseNonconformancePanel
          caseId="case-1"
          mode="report-nce"
          service={MicrobiologyService}
          isolates={[{ id: "iso-1", isolateLabel: "ISO-1" }]}
          onComplete={vi.fn()}
          onCancel={vi.fn()}
        />
      </IntlProvider>,
    );
    const configuration = messages["microbiology.nce.configurationLoadError"];
    const retest = messages["microbiology.nce.retestLoadError"];
    expect(await screen.findByText(configuration)).toBeInTheDocument();
    await user.click(screen.getByRole("radio", { name: "Retest AST" }));
    expect(await screen.findByText(retest)).toBeInTheDocument();
    expect(screen.getByText(configuration)).toBeInTheDocument();
    await user.click(screen.getByRole("radio", { name: "Flag only" }));
    await waitFor(() => expect(screen.queryByText(retest)).toBeNull());
    expect(screen.getByText(configuration)).toBeInTheDocument();
  } finally {
    getFromOpenElisServer.mockReset();
  }
});
