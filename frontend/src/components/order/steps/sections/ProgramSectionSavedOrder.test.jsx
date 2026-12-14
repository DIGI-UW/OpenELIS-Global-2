import React, { useEffect } from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import { OrderProvider, useOrderContext } from "../../OrderContext";
import { getFromOpenElisServer } from "../../../utils/Utils";
import ProgramSection from "./ProgramSection";

vi.mock("react-router-dom", () => ({
  useLocation: () => ({ pathname: "/order/clinical/enter", search: "" }),
}));

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

const SOURCE = "fb8a36f1-d95d-419d-8817-73d14fc9029d";

const cytologyQuestions = {
  resourceType: "Questionnaire",
  id: "1dd212a2",
  item: [
    {
      linkId: SOURCE,
      text: "Source of Smear",
      type: "choice",
      answerOption: [{ valueString: "Cervix" }, { valueString: "Vault" }],
    },
  ],
};

const storedAnswers = {
  resourceType: "QuestionnaireResponse",
  id: "7bdab396-b179-4a1e-a57b-97f314ef11b7",
  questionnaire: "Questionnaire/1dd212a2",
  status: "in-progress",
  item: [
    {
      linkId: SOURCE,
      text: "Source of Smear",
      answer: [{ valueString: "Vault" }],
    },
  ],
};

let latest;

/**
 * Enter Order's program section inside the real order state, opened on an
 * order as the page loads it: `program` and `answers` are what the order was
 * saved with.
 */
const EnterOrderProgram = ({ program, answers }) => {
  const context = useOrderContext();
  useEffect(() => {
    latest = context;
  });
  useEffect(() => {
    context.seedOrderData((prev) => ({
      ...prev,
      sampleOrderItems: {
        ...prev.sampleOrderItems,
        labNo: "DEV01260000000000413",
        programId: program,
        additionalQuestions: answers,
      },
    }));
  }, []);
  return (
    <ProgramSection
      orderData={context.orderData}
      setOrderData={context.setOrderData}
      seedOrderData={context.seedOrderData}
      isReadOnly={false}
      domain="CLINICAL"
    />
  );
};

const openOrder = (program, answers) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <OrderProvider workflowType="clinical">
        <EnterOrderProgram program={program} answers={answers} />
      </OrderProvider>
    </IntlProvider>,
  );

const questionsLoaded = () =>
  waitFor(() =>
    expect(latest.orderData.sampleOrderItems.questionnaire).toBe(
      cytologyQuestions,
    ),
  );

/**
 * OGC-1239: opening an order saved under a program in Enter Order (a scanned
 * lab number) counted as a change as soon as the program's questions loaded,
 * so the page said "Unsaved changes" and asked before leaving an order nobody
 * had touched.
 */
describe("Enter Order program questions on an order opened again (OGC-1239)", () => {
  beforeEach(() => {
    latest = undefined;
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/user-programs")) {
        callback([{ id: "5", value: "Cytology", code: "CYTO" }]);
      } else if (url === "/rest/program/5/questionnaire") {
        Promise.resolve().then(() => callback(cytologyQuestions));
      }
    });
  });

  it("does not count loading the program's questions as a change", async () => {
    openOrder("5", storedAnswers);

    await questionsLoaded();

    expect(latest.isDirty).toBe(false);
    expect(latest.orderData.sampleOrderItems.additionalQuestions).toBe(
      storedAnswers,
    );
  });

  it("does not count loading the questions of a program saved without answers as a change", async () => {
    openOrder("5", null);

    await questionsLoaded();

    expect(latest.isDirty).toBe(false);
    expect(latest.orderData.sampleOrderItems.additionalQuestions).toEqual(
      expect.objectContaining({ questionnaire: "Questionnaire/1dd212a2" }),
    );
  });

  it("counts picking a program as a change", async () => {
    openOrder("", null);

    await userEvent.click(
      await screen.findByRole("combobox", { name: "Program" }),
    );
    await userEvent.click(
      await screen.findByRole("option", { name: "Cytology" }),
    );
    await questionsLoaded();

    expect(latest.isDirty).toBe(true);
    expect(latest.orderData.sampleOrderItems.programId).toBe("5");
  });
});
