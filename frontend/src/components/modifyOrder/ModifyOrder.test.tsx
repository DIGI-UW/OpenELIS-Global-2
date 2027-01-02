import React from "react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { act, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import type { ModifyOrderForm } from "./types";

interface FormStepProps {
  orderFormValues: ModifyOrderForm;
  setOrderFormValues: (values: object) => void;
}

// ---------------------------------------------------------------------------
// OGC-1191 — Edit Order regressions.
//
//  B. loadOrderValues must NOT blank the loaded referringSiteName. It mutated
//     the payload's referringSiteName to "", leaving a required field empty in
//     form state while the AutoComplete still displayed it from referringSiteId.
//  D. The validation errors that gate Submit must be rendered — they were
//     computed and never shown, so a required field the user could not see left
//     Submit permanently disabled with no on-screen explanation.
//
// ModifyOrder is a self-contained container: it fetches the order on mount via
// getFromOpenElisServer(loadOrderValues). We mock the server layer (capturing
// that callback so the test supplies a payload) and the heavy children, then
// assert on the real ModifyOrder behaviour.
// ---------------------------------------------------------------------------

const { utilsMock, addNotification } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer:
      vi.fn<(url: string, callback: (response?: any) => void) => void>(),
    postToOpenElisServerFullResponse:
      vi.fn<
        (
          url: string,
          payload: string,
          callback: (response: any) => Promise<void>,
        ) => void
      >(),
  },
  addNotification: vi.fn(),
}));

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...utilsMock,
  resolveApiErrorMessage: (
    await importOriginal<typeof import("../utils/Utils")>()
  ).resolveApiErrorMessage,
}));

vi.mock("../layout/contexts", () => ({
  ConfigurationContext: React.createContext({
    configurationProperties: { REQUESTER_REQUIRED: "true" },
  }),
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification,
  }),
}));

vi.mock("../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error", warning: "warning" },
}));

vi.mock("../addOrder/AddOrder", () => ({ default: () => <div /> }));
vi.mock("./EditSample", () => ({ default: () => <div /> }));
vi.mock("./EditOrderEntryAdditionalQuestions", async () => {
  const { useEffect } = await vi.importActual<typeof import("react")>("react");
  /** Like the real step, it writes back the form it mounted with. */
  const ProgramStep = ({
    orderFormValues,
    setOrderFormValues,
  }: FormStepProps) => {
    useEffect(() => {
      setOrderFormValues({ ...orderFormValues });
    }, []);
    return <div />;
  };
  return { default: ProgramStep };
});
vi.mock("../addOrder/OrderSuccessMessage", async () => {
  const { useEffect } = await vi.importActual<typeof import("react")>("react");
  /** Like the real success step, it clears the form when it mounts. */
  const SuccessStep = ({ setOrderFormValues }: FormStepProps) => {
    useEffect(() => {
      setOrderFormValues({ sampleOrderItems: {} });
    }, []);
    return <div data-testid="order-saved" />;
  };
  return { default: SuccessStep };
});
vi.mock("../common/PatientHeader", () => ({
  default: ({
    noPatient,
  }: {
    noPatient?: { reasonCode: string; reason: string };
  }) => (
    <div data-testid="patient-header">
      {noPatient ? `${noPatient.reasonCode}:${noPatient.reason}` : ""}
    </div>
  ),
}));
vi.mock("../common/PageBreadCrumb", () => ({ default: () => <div /> }));
vi.mock("../addOrder/sampleObject", () => ({
  sampleObject: { tests: [], sampleXML: {} },
}));

import ModifyOrder, { nonClinicalEditPath } from "./ModifyOrder";

/** The order payload the SampleEdit GET returns, with a real referring site. */
const orderPayload = () => ({
  accessionNumber: "DEV01260000000000519",
  sampleOrderItems: {
    labNo: "DEV01260000000000519",
    referringSiteName: "QA_AUTO Referring Clinic",
    referringSiteId: "42",
    providerLastName: "",
    providerFirstName: "",
  },
});

/** Mount ModifyOrder; return a getter for the loadOrderValues callback. */
const mountAndCaptureLoad = () => {
  let loadCb: (response?: any) => void;
  utilsMock.getFromOpenElisServer.mockImplementation((url, cb) => {
    if (typeof url === "string" && url.includes("/rest/order/search")) {
      cb({ labNumber: "DEV01260000000000519", sampleOrderItems: {} });
    }
    if (typeof url === "string" && url.includes("/rest/SampleEdit")) {
      loadCb = cb;
    }
  });
  render(
    <IntlProvider locale="en" messages={messages}>
      <ModifyOrder />
    </IntlProvider>,
  );
  return () => loadCb;
};

describe("ModifyOrder — loaded referring site is preserved (OGC-1191 B)", () => {
  beforeEach(() => utilsMock.getFromOpenElisServer.mockReset());

  test("loadOrderValues does not blank the payload's referringSiteName", () => {
    const getLoad = mountAndCaptureLoad();
    const loadOrderValues = getLoad();
    expect(
      loadOrderValues,
      "mount fetch should register a callback",
    ).toBeTypeOf("function");

    const payload = orderPayload();
    loadOrderValues(payload);

    // The old code mutated this to "" in place; the required field must survive.
    expect(payload.sampleOrderItems.referringSiteName).toBe(
      "QA_AUTO Referring Clinic",
    );
  });
});

describe("ModifyOrder — gating validation errors are shown (OGC-1191 D)", () => {
  beforeEach(() => utilsMock.getFromOpenElisServer.mockReset());

  test("on the order step, a missing required field renders an error and disables Submit", async () => {
    const getLoad = mountAndCaptureLoad();
    // An order missing the required provider name — the state that used to
    // disable Submit with nothing on screen.
    getLoad()(orderPayload());

    // Advance Program -> Sample -> Order.
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /next/i }));

    const errorNodes = await screen.findAllByText(
      /Requester Last Name is required/i,
    );
    expect(errorNodes.length).toBeGreaterThan(0);
    expect(screen.getByRole("button", { name: /submit/i })).toBeDisabled();
  });
});

// ---------------------------------------------------------------------------
// OGC-1191 — after a successful reassignment the specimen carries its new
// accession, so the page URL must switch to the new Lab Number (the old one no
// longer exists). reflectReassignmentOnSuccess also moves sampleOrderItems.labNo
// to the new number, which is what OrderSuccessMessage prints labels from.
// ---------------------------------------------------------------------------
describe("ModifyOrder — successful reassignment switches to the new Lab Number (OGC-1191)", () => {
  beforeEach(() => {
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerFullResponse.mockReset();
  });

  const validReassignedPayload = () => ({
    accessionNumber: "OLD01260000000000001",
    newAccessionNumber: "NEW01260000000000009",
    sampleOrderItems: {
      labNo: "OLD01260000000000001",
      referringSiteName: "QA_AUTO Referring Clinic",
      referringSiteId: "42",
      providerLastName: "Doe",
      providerFirstName: "Jane",
    },
  });

  test("on a confirmed save, the URL accessionNumber becomes the new number", async () => {
    window.history.replaceState(
      null,
      "",
      "/ModifyOrder?accessionNumber=OLD01260000000000001",
    );

    let submitCallback!: (response: any) => Promise<void>;
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, cb) => {
        submitCallback = cb;
      },
    );
    const getLoad = mountAndCaptureLoad();
    getLoad()(validReassignedPayload());

    // Advance Program -> Sample -> Order.
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /next/i }));

    // A valid order keeps Submit enabled; submit and let the backend confirm.
    fireEvent.click(screen.getByRole("button", { name: /submit/i }));
    expect(submitCallback, "submit should POST to SampleEdit").toBeTypeOf(
      "function",
    );

    await act(async () => {
      await submitCallback({ ok: true });
    });

    expect(window.location.search).toContain(
      "accessionNumber=NEW01260000000000009",
    );
    expect(window.location.search).not.toContain("OLD01260000000000001");
  });
});

// ---------------------------------------------------------------------------
// OGC-1366 — a refused save showed only "Oops, Server error". A 400 that names
// a translatable messageKey must show that message instead.
// ---------------------------------------------------------------------------
describe("ModifyOrder — a refused save says why (OGC-1366)", () => {
  beforeEach(() => {
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerFullResponse.mockReset();
    addNotification.mockReset();
  });

  const submitAndAnswer = async (response: object) => {
    let submitCallback!: (response: any) => Promise<void>;
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, cb) => {
        submitCallback = cb;
      },
    );
    const getLoad = mountAndCaptureLoad();
    getLoad()({
      accessionNumber: "DEV01260000000000413",
      sampleOrderItems: {
        labNo: "DEV01260000000000413",
        priority: "STAT",
        referringSiteName: "QA_AUTO Referring Clinic",
        referringSiteId: "42",
        providerLastName: "Doe",
        providerFirstName: "Jane",
      },
    });
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /submit/i }));
    await act(async () => {
      await submitCallback(response);
    });
    return addNotification.mock.calls.map(([n]) => n);
  };

  test("a 400 with a messageKey shows the translated reason", async () => {
    const shown = await submitAndAnswer({
      ok: false,
      status: 400,
      json: async () => ({
        status: 400,
        messageKey: "error.request.unreadable",
      }),
    });

    expect(shown).toContainEqual(
      expect.objectContaining({
        kind: "error",
        message: messages["error.request.unreadable"],
      }),
    );
  });

  test("a stale save names who changed the order, offers Refresh and disables Submit (OGC-1376)", async () => {
    await submitAndAnswer({
      ok: false,
      status: 409,
      json: async () => ({
        status: 409,
        messageKey: "error.order.staleSave",
        messageArgs: { 0: "ELIS,Open", 1: "29/09/2026 10:54" },
      }),
    });

    expect(
      screen.getByText(
        "This order was updated by ELIS,Open at 29/09/2026 10:54. Refresh to see the latest version, then make your change again.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Refresh" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /submit/i })).toBeDisabled();
  });

  test("a response with no readable reason keeps the generic message", async () => {
    const shown = await submitAndAnswer({
      ok: false,
      status: 502,
      json: async () => {
        throw new SyntaxError("not json");
      },
    });

    expect(shown).toContainEqual(
      expect.objectContaining({
        kind: "error",
        message: messages["server.error.msg"],
      }),
    );
  });
});

// ---------------------------------------------------------------------------
// OGC-1192 — environmental and vector orders have no patient. Modify Order
// opened them in the clinical wizard as "No Patient Information Available";
// they are sent to their own workflow's Enter Order page instead.
// ---------------------------------------------------------------------------
describe("nonClinicalEditPath (OGC-1192)", () => {
  const order = (workflowType?: string) => ({
    labNumber: "DEV01260000000000254",
    sampleOrderItems: { environmentalFields: { workflowType } },
  });

  test("an environmental order is edited on the environmental Enter Order page", () => {
    expect(nonClinicalEditPath(order("environmental"))).toBe(
      "/order/environmental/enter?labNumber=DEV01260000000000254",
    );
  });

  test("a vector order is edited on the vector Enter Order page", () => {
    expect(nonClinicalEditPath(order("vector"))).toBe(
      "/order/vector/enter?labNumber=DEV01260000000000254",
    );
  });

  test("a clinical, legacy or missing order stays on Modify Order", () => {
    expect(nonClinicalEditPath(order("clinical"))).toBeNull();
    expect(nonClinicalEditPath(order(undefined))).toBeNull();
    expect(nonClinicalEditPath(undefined)).toBeNull();
  });
});

describe("ModifyOrder — non-clinical orders leave the clinical wizard (OGC-1192)", () => {
  const testWindow = window as unknown as { location?: object };
  const originalLocation = window.location;
  let replace: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    utilsMock.getFromOpenElisServer.mockReset();
    replace = vi.fn();
    delete testWindow.location;
    testWindow.location = {
      ...originalLocation,
      search: "?accessionNumber=DEV01260000000000254",
      replace,
    };
  });

  afterEach(() => {
    testWindow.location = originalLocation;
  });

  const requestedUrls = () =>
    utilsMock.getFromOpenElisServer.mock.calls.map(([url]) => url);

  test("an environmental order redirects and never loads the clinical edit form", () => {
    utilsMock.getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.includes("/rest/order/search")) {
        cb({
          labNumber: "DEV01260000000000254",
          sampleOrderItems: {
            environmentalFields: { workflowType: "environmental" },
          },
        });
      }
    });

    render(
      <IntlProvider locale="en" messages={messages}>
        <ModifyOrder />
      </IntlProvider>,
    );

    expect(replace).toHaveBeenCalledWith(
      "/order/environmental/enter?labNumber=DEV01260000000000254",
    );
    expect(requestedUrls().some((u) => u.includes("/rest/SampleEdit"))).toBe(
      false,
    );
  });

  test("a clinical order stays and loads the edit form", () => {
    utilsMock.getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.includes("/rest/order/search")) {
        cb({ labNumber: "DEV01260000000000254", sampleOrderItems: {} });
      }
    });

    render(
      <IntlProvider locale="en" messages={messages}>
        <ModifyOrder />
      </IntlProvider>,
    );

    expect(replace).not.toHaveBeenCalled();
    expect(requestedUrls().some((u) => u.includes("/rest/SampleEdit"))).toBe(
      true,
    );
  });

  test("an order the search cannot return still loads the edit form", () => {
    utilsMock.getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.includes("/rest/order/search")) {
        cb(undefined);
      }
    });

    render(
      <IntlProvider locale="en" messages={messages}>
        <ModifyOrder />
      </IntlProvider>,
    );

    expect(replace).not.toHaveBeenCalled();
    expect(requestedUrls().some((u) => u.includes("/rest/SampleEdit"))).toBe(
      true,
    );
  });
});

describe("ModifyOrder — a lab number with no order (OGC-1192 walk)", () => {
  beforeEach(() => utilsMock.getFromOpenElisServer.mockReset());

  test("says no sample was found instead of opening an empty wizard", () => {
    const getLoad = mountAndCaptureLoad();
    act(() => {
      getLoad()({
        noSampleFound: true,
        accessionNumber: "DEV01260000000009999",
      });
    });

    expect(
      screen.getByText("No sample found for the provided lab number."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /next/i })).toBeNull();
  });

  test("a failed load says the order could not be loaded instead of an empty wizard", () => {
    const getLoad = mountAndCaptureLoad();

    expect(() => act(() => getLoad()(undefined))).not.toThrow();
    expect(screen.getByText(messages["order.load.error"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /next/i })).toBeNull();
  });
});

// ---------------------------------------------------------------------------
// OGC-1543 — the wizard was usable on the empty default form while the order
// was still loading, and the late load replaced the form, dropping what the
// user had already ticked. Nothing is editable until the order has loaded.
// ---------------------------------------------------------------------------
describe("ModifyOrder — nothing is editable before the order loads (OGC-1543)", () => {
  beforeEach(() => utilsMock.getFromOpenElisServer.mockReset());

  test("while the order loads, the page shows loading and offers no step or Next", () => {
    mountAndCaptureLoad();

    expect(screen.getByText(messages["label.loading"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /next/i })).toBeNull();
    expect(screen.queryByText(messages["sample.add.action"])).toBeNull();
  });

  test("the patient header waits for the order, so it never shows blank details (OGC-1543 review)", () => {
    const getLoad = mountAndCaptureLoad();
    expect(screen.queryByTestId("patient-header")).toBeNull();

    act(() => getLoad()(orderPayload()));

    expect(screen.getByTestId("patient-header")).toBeInTheDocument();
  });

  test("once the order loads, the wizard opens and loading is gone", () => {
    const getLoad = mountAndCaptureLoad();
    act(() => getLoad()(orderPayload()));

    expect(screen.queryByText(messages["label.loading"])).toBeNull();
    expect(screen.getByRole("button", { name: /next/i })).toBeInTheDocument();
  });

  test("the first step opens on the loaded order, so its copy keeps the lab number", () => {
    const getLoad = mountAndCaptureLoad();
    getLoad()(orderPayload());

    const steps = document.querySelectorAll(".cds--progress-step-button");
    expect(steps.length).toBe(3);
    steps.forEach((step) => expect(step).not.toBeDisabled());
  });
});

/**
 * An order taken without a patient says so in the header, before and after
 * the save (OGC-1239). The success step clears the form, so the header keeps
 * the decision it loaded.
 */
describe("ModifyOrder: an order taken without a patient (OGC-1239)", () => {
  beforeEach(() => {
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerFullResponse.mockReset();
  });

  const eqaPanel = () => ({
    accessionNumber: "DEV01260000000000271",
    sampleOrderItems: {
      labNo: "DEV01260000000000271",
      referringSiteName: "QA_AUTO Referring Clinic",
      referringSiteId: "42",
      providerLastName: "Doe",
      providerFirstName: "Jane",
      noPatientOverride: true,
      noPatientReasonCode: "EQA",
      noPatientReason: "EQA",
    },
  });

  const mountNoPatientOrder = () => {
    let loadCb: (response?: any) => void;
    utilsMock.getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.includes("/rest/order/search")) {
        cb({
          labNumber: "DEV01260000000000271",
          sampleOrderItems: { noPatientOverride: true },
        });
      }
      if (url.includes("/rest/SampleEdit")) {
        loadCb = cb;
      }
    });
    window.history.replaceState(
      null,
      "",
      "/ModifyOrder?accessionNumber=DEV01260000000000271",
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <ModifyOrder />
      </IntlProvider>,
    );
    act(() => loadCb(eqaPanel()));
  };

  test("never looks for a patient by lab number", () => {
    mountNoPatientOrder();

    const urls = utilsMock.getFromOpenElisServer.mock.calls.map((c) => c[0]);
    expect(urls.some((u) => u.includes("patientByLabNumer"))).toBe(false);
  });

  test("the header carries the decision once the order loads", () => {
    mountNoPatientOrder();

    expect(screen.getByTestId("patient-header")).toHaveTextContent("EQA:EQA");
  });

  test("the header still carries it after the save clears the form", async () => {
    let submitCallback!: (response: any) => Promise<void>;
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, body, cb) => {
        submitCallback = cb;
      },
    );
    mountNoPatientOrder();
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /submit/i }));
    await act(async () => {
      await submitCallback({ ok: true });
    });

    expect(screen.getByTestId("order-saved")).toBeInTheDocument();
    expect(screen.getByTestId("patient-header")).toHaveTextContent("EQA:EQA");
  });
});

/**
 * The patient's message boxes on Modify Order (OGC-1506 FR-F1): the save
 * sends one choice for every test kept or added, and none for a test being
 * canceled.
 */
describe("ModifyOrder: the patient's message choices (OGC-1506 FR-F1)", () => {
  beforeEach(() => {
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerFullResponse.mockReset();
  });

  const orderWith = (patientId: string) => ({
    accessionNumber: "DEV01260000000002185",
    patientId,
    sampleOrderItems: {
      labNo: "DEV01260000000002185",
      referringSiteName: "QA_AUTO Referring Clinic",
      referringSiteId: "42",
      providerLastName: "Doe",
      providerFirstName: "Jane",
    },
    existingTests: [
      { testId: "5", testName: "Amylase", canceled: false },
      { testId: "7", testName: "Glucose", canceled: true },
    ],
    possibleTests: [
      { testId: "6", testName: "Urea", add: true },
      { testId: "8", testName: "Sodium", add: false },
    ],
    patientMessageChoices: [
      {
        testId: "5",
        testName: "Amylase",
        sms: true,
        email: false,
        includeResult: true,
      },
      { testId: "7", testName: "Glucose", sms: true, email: true },
    ],
  });

  const submitted = async (payload: object) => {
    let body: any;
    utilsMock.postToOpenElisServerFullResponse.mockImplementation(
      (url, json) => {
        body = JSON.parse(json);
      },
    );
    const getLoad = mountAndCaptureLoad();
    act(() => getLoad()(payload));
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /next/i }));
    fireEvent.click(screen.getByRole("button", { name: /submit/i }));
    return body;
  };

  test("sends one choice for each test kept or added", async () => {
    const body = await submitted(orderWith("1261"));

    expect(body.patientMessageChoices).toEqual([
      { testId: "5", sms: true, email: false, includeResult: true },
      { testId: "6", sms: false, email: false, includeResult: false },
    ]);
  });

  test("sends no choices for an order without a patient", async () => {
    const body = await submitted(orderWith(""));

    expect(body).toBeDefined();
    expect(body).not.toHaveProperty("patientMessageChoices");
  });
});
