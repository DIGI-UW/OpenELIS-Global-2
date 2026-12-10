import React, { useState } from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";

const { getFromOpenElisServer, fetchFromOpenElisServer } = vi.hoisted(() => ({
  getFromOpenElisServer: vi.fn(),
  fetchFromOpenElisServer: vi.fn(),
}));
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer,
  fetchFromOpenElisServer,
  postToOpenElisServerFullResponse: vi.fn(),
}));
vi.mock("../../../common/CustomDatePicker", () => ({
  default: ({ value }) => <div data-testid="date-picker">{value}</div>,
}));

const ENROLLMENTS = [{ id: 7, programName: "WHO Malaria", provider: "WHO" }];
const CYCLES = [
  {
    id: 31,
    name: "Malaria 2026-1",
    cycleNumber: 1,
    deadline: "2026-11-30",
    panelCodes: ["MAL-01", "MAL-02"],
  },
];
const INBOUND = [
  { id: 4, boxId: "REF-9", eqaCycleId: null, destinationFacilityName: "Lab A" },
  { id: 3, boxId: "PCYC-1", eqaCycleId: 31, destinationFacilityName: "Lab A" },
];
const serve =
  ({ enrollments = ENROLLMENTS, cycles = CYCLES, inbound = INBOUND } = {}) =>
  (url, cb) => {
    if (url.startsWith("/rest/eqa/my-programs?active=true")) cb(enrollments);
    else if (url.includes("/open-cycles")) cb(cycles);
    else if (url === "/rest/shipping-box/by-state/IN_TRANSIT") cb(inbound);
    else cb([]);
  };
/** The receipt lookup: the receipt on file, otherwise the server's refusal. */
const answerReceipt =
  ({ receipt = null, receiptStatus = 404 } = {}) =>
  (url) =>
    url === "/rest/eqa/cycles/31/receipt?labEnrollmentId=7" && receipt
      ? Promise.resolve(receipt)
      : Promise.reject(
          Object.assign(
            new Error(`Request failed (${receiptStatus}): ${url}`),
            { status: receiptStatus },
          ),
        );

import EqaAndNoPatientSection from "./EqaAndNoPatientSection";

const SCHEME_NAME = new RegExp(`^${messages["order.eqa.scheme"]}`);
const findSchemeSelector = () =>
  screen.findByRole("combobox", { name: SCHEME_NAME });

const renderSection = (sampleOrderItems = {}, options = {}) => {
  const setOrderData = vi.fn();
  const orderData = {
    sampleOrderItems,
    patientProperties: options.patientProperties || {},
  };
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <EqaAndNoPatientSection
          orderData={orderData}
          setOrderData={setOrderData}
          isReadOnly={false}
          patientRequired={options.patientRequired !== false}
        />
      </IntlProvider>
    </MemoryRouter>,
  );
  const appliedOrder = () => {
    const updater = setOrderData.mock.calls.at(-1)[0];
    return updater(orderData);
  };
  const applied = () => appliedOrder().sampleOrderItems;
  return { setOrderData, applied, appliedOrder };
};

describe("EqaAndNoPatientSection", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation(serve());
    fetchFromOpenElisServer.mockReset();
    fetchFromOpenElisServer.mockImplementation(answerReceipt());
  });

  // OGC-1201 AL/W: EQA used to satisfy the patient gate by creating one
  // shared sentinel patient, so every EQA order pointed at the same
  // 126-year-old man and was evaluated against his reference range.
  it("declares no patient when EQA is ticked, with EQA as the recorded reason", async () => {
    const { applied } = renderSection();

    await userEvent.setup().click(screen.getByLabelText(/EQA\) sample/));

    expect(applied()).toEqual(
      expect.objectContaining({
        isEQASample: true,
        noPatientOverride: true,
        noPatientReasonCode: "EQA",
      }),
    );
  });

  it("suppresses the warning for EQA but still records the reason", () => {
    renderSection({
      isEQASample: true,
      noPatientOverride: true,
      noPatientReasonCode: "EQA",
    });

    expect(
      screen.queryByText(messages["order.noPatient.rangeWarning.title"]),
    ).not.toBeInTheDocument();
  });

  it("warns when an order goes patient-less without EQA", () => {
    renderSection(
      { noPatientOverride: true, noPatientReasonCode: "MANUAL" },
      { patientRequired: false },
    );

    expect(
      screen.getByText(messages["order.noPatient.rangeWarning.title"]),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/A test with a range for everyone is still evaluated/),
    ).toBeInTheDocument();
    expect(
      screen.getByLabelText(/Reason for ordering without a patient/),
    ).toBeInTheDocument();
  });

  it("clears the EQA detail and the override when EQA is unticked", async () => {
    const { applied } = renderSection({
      isEQASample: true,
      noPatientOverride: true,
      eqaProgramId: "3",
      eqaProviderSampleId: "PT-1",
      eqaShippingBoxId: "3",
      eqaReceivedTempC: "4",
      eqaIntegrityOk: false,
      eqaIntegrityNotes: "Cracked",
    });

    await userEvent.setup().click(screen.getByLabelText(/EQA\) sample/));

    expect(applied()).toEqual(
      expect.objectContaining({
        isEQASample: false,
        noPatientOverride: false,
        eqaProgramId: "",
        eqaProviderSampleId: "",
        eqaShippingBoxId: "",
        eqaReceivedTempC: "",
        eqaIntegrityOk: null,
        eqaIntegrityNotes: "",
      }),
    );
  });

  // PatientRequired governs the manual tick only: a site that requires
  // patients for clinical work still runs proficiency testing.
  it("withholds the manual override where the deployment requires a patient", () => {
    renderSection();
    expect(screen.getByLabelText(/This order has no patient/)).toBeDisabled();
  });

  // OGC-1483: a proficiency sample never has a patient.
  it("keeps an EQA order patient-less, ticked and locked", () => {
    renderSection({ isEQASample: true, noPatientOverride: true });
    const noPatient = screen.getByLabelText(/This order has no patient/);
    expect(noPatient).toBeChecked();
    expect(noPatient).toBeDisabled();
  });

  it("offers it where the deployment does not require a patient", () => {
    renderSection({}, { patientRequired: false });
    expect(screen.getByLabelText(/This order has no patient/)).toBeEnabled();
  });

  it("reveals the EQA detail only when EQA is ticked", async () => {
    renderSection({ isEQASample: true });
    expect(
      await screen.findByLabelText(/Provider Sample ID/),
    ).toBeInTheDocument();
  });

  it("keeps the EQA detail hidden otherwise", () => {
    renderSection();
    expect(
      screen.queryByLabelText(/Provider Sample ID/),
    ).not.toBeInTheDocument();
  });

  it("ticking EQA drops a patient already on the order", async () => {
    const { appliedOrder } = renderSection(
      {},
      { patientProperties: { lastName: "Ada", nationalId: "N1" } },
    );

    await userEvent.setup().click(screen.getByLabelText(/EQA\) sample/));

    expect(appliedOrder().patientProperties.lastName || "").toBe("");
    expect(appliedOrder().patientProperties.nationalId || "").toBe("");
  });

  // OGC-1483: the scheme is one of this lab's active enrollments.
  it("offers only the lab's active enrollments", async () => {
    renderSection({ isEQASample: true });

    await userEvent.setup().click(await findSchemeSelector());

    expect(
      await screen.findByRole("option", { name: "WHO Malaria (WHO)" }),
    ).toBeInTheDocument();
    expect(getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/eqa/my-programs?active=true",
      expect.any(Function),
    );
    expect(getFromOpenElisServer).not.toHaveBeenCalledWith(
      "/rest/eqa/programs",
      expect.any(Function),
    );
  });

  it("shows a note instead of a scheme list when the lab has no enrollment", () => {
    getFromOpenElisServer.mockImplementation(serve({ enrollments: [] }));
    renderSection({ isEQASample: true });

    expect(
      screen.getByText(messages["order.eqa.noEnrollments.title"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("combobox", { name: SCHEME_NAME }),
    ).not.toBeInTheDocument();
    expect(screen.getByLabelText(/Provider Sample ID/)).toBeInTheDocument();
  });

  it("stores the chosen enrollment's id and clears an earlier cycle", async () => {
    const { applied } = renderSection({ isEQASample: true, eqaCycleId: "9" });

    const user = userEvent.setup();
    await user.click(await findSchemeSelector());
    await user.click(screen.getByRole("option", { name: "WHO Malaria (WHO)" }));

    await waitFor(() =>
      expect(applied()).toEqual(
        expect.objectContaining({ eqaProgramId: "7", eqaCycleId: "" }),
      ),
    );
  });

  it("warns, without blocking, when no cycle is chosen", async () => {
    renderSection({ isEQASample: true, eqaProgramId: "7" });

    expect(
      await screen.findByText(messages["order.eqa.noCycle.warning"]),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: messages["order.eqa.newCycle"] }),
    ).toBeInTheDocument();
  });

  it("a chosen cycle prefills its deadline", async () => {
    const { applied } = renderSection({ isEQASample: true, eqaProgramId: "7" });

    await userEvent
      .setup()
      .selectOptions(
        await screen.findByLabelText(messages["order.eqa.cycle"]),
        "31",
      );

    expect(applied()).toEqual(
      expect.objectContaining({ eqaCycleId: "31", eqaDeadline: "11/30/2026" }),
    );
  });

  it("No cycle drops the deadline the previous cycle filled in", async () => {
    const { applied } = renderSection({
      isEQASample: true,
      eqaProgramId: "7",
      eqaCycleId: "31",
      eqaDeadline: "11/30/2026",
    });
    await screen.findByRole("option", { name: "Malaria 2026-1" });

    await userEvent
      .setup()
      .selectOptions(screen.getByLabelText(messages["order.eqa.cycle"]), "");

    expect(applied()).toEqual(
      expect.objectContaining({ eqaCycleId: "", eqaDeadline: "" }),
    );
  });

  it("warns when the provider sample id matches none of the cycle's panel codes", async () => {
    renderSection({
      isEQASample: true,
      eqaProgramId: "7",
      eqaCycleId: "31",
      eqaProviderSampleId: "MAL-99",
    });

    expect(
      await screen.findByText(/matches none of the cycle's panel codes/),
    ).toBeInTheDocument();
  });
});

// OGC-1239: the panel receipt was recorded only on the retired Add Order
// screen's EQA form; the new order flow records it with the same fields.
describe("EqaAndNoPatientSection panel receipt", () => {
  let latestOrder = null;
  const Harness = ({ initial }) => {
    const [orderData, setOrderData] = useState({
      sampleOrderItems: initial,
      patientProperties: {},
    });
    latestOrder = orderData.sampleOrderItems;
    return (
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <EqaAndNoPatientSection
            orderData={orderData}
            setOrderData={setOrderData}
            isReadOnly={false}
            patientRequired
          />
        </IntlProvider>
      </MemoryRouter>
    );
  };
  const renderReceipt = (initial, answers) => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation(serve(answers));
    fetchFromOpenElisServer.mockReset();
    fetchFromOpenElisServer.mockImplementation(answerReceipt(answers));
    render(
      <Harness
        initial={{
          isEQASample: true,
          noPatientOverride: true,
          eqaProgramId: "7",
          eqaCycleId: "31",
          ...initial,
        }}
      />,
    );
  };

  it("offers the inbound consignments, this cycle's first, and records the chosen one with its reference", async () => {
    renderReceipt();
    const select = await screen.findByRole("combobox", {
      name: messages["eqa.order.receipt.consignment"],
    });
    expect(select).toHaveAttribute(
      "placeholder",
      messages["eqa.order.receipt.consignment.none"],
    );
    await userEvent.click(select);
    await screen.findByRole("option", { name: /PCYC-1/ });

    const consignments = screen.getByRole("listbox", {
      name: messages["eqa.order.receipt.consignment"],
    });
    expect(
      within(consignments)
        .getAllByRole("option")
        .map((option) => option.textContent),
    ).toEqual(["PCYC-1 · this cycle · Lab A", "REF-9 · Lab A"]);
    expect(
      screen.queryByLabelText(messages["eqa.order.receipt.reference"]),
    ).toBeNull();

    await userEvent.click(screen.getByRole("option", { name: /PCYC-1/ }));

    expect(latestOrder.eqaShippingBoxId).toBe("3");
    expect(
      screen.getByLabelText(messages["eqa.order.receipt.reference"]),
    ).toHaveValue("PCYC-1");
  });

  it("records the temperature on arrival", async () => {
    renderReceipt();
    fireEvent.change(
      await screen.findByLabelText(messages["eqa.order.receipt.tempC"]),
      { target: { value: "6.5" } },
    );
    expect(latestOrder.eqaReceivedTempC).toBe("6.5");
  });

  it("unticking intact demands the note, and only a real note clears it", async () => {
    renderReceipt();
    const alert = messages["eqa.order.receipt.notes.required"];
    const notes = await screen.findByLabelText(
      messages["eqa.order.receipt.notes"],
    );
    expect(screen.queryByText(alert)).toBeNull();

    fireEvent.click(
      screen.getByLabelText(messages["eqa.order.receipt.integrityOk"]),
    );
    expect(latestOrder.eqaIntegrityOk).toBe(false);
    expect(screen.getByText(alert)).toBeInTheDocument();

    fireEvent.change(notes, { target: { value: "Two vials cracked" } });
    expect(screen.queryByText(alert)).toBeNull();
    expect(latestOrder.eqaIntegrityNotes).toBe("Two vials cracked");

    fireEvent.change(notes, { target: { value: "   " } });
    expect(screen.getByText(alert)).toBeInTheDocument();
  });

  it("shows a receipt already on file instead of the fields", async () => {
    renderReceipt(
      {},
      {
        receipt: {
          id: 55,
          cycleId: 31,
          receivedDate: "2026-09-03",
          boxCode: "PCYC-1",
        },
      },
    );

    expect(await screen.findByTestId("eqa-receipt-on-file")).toHaveTextContent(
      /2026-09-03.*Consignment PCYC-1 received/,
    );
    expect(
      screen.queryByRole("combobox", {
        name: messages["eqa.order.receipt.consignment"],
      }),
    ).toBeNull();
  });

  it("asks for no receipt until the order names a cycle", async () => {
    renderReceipt({ eqaCycleId: "" });
    await screen.findByLabelText(messages["order.eqa.cycle"]);

    expect(screen.queryByTestId("eqa-receipt")).toBeNull();
    expect(getFromOpenElisServer).not.toHaveBeenCalledWith(
      "/rest/shipping-box/by-state/IN_TRANSIT",
      expect.any(Function),
    );
    expect(fetchFromOpenElisServer).not.toHaveBeenCalled();
  });

  // The lookup answers 404 while no receipt is on file, which is every panel
  // arriving for the first time; it was logged as a console error each time.
  it("a panel with no receipt on file offers the fields without logging an error", async () => {
    const logged = vi.spyOn(console, "error").mockImplementation(() => {});
    try {
      renderReceipt();

      await screen.findByRole("combobox", {
        name: messages["eqa.order.receipt.consignment"],
      });
      await vi.waitFor(() =>
        expect(fetchFromOpenElisServer).toHaveBeenCalledWith(
          "/rest/eqa/cycles/31/receipt?labEnrollmentId=7",
        ),
      );
      await Promise.resolve();
      expect(screen.queryByTestId("eqa-receipt-on-file")).toBeNull();
      expect(logged).not.toHaveBeenCalled();
    } finally {
      logged.mockRestore();
    }
  });

  it("a receipt lookup that fails for another reason is still logged", async () => {
    const logged = vi.spyOn(console, "error").mockImplementation(() => {});
    try {
      renderReceipt({}, { receiptStatus: 500 });

      await vi.waitFor(() =>
        expect(logged).toHaveBeenCalledWith(
          expect.objectContaining({ status: 500 }),
        ),
      );
      expect(
        screen.getByRole("combobox", {
          name: messages["eqa.order.receipt.consignment"],
        }),
      ).toBeInTheDocument();
    } finally {
      logged.mockRestore();
    }
  });
});
