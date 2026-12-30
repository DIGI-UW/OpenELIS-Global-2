const { getFromOpenElisServer } = vi.hoisted(() => ({
  getFromOpenElisServer:
    vi.fn<(url: string, callback: (response: any) => void) => void>(),
}));

vi.mock("../utils/Utils", () => ({ getFromOpenElisServer }));

import React, { useEffect, useState } from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import EditOrderEntryAdditionalQuestions from "./EditOrderEntryAdditionalQuestions";
import type { ModifyOrderForm, ProgramQuestionnaireResponse } from "./types";

interface ProgramStepProps {
  additionalQuestions: ProgramQuestionnaireResponse | null;
}

const SOURCE = "fb8a36f1-d95d-419d-8817-73d14fc9029d";
const REASON = "c799c981-e109-4109-bdcb-4c545c8cff1c";
const CONDITION = "3cdd3645-da14-4850-adb7-83a43f8b1beb";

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
    {
      linkId: REASON,
      text: "Reason for Smear",
      type: "choice",
      answerOption: [
        { valueString: "Routine Call" },
        { valueString: "Clinically Indicated" },
      ],
    },
    {
      linkId: CONDITION,
      text: "Condition",
      type: "choice",
      repeats: true,
      answerOption: [
        { valueString: "Clinically Indicated" },
        { valueString: "Previous abnormal smear" },
        { valueString: "Routine Call" },
      ],
    },
  ],
};

const conditionsStored = {
  resourceType: "QuestionnaireResponse",
  id: "7bdab396-b179-4a1e-a57b-97f314ef11b7",
  questionnaire: "Questionnaire/1dd212a2",
  status: "in-progress",
  item: [
    {
      linkId: CONDITION,
      text: "Condition",
      answer: [
        { valueString: "Clinically Indicated" },
        { valueString: "Previous abnormal smear" },
      ],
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
      answer: [{ valueString: "Cervix" }],
    },
  ],
};

let latest: ModifyOrderForm;

/** Modify Order's own state around the program step, as ModifyOrder holds it. */
const ModifyOrderProgramStep = ({ additionalQuestions }: ProgramStepProps) => {
  const [orderFormValues, setOrderFormValues] = useState<ModifyOrderForm>({
    existingTests: [],
    sampleOrderItems: {
      labNo: "DEV01260000000000413",
      programId: "5",
      additionalQuestions,
    },
  });
  useEffect(() => {
    latest = orderFormValues;
  });
  return (
    <EditOrderEntryAdditionalQuestions
      orderFormValues={orderFormValues}
      setOrderFormValues={setOrderFormValues}
    />
  );
};

const renderStep = (
  additionalQuestions: ProgramStepProps["additionalQuestions"],
) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ModifyOrderProgramStep additionalQuestions={additionalQuestions} />
    </IntlProvider>,
  );

const answerOf = (linkId: string) =>
  latest.sampleOrderItems.additionalQuestions?.item?.find(
    (item) => item.linkId === linkId,
  )?.answer;

describe("Modify Order program answers (OGC-1239)", () => {
  beforeEach(() => {
    latest = { existingTests: [], sampleOrderItems: {} };
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/program/5/questionnaire") {
        Promise.resolve().then(() =>
          callback(JSON.parse(JSON.stringify(cytologyQuestions))),
        );
      } else if (url === "/rest/program/5") {
        callback({ id: "5", programName: "Cytology", isActive: "Y" });
      } else if (url.startsWith("/rest/user-programs")) {
        callback([{ id: "5", value: "Cytology" }]);
      }
    });
  });

  it("puts a changed answer on the order it saves", async () => {
    renderStep(storedAnswers);
    const source = await screen.findByLabelText("Source of Smear");
    expect(source).toHaveValue("Cervix");

    await userEvent.selectOptions(source, "Vault");

    await waitFor(() =>
      expect(answerOf(SOURCE)).toEqual([{ valueString: "Vault" }]),
    );
    expect(latest.sampleOrderItems.additionalQuestions!.id).toBe(
      storedAnswers.id,
    );
    expect(screen.getByLabelText("Source of Smear")).toHaveValue("Vault");
  });

  it("answers a question the stored answers do not hold yet", async () => {
    renderStep(storedAnswers);

    await userEvent.selectOptions(
      await screen.findByLabelText("Reason for Smear"),
      "Clinically Indicated",
    );

    await waitFor(() =>
      expect(answerOf(REASON)).toEqual([
        { valueString: "Clinically Indicated" },
      ]),
    );
    expect(answerOf(SOURCE)).toEqual([{ valueString: "Cervix" }]);
  });

  it("answers an order whose program has no stored answers", async () => {
    renderStep(null);

    await userEvent.selectOptions(
      await screen.findByLabelText("Source of Smear"),
      "Vault",
    );

    await waitFor(() =>
      expect(answerOf(SOURCE)).toEqual([{ valueString: "Vault" }]),
    );
    expect(latest.sampleOrderItems.additionalQuestions!.questionnaire).toBe(
      "Questionnaire/1dd212a2",
    );
  });

  it("leaves the stored answers as they are until one is changed", async () => {
    renderStep(storedAnswers);
    await screen.findByLabelText("Source of Smear");

    expect(latest.sampleOrderItems.additionalQuestions).toBe(storedAnswers);
  });

  it("shows every stored choice of a multi-select question", async () => {
    renderStep(conditionsStored);

    const condition = await screen.findByRole("combobox", {
      name: /^Condition/,
    });

    await waitFor(() =>
      expect(condition).toHaveAccessibleName(/Total items selected: 2/),
    );
  });

  it("keeps a multi-select's stored choices when another one is picked", async () => {
    renderStep(conditionsStored);
    const condition = await screen.findByRole("combobox", {
      name: /^Condition/,
    });

    await userEvent.click(condition);
    const choices = await screen.findByRole("listbox", { name: /^Condition/ });
    await userEvent.click(
      within(choices).getByRole("option", { name: "Routine Call" }),
    );

    await waitFor(() =>
      expect(answerOf(CONDITION)).toEqual([
        { valueString: "Clinically Indicated" },
        { valueString: "Previous abnormal smear" },
        { valueString: "Routine Call" },
      ]),
    );
  });

  /**
   * Every answer goes on the order's values, and the step loaded the program's
   * questions again whenever those values changed: each answer asked the
   * server again and put back the answers the order held when it asked.
   */
  it("loads the program's questions once, not again on every answer", async () => {
    renderStep(storedAnswers);
    await userEvent.selectOptions(
      await screen.findByLabelText("Source of Smear"),
      "Vault",
    );
    await userEvent.selectOptions(
      screen.getByLabelText("Reason for Smear"),
      "Clinically Indicated",
    );

    await waitFor(() =>
      expect(answerOf(REASON)).toEqual([
        { valueString: "Clinically Indicated" },
      ]),
    );
    expect(answerOf(SOURCE)).toEqual([{ valueString: "Vault" }]);
    expect(
      getFromOpenElisServer.mock.calls.filter(
        ([url]) => url === "/rest/program/5/questionnaire",
      ),
    ).toHaveLength(1);
  });

  it("keeps the order of the open multi-select's choices when one is picked", async () => {
    renderStep({
      ...conditionsStored,
      item: [
        {
          linkId: CONDITION,
          text: "Condition",
          answer: [{ valueString: "Routine Call" }],
        },
      ],
    });
    const condition = await screen.findByRole("combobox", {
      name: /^Condition/,
    });
    await waitFor(() =>
      expect(condition).toHaveAccessibleName(/Total items selected: 1/),
    );
    const choices = () => screen.getByRole("listbox", { name: /^Condition/ });
    const shownChoices = () =>
      within(choices())
        .getAllByRole("option")
        .map((option) => option.textContent);

    await userEvent.click(condition);
    const opened = shownChoices();
    await userEvent.click(
      within(choices()).getByRole("option", { name: "Clinically Indicated" }),
    );
    await waitFor(() =>
      expect(condition).toHaveAccessibleName(/Total items selected: 2/),
    );
    await new Promise((resolve) => setTimeout(resolve, 20));

    expect(opened).toEqual([
      "Routine Call",
      "Clinically Indicated",
      "Previous abnormal smear",
    ]);
    expect(shownChoices()).toEqual(opened);
  });
});
