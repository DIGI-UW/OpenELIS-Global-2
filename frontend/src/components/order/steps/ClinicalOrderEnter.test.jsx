import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";

const { orderContextValue, programSectionProps, configurationValue } =
  vi.hoisted(() => ({
    configurationValue: { configurationProperties: {} },
    orderContextValue: {
      orderData: {
        patientProperties: {
          lastName: "Ada",
          nationalId: "NID-1240",
          gender: "F",
          birthDateForDisplay: "01/02/1990",
        },
        sampleOrderItems: {
          environmentalFields: { workflowType: "clinical" },
        },
      },
      setOrderData: vi.fn(),
      seedOrderData: vi.fn(),
      samples: [
        {
          sampleTypeId: "blood",
          tests: [
            {
              id: "test-1",
            },
          ],
        },
      ],
      setSamples: vi.fn(),
      labNumber: "LAB-1",
      isSubmitting: false,
      saveStatus: "saved",
      error: null,
      fieldErrors: {},
      saveOrderEntry: vi.fn(),
      markStepComplete: vi.fn(),
      isReadOnly: false,
      isEditMode: false,
      resetOrder: vi.fn(),
      stagedAttachments: [],
      setStagedAttachments: vi.fn(),
      attachmentsVersion: 0,
      orderSession: "session-1",
      externalOrder: null,
      keepExternalOrder: vi.fn(),
    },
    programSectionProps: vi.fn(),
  }));

const currentLocation = { pathname: "/order/clinical/enter", search: "" };
const { historyPush } = vi.hoisted(() => ({ historyPush: vi.fn() }));
vi.mock("react-router-dom", () => ({
  useHistory: () => ({ push: historyPush, replace: vi.fn() }),
  useLocation: () => currentLocation,
}));

vi.mock("../OrderContext", () => ({
  useOrderContext: () => orderContextValue,
  sampleObject: { sampleTypeId: "", tests: [], panels: [] },
  SaveStatus: {
    SAVED: "saved",
    SAVING: "saving",
    ERROR: "error",
    UNSAVED: "unsaved",
  },
}));

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification: vi.fn(),
  }),
  ConfigurationContext: React.createContext(configurationValue),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { error: "error", success: "success" },
}));

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

const { externalOrderApi } = vi.hoisted(() => ({
  externalOrderApi: {
    fetchExternalOrder: vi.fn(),
    fetchPatientByGuid: vi.fn(),
    fetchSampleTypeTests: vi.fn(),
  },
}));
vi.mock("../api/externalOrderApi", () => externalOrderApi);

const layoutProps = vi.fn();
vi.mock("../OrderWorkflowLayout", () => ({
  default: (props) => {
    layoutProps(props);
    return (
      <div>
        {props.children}
        <button disabled={!props.canSave} onClick={props.onSave}>
          Save and exit
        </button>
        <button disabled={!props.canProceed} onClick={props.onSaveAndNext}>
          Save and next
        </button>
        <ul data-testid="to-continue">
          {(props.toContinue || []).map((item) => (
            <li key={item.id}>{item.label}</li>
          ))}
        </ul>
      </div>
    );
  },
}));

vi.mock("./sections/PatientSearchSection", () => ({
  default: () => null,
}));

vi.mock("./sections/ProgramSection", () => ({
  default: (props) => {
    programSectionProps(props);
    return <div data-testid="program-section" />;
  },
}));

vi.mock("./sections/ClinicalInfoSection", () => ({
  default: () => null,
}));

const requesterSectionProps = vi.fn();
vi.mock("./sections/RequesterSection", () => ({
  default: (props) => {
    requesterSectionProps(props);
    return null;
  },
}));

vi.mock("./sections/SampleTestSection", () => ({
  default: () => null,
}));

import ClinicalOrderEnter from "./ClinicalOrderEnter";
import { getFromOpenElisServer } from "../../utils/Utils";

describe("ClinicalOrderEnter", () => {
  beforeEach(() => {
    programSectionProps.mockClear();
  });

  // OGC-1266 FR-A7: the entry step has two levels of required. Save and
  // exit needs the save level; Save and next needs the complete level too,
  // and lists what is still missing with a link to each field.
  it("opens Save and exit on the save level and lists the rest to continue", () => {
    configurationValue.configurationProperties = { REQUESTER_REQUIRED: "true" };
    layoutProps.mockClear();
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(
      screen.getByRole("button", { name: "Save and next" }),
    ).toBeDisabled();
    expect(screen.getByTestId("to-continue")).toHaveTextContent(
      messages["order.continue.item.provider"],
    );
    expect(layoutProps).toHaveBeenLastCalledWith(
      expect.objectContaining({
        toContinue: [
          expect.objectContaining({
            id: "order.continue.item.provider",
            targetId: "providerName",
          }),
        ],
      }),
    );
  });

  it("marks the lab number and lists the rest when the server blocks the save", () => {
    orderContextValue.saveStatus = "error";
    orderContextValue.error = "sampleOrderItems.labNo: must not be blank";
    orderContextValue.fieldErrors = {
      "sampleOrderItems.labNo": "must not be blank",
      "sampleOrderItems.receivedDateForDisplay": "invalid date",
    };
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

    expect(screen.getByRole("textbox", { name: /Lab Number/ })).toBeInvalid();
    expect(screen.getByText("must not be blank")).toBeInTheDocument();
    expect(screen.getByText("The order was not saved")).toBeInTheDocument();
    expect(
      screen.getByText("sampleOrderItems.receivedDateForDisplay: invalid date"),
    ).toBeInTheDocument();

    orderContextValue.saveStatus = "saved";
    orderContextValue.error = null;
    orderContextValue.fieldErrors = {};
  });
});

describe("ClinicalOrderEnter required-field configuration", () => {
  const renderEnter = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

  beforeEach(() => {
    requesterSectionProps.mockClear();
    configurationValue.configurationProperties = {};
    orderContextValue.isSubmitting = false;
    orderContextValue.saveStatus = "saved";
    orderContextValue.error = null;
    orderContextValue.fieldErrors = {};
    orderContextValue.orderData = {
      patientProperties: {
        lastName: "Ada",
        nationalId: "NID-1240",
        gender: "F",
        birthDateForDisplay: "01/02/1990",
      },
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
  });

  // OGC-1201 K: the provider never appeared in the save gate, and
  // ClinicalOrderEnter never read the configuration at all.
  //
  // The site setting only ever marked the field — that is all it does in the
  // legacy screen it was written for, and no server validation reads it — so
  // it drives the asterisk, not the gate. Turning it into a gate blocks every
  // order on the profiles that set it, which is not what it has ever meant.
  it("does not hold either save on the site marker setting", () => {
    configurationValue.configurationProperties = {
      SampleEntryReferralSiteNameRequired: "true",
    };
    renderEnter();

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Save and next" })).toBeEnabled();
    expect(screen.getByTestId("to-continue")).toBeEmptyDOMElement();
  });

  it("holds Save and next, not the save, when the deployment requires a requester", () => {
    configurationValue.configurationProperties = { REQUESTER_REQUIRED: "true" };
    renderEnter();

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(
      screen.getByRole("button", { name: "Save and next" }),
    ).toBeDisabled();
  });

  it("opens Prepare Samples on the saved order's lab number, so a reload or a language switch keeps the order (OGC-1443)", async () => {
    configurationValue.configurationProperties = {};
    historyPush.mockClear();
    const contextLab = orderContextValue.labNumber;
    orderContextValue.labNumber = null;
    orderContextValue.orderData.sampleOrderItems.labNo = "DEV01260000000001420";
    orderContextValue.saveOrderEntry.mockResolvedValue(undefined);
    try {
      renderEnter();
      fireEvent.click(screen.getByRole("button", { name: "Save and next" }));

      await waitFor(() =>
        expect(historyPush).toHaveBeenCalledWith(
          "/order/clinical/collect?order=DEV01260000000001420",
        ),
      );
    } finally {
      orderContextValue.labNumber = contextLab;
      delete orderContextValue.orderData.sampleOrderItems.labNo;
    }
  });

  it("holds Save and next, not the save, while a sample has no tests, naming the sample (OGC-1443)", () => {
    configurationValue.configurationProperties = {};
    const before = orderContextValue.samples;
    orderContextValue.samples = [
      before[0],
      { sampleTypeId: "urine", tests: [], panels: [] },
    ];
    try {
      renderEnter();

      expect(
        screen.getByRole("button", { name: "Save and exit" }),
      ).toBeEnabled();
      expect(
        screen.getByRole("button", { name: "Save and next" }),
      ).toBeDisabled();
      expect(screen.getByTestId("to-continue")).toHaveTextContent(
        "Sample 2: choose at least one test",
      );
    } finally {
      orderContextValue.samples = before;
    }
  });

  it("leaves both saves open when the deployment requires neither", () => {
    renderEnter();

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Save and next" })).toBeEnabled();
    expect(screen.getByTestId("to-continue")).toBeEmptyDOMElement();
  });

  it("marks the required fields so the user can see them", () => {
    configurationValue.configurationProperties = {
      SampleEntryReferralSiteNameRequired: "true",
      REQUESTER_REQUIRED: "true",
    };
    renderEnter();

    expect(requesterSectionProps).toHaveBeenCalledWith(
      expect.objectContaining({ siteRequired: true, providerRequired: true }),
    );
  });

  // OGC-1240: the server refuses a patient missing a field the deployment
  // requires, so the gate names it before the save instead of a silent 400.
  it("holds both saves until the patient has the National ID the deployment requires, naming it", () => {
    orderContextValue.orderData = {
      patientProperties: {
        lastName: "Ada",
        gender: "F",
        birthDateForDisplay: "01/02/1990",
      },
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
    renderEnter();

    expect(
      screen.getByRole("button", { name: "Save and exit" }),
    ).toBeDisabled();
    expect(
      screen.getByRole("button", { name: "Save and next" }),
    ).toBeDisabled();
    expect(screen.getByTestId("to-continue")).toHaveTextContent(
      "Enter the patient's National ID",
    );
  });

  it("does not ask for a National ID when the deployment turns it off", () => {
    configurationValue.configurationProperties = {
      PATIENT_NATIONAL_ID_REQUIRED: "false",
    };
    orderContextValue.orderData = {
      patientProperties: {
        lastName: "Ada",
        gender: "F",
        birthDateForDisplay: "01/02/1990",
      },
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
    renderEnter();

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(screen.getByTestId("to-continue")).toBeEmptyDOMElement();
  });

  it("names the patient's sex and date of birth when the deployment requires them", () => {
    orderContextValue.orderData = {
      patientProperties: { lastName: "Ada", nationalId: "NID-1240" },
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
    renderEnter();

    const toContinue = screen.getByTestId("to-continue");
    expect(toContinue).toHaveTextContent("Choose the patient's sex");
    expect(toContinue).toHaveTextContent("Enter the patient's date of birth");
  });

  it("asks nothing of a patient on an order declared to have none", () => {
    orderContextValue.orderData = {
      patientProperties: {},
      sampleOrderItems: {
        noPatientOverride: true,
        environmentalFields: { workflowType: "clinical" },
      },
    };
    renderEnter();

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(screen.getByTestId("to-continue")).not.toHaveTextContent(
      "National ID",
    );
  });

  // OGC-1239: a patient on the order wins over the no-patient tick, as the
  // form says, and the save stores that patient, so it must be complete.
  it("asks for the required fields of a patient on the order even with no patient ticked", () => {
    orderContextValue.orderData = {
      patientProperties: { lastName: "Ada" },
      sampleOrderItems: {
        noPatientOverride: true,
        environmentalFields: { workflowType: "clinical" },
      },
    };
    renderEnter();

    expect(screen.getByTestId("to-continue")).toHaveTextContent("National ID");
    expect(
      screen.getByRole("button", { name: "Save and exit" }),
    ).toBeDisabled();
  });

  // PatientRequired is TRUE in DefaultFormFields and every shipped profile,
  // so an absent value must not read as "patient optional".
  it("requires a patient unless the deployment turns it off", () => {
    orderContextValue.orderData = {
      patientProperties: {},
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
    renderEnter();
    expect(
      screen.getByRole("button", { name: "Save and exit" }),
    ).toBeDisabled();
    expect(screen.getByTestId("to-continue")).toHaveTextContent(
      messages["order.continue.item.patient"],
    );
  });

  // OGC-1239: the EQA panel receipt moved here from the retired Add Order
  // screen, and the receipt service refuses a damaged panel with no note.
  const eqaOrder = (receipt) => ({
    patientProperties: {},
    sampleOrderItems: {
      isEQASample: true,
      noPatientOverride: true,
      noPatientReasonCode: "EQA",
      eqaProgramId: "7",
      environmentalFields: { workflowType: "clinical" },
      ...receipt,
    },
  });

  it("holds both saves while an EQA panel marked not intact has no note, naming it", () => {
    orderContextValue.orderData = eqaOrder({ eqaIntegrityOk: false });
    renderEnter();

    expect(
      screen.getByRole("button", { name: "Save and exit" }),
    ).toBeDisabled();
    expect(screen.getByTestId("to-continue")).toHaveTextContent(
      messages["order.continue.item.eqaReceiptNote"],
    );
  });

  it("saves an EQA panel marked not intact once the note says why", () => {
    orderContextValue.orderData = eqaOrder({
      eqaIntegrityOk: false,
      eqaIntegrityNotes: "Two vials cracked",
    });
    renderEnter();

    expect(screen.getByRole("button", { name: "Save and exit" })).toBeEnabled();
    expect(screen.getByTestId("to-continue")).toBeEmptyDOMElement();
  });

  it("warns when an EQA order's tests fall outside the enrolment", async () => {
    const samples = orderContextValue.samples;
    orderContextValue.samples = [
      { sampleTypeId: "blood", tests: [{ id: "5", name: "HIV-1 Viral Load" }] },
    ];
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/eqa/my-programs/7") {
        callback({ id: 7, tests: [{ id: "6" }], panels: [] });
      }
    });
    orderContextValue.orderData = eqaOrder({});
    try {
      renderEnter();

      expect(
        await screen.findByText(messages["eqa.order.coverage.title"]),
      ).toBeInTheDocument();
      expect(
        screen.getByText(/does not cover: HIV-1 Viral Load/),
      ).toBeVisible();
    } finally {
      orderContextValue.samples = samples;
      getFromOpenElisServer.mockReset();
    }
  });
});

// Found on the live walk: an untouched new order said "Unsaved changes" and
// asked before leaving, because the defaults the form sets for itself (the
// workflow type, the generated lab number) were recorded as the user's edits.
describe("ClinicalOrderEnter defaults on a new order", () => {
  beforeEach(() => {
    configurationValue.configurationProperties = {};
    orderContextValue.setOrderData = vi.fn();
    orderContextValue.seedOrderData = vi.fn();
    orderContextValue.labNumber = null;
    orderContextValue.orderData = {
      patientProperties: {},
      sampleOrderItems: {},
    };
  });

  afterEach(() => {
    orderContextValue.labNumber = "LAB-1";
    getFromOpenElisServer.mockReset();
  });

  it("seeds the workflow type and the generated lab number without marking the order dirty", () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.includes("SampleEntryGenerateScanProvider")) {
        callback({ status: 200, body: "DEV01260000000000001" });
      }
    });
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

    expect(orderContextValue.seedOrderData).toHaveBeenCalled();
    expect(orderContextValue.setOrderData).not.toHaveBeenCalled();
    const seeded = orderContextValue.seedOrderData.mock.calls
      .map(([value]) => value)
      .filter((value) => typeof value === "function")
      .reduce((data, update) => update(data), orderContextValue.orderData);
    expect(seeded.sampleOrderItems.environmentalFields.workflowType).toBe(
      "clinical",
    );
  });
});

describe("ClinicalOrderEnter EQA pre-set", () => {
  beforeEach(() => {
    configurationValue.configurationProperties = {};
    orderContextValue.seedOrderData = vi.fn();
    orderContextValue.orderData = {
      patientProperties: {},
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
  });

  afterEach(() => {
    currentLocation.search = "";
  });

  // OGC-1201 W: the EQA worklist used to push at the legacy screen with
  // ?isEQA=true. EQA is a control on the shared form now, and a caller can
  // pre-set it — which is what keeps the override a recorded decision rather
  // than something only a human click can produce.
  it("arrives with EQA and no-patient already declared", () => {
    currentLocation.search = "?eqa=true";
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

    const applied = orderContextValue.seedOrderData.mock.calls
      .map(([value]) => value)
      .filter((value) => typeof value === "function")
      .map((value) => value(orderContextValue.orderData))
      .find((next) => next.sampleOrderItems?.isEQASample);

    expect(applied).toBeDefined();
    expect(applied.sampleOrderItems).toEqual(
      expect.objectContaining({
        isEQASample: true,
        noPatientOverride: true,
        noPatientReasonCode: "EQA",
      }),
    );
  });

  it("sets the scheme and cycle of the panel My Cycles is receiving", async () => {
    currentLocation.search = "?eqa=true&cycleId=9";
    configurationValue.configurationProperties = {
      DEFAULT_DATE_LOCALE: "en-US",
    };
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/eqa/my-programs?active=true") {
        callback([{ id: 12, programName: "Haematology" }]);
      } else if (url === "/rest/eqa/my-programs/12/open-cycles") {
        callback([{ id: 9 }]);
      }
    });
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

    const presets = () =>
      orderContextValue.seedOrderData.mock.calls
        .map(([value]) => value)
        .filter((value) => typeof value === "function");
    const eqaOrder = {
      patientProperties: {},
      sampleOrderItems: { isEQASample: true },
    };
    await waitFor(() =>
      expect(
        presets()
          .map((update) => update(eqaOrder))
          .find((next) => next.sampleOrderItems?.eqaCycleId),
      ).toBeDefined(),
    );
    const cyclePreset = presets()
      .map((update) => update(eqaOrder))
      .find((next) => next.sampleOrderItems?.eqaCycleId);
    expect(cyclePreset.sampleOrderItems).toEqual(
      expect.objectContaining({ eqaProgramId: "12", eqaCycleId: "9" }),
    );
    const untickedOrder = { sampleOrderItems: { isEQASample: false } };
    expect(
      presets()
        .map((update) => update(untickedOrder))
        .some((next) => next.sampleOrderItems?.eqaCycleId),
    ).toBe(false);
    getFromOpenElisServer.mockReset();
  });

  it("presets the cycle's deadline in the site's date format once the site settings arrive", async () => {
    currentLocation.search = "?eqa=true&cycleId=9";
    orderContextValue.seedOrderData.mockClear();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/eqa/my-programs?active=true") {
        callback([{ id: 12, programName: "Haematology" }]);
      } else if (url === "/rest/eqa/my-programs/12/open-cycles") {
        callback([{ id: 9, deadline: "2026-12-27" }]);
      }
    });
    const page = (
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>
    );
    const { rerender } = render(page);
    configurationValue.configurationProperties = {
      DEFAULT_DATE_LOCALE: "fr-FR",
    };
    rerender(page);

    const eqaOrder = {
      patientProperties: {},
      sampleOrderItems: { isEQASample: true },
    };
    const deadlines = () =>
      orderContextValue.seedOrderData.mock.calls
        .map(([value]) => value)
        .filter((value) => typeof value === "function")
        .map((update) => update(eqaOrder).sampleOrderItems?.eqaDeadline)
        .filter(Boolean);
    await waitFor(() => expect(deadlines()).not.toEqual([]));
    expect(deadlines()).toEqual(["27/12/2026"]);
    getFromOpenElisServer.mockReset();
  });

  it("leaves an ordinary new order alone", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

    const applied = orderContextValue.seedOrderData.mock.calls
      .map(([value]) => value)
      .filter((value) => typeof value === "function")
      .map((value) => value(orderContextValue.orderData))
      .find((next) => next.sampleOrderItems?.isEQASample);

    expect(applied).toBeUndefined();
  });
});

// OGC-1239 A1: Incoming Orders opens an electronic order in the new order
// flow, which fills in what the order carries and leaves the save to the user.
describe("ClinicalOrderEnter opened from an electronic order", () => {
  const awaitingOrder = {
    fieldmessage: {
      message: "valid",
      formfield: {
        order: {
          patient: { guid: "guid-1" },
          requester: { firstName: "Grace", lastName: "Okello" },
          requestingOrg: "",
          location: "",
          sampleTypes: "",
          crosspanels: "",
          crosstests: {
            crosstest: {
              name: "HIV-1 Viral Load",
              crosssampletypes: {
                crosssampletype: [
                  { name: "Plasma", testid: 380, id: 3 },
                  { name: "Serum", testid: 380, id: 2 },
                ],
              },
            },
          },
        },
      },
    },
  };
  const generatorCalls = () =>
    getFromOpenElisServer.mock.calls.filter(([url]) =>
      url.includes("SampleEntryGenerateScanProvider"),
    );
  const renderStep = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

  beforeEach(() => {
    configurationValue.configurationProperties = {
      ACCEPT_EXTERNAL_ORDERS: "true",
      DEFAULT_DATE_LOCALE: "en-US",
    };
    orderContextValue.labNumber = null;
    orderContextValue.setSamples = vi.fn();
    orderContextValue.setOrderData = vi.fn();
    orderContextValue.orderData = {
      patientProperties: { lastName: "Ada", nationalId: "NID-1" },
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
    };
    externalOrderApi.fetchPatientByGuid.mockResolvedValue(null);
    getFromOpenElisServer.mockReset();
    requesterSectionProps.mockClear();
    layoutProps.mockClear();
  });

  afterEach(() => {
    currentLocation.search = "";
    orderContextValue.labNumber = "LAB-1";
    externalOrderApi.fetchExternalOrder.mockReset();
  });

  it("holds the form and both saves while the order loads", () => {
    currentLocation.search = "?externalOrder=ORD-1&labNo=DEV01";
    externalOrderApi.fetchExternalOrder.mockReturnValue(new Promise(() => {}));
    renderStep();

    expect(screen.getByText("Loading electronic order ORD-1...")).toBeVisible();
    expect(screen.queryByRole("textbox", { name: /Lab Number/ })).toBeNull();
    expect(requesterSectionProps).not.toHaveBeenCalled();
    expect(
      screen.getByRole("button", { name: "Save and exit" }),
    ).toBeDisabled();
    expect(
      screen.getByRole("button", { name: "Save and next" }),
    ).toBeDisabled();
  });

  it("keeps the lab number it came with and the order's own requester", async () => {
    currentLocation.search = "?externalOrder=ORD-1&labNo=DEV01";
    externalOrderApi.fetchExternalOrder.mockResolvedValue(awaitingOrder);
    renderStep();

    expect(await screen.findByText("Electronic order ORD-1")).toBeVisible();
    expect(generatorCalls()).toHaveLength(0);
    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: false }),
    );
    expect(
      screen.getByText(messages["order.externalOrder.patientNotFound"]),
    ).toBeVisible();
  });

  it("holds Save and next until the sample type of an awaiting test is chosen", async () => {
    currentLocation.search = "?externalOrder=ORD-1";
    externalOrderApi.fetchExternalOrder.mockResolvedValue(awaitingOrder);
    renderStep();

    const chooser = await screen.findByRole("combobox", {
      name: "Sample type for HIV-1 Viral Load",
    });
    expect(screen.getByTestId("to-continue")).toHaveTextContent(
      "Choose the sample type for HIV-1 Viral Load",
    );
    expect(
      screen.getByRole("button", { name: "Save and next" }),
    ).toBeDisabled();

    orderContextValue.setSamples.mockClear();
    await userEvent.click(chooser);
    await userEvent.click(screen.getByRole("option", { name: "Plasma" }));

    await waitFor(() =>
      expect(
        screen.queryByLabelText("Sample type for HIV-1 Viral Load"),
      ).toBeNull(),
    );
    const filed = orderContextValue.setSamples.mock.calls.at(-1)[0]([
      { index: 0, sampleTypeId: "", tests: [], panels: [] },
    ]);
    expect(filed[0]).toEqual(
      expect.objectContaining({
        sampleTypeId: "3",
        tests: [{ id: "380", name: "HIV-1 Viral Load" }],
      }),
    );
    expect(screen.getByTestId("to-continue")).not.toHaveTextContent(
      "Choose the sample type",
    );
  });

  it("says why nothing was filled in when the order cannot be found", async () => {
    currentLocation.search = "?externalOrder=ORD-404";
    externalOrderApi.fetchExternalOrder.mockResolvedValue({
      fieldmessage: {
        message: "Order not found for providers lab number.",
        formfield: "empty",
      },
    });
    renderStep();

    expect(
      await screen.findByText("Electronic order ORD-404 could not be loaded"),
    ).toBeVisible();
    expect(
      screen.getByText(/Order not found for providers lab number\./),
    ).toBeVisible();
    expect(screen.getByRole("textbox", { name: /Lab Number/ })).toBeVisible();
    expect(orderContextValue.setOrderData).not.toHaveBeenCalledWith(
      expect.any(Function),
    );
  });

  it("says the setting is off and opens an empty new order", () => {
    configurationValue.configurationProperties = {
      ACCEPT_EXTERNAL_ORDERS: "false",
      DEFAULT_DATE_LOCALE: "en-US",
    };
    currentLocation.search = "?externalOrder=ORD-1&labNo=DEV01";
    renderStep();

    expect(
      screen.getByText("Electronic order ORD-1 was not opened"),
    ).toBeVisible();
    expect(externalOrderApi.fetchExternalOrder).not.toHaveBeenCalled();
    expect(screen.getByRole("textbox", { name: /Lab Number/ })).toBeVisible();
    expect(generatorCalls()).toHaveLength(1);
    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: true }),
    );
  });
});

// OGC-1239 review: the step now mounts after an addressed order has loaded, so
// the remembered site and requester went onto an existing order with no site,
// and the next save stored them.
describe("ClinicalOrderEnter and the remembered site and requester", () => {
  const renderStep = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

  beforeEach(() => {
    configurationValue.configurationProperties = {
      DEFAULT_DATE_LOCALE: "en-US",
    };
    requesterSectionProps.mockClear();
  });

  afterEach(() => {
    currentLocation.search = "";
  });

  it("leaves an existing order's requester as it was saved", () => {
    currentLocation.search = "?order=DEV01260000000000631";
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: false }),
    );
  });

  it("offers the remembered site and requester to a new order", () => {
    renderStep();

    expect(requesterSectionProps).toHaveBeenLastCalledWith(
      expect.objectContaining({ restoreRemembered: true }),
    );
  });
});

describe("ClinicalOrderEnter patient messages (OGC-1506 FR-F1)", () => {
  const renderEnter = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <ClinicalOrderEnter />
      </IntlProvider>,
    );

  beforeEach(() => {
    configurationValue.configurationProperties = {};
    orderContextValue.setOrderData.mockClear();
    orderContextValue.samples = [
      {
        sampleTypeId: "blood",
        tests: [
          { id: "5", name: "Amylase" },
          { id: "6", name: "Urea" },
        ],
      },
    ];
    orderContextValue.orderData = {
      patientProperties: {
        lastName: "Ada",
        nationalId: "NID-1240",
        gender: "F",
        birthDateForDisplay: "01/02/1990",
        primaryPhone: "+256700000001",
      },
      sampleOrderItems: { environmentalFields: { workflowType: "clinical" } },
      patientMessageChoices: [{ testId: "6", sms: false, email: true }],
    };
  });

  afterEach(() => {
    orderContextValue.samples = [
      { sampleTypeId: "blood", tests: [{ id: "test-1" }] },
    ];
  });

  it("asks about the patient's messages for each test of a clinical order with a patient", async () => {
    renderEnter();

    expect(screen.getByTestId("patient-messages-section")).toBeInTheDocument();
    expect(screen.getByLabelText("Patient email, Urea")).toBeChecked();
    expect(screen.getByLabelText("Patient SMS, Amylase")).not.toBeChecked();

    await userEvent.click(screen.getByLabelText("Patient SMS, Amylase"));

    const update = orderContextValue.setOrderData.mock.calls.at(-1)[0];
    expect(update(orderContextValue.orderData).patientMessageChoices).toEqual([
      { testId: "6", sms: false, email: true },
      { testId: "5", sms: true, email: false, includeResult: false },
    ]);
  });

  it("does not ask for a proficiency sample", () => {
    orderContextValue.orderData.sampleOrderItems.isEQASample = true;
    renderEnter();

    expect(
      screen.queryByTestId("patient-messages-section"),
    ).not.toBeInTheDocument();
  });

  it("does not ask for an order taken without a patient", () => {
    orderContextValue.orderData = {
      patientProperties: {},
      sampleOrderItems: {
        environmentalFields: { workflowType: "clinical" },
        noPatientOverride: true,
      },
    };
    renderEnter();

    expect(
      screen.queryByTestId("patient-messages-section"),
    ).not.toBeInTheDocument();
  });

  it("does not ask before a test is picked", () => {
    orderContextValue.samples = [{ sampleTypeId: "blood", tests: [] }];
    renderEnter();

    expect(
      screen.queryByTestId("patient-messages-section"),
    ).not.toBeInTheDocument();
  });
});
