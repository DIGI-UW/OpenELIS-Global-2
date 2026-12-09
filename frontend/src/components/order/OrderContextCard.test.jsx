import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import OrderContext from "./OrderContext";
import OrderContextCard from "./OrderContextCard";

/**
 * The context card on every workflow step names who the order is for. An order
 * taken without a patient says so, with the reason, instead of leaving the
 * patient out (OGC-1239).
 */
const renderCard = (sampleOrderItems, patientProperties) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <OrderContext.Provider
        value={{
          labNumber: "DEV01260000000000271",
          orderData: { sampleOrderItems, patientProperties },
          samples: [],
          stepProgress: {},
          storageSkipped: false,
          isReadOnly: false,
          progress: {},
          sampleCheckEnabled: false,
        }}
      >
        <OrderContextCard />
      </OrderContext.Provider>
    </IntlProvider>,
  );

describe("OrderContextCard: an order taken without a patient (OGC-1239)", () => {
  it("says the order has no patient and why", () => {
    renderCard({
      noPatientOverride: true,
      noPatientReasonCode: "MANUAL",
      noPatientReason: "Unconscious, unidentified",
    });

    expect(screen.getByTestId("no-patient-tag")).toHaveTextContent(
      "No patient: Unconscious, unidentified",
    );
  });

  it("says an EQA panel is one", () => {
    renderCard({
      noPatientOverride: true,
      noPatientReasonCode: "EQA",
      noPatientReason: "EQA",
      isEQASample: true,
    });

    expect(screen.getByTestId("no-patient-tag")).toHaveTextContent(
      "No patient (EQA)",
    );
  });

  it("names the patient of an ordinary order, with no tag", () => {
    renderCard({}, { firstName: "Jane", lastName: "Doe" });

    expect(screen.getByText("Jane Doe")).toBeInTheDocument();
    expect(screen.queryByTestId("no-patient-tag")).not.toBeInTheDocument();
  });
});
