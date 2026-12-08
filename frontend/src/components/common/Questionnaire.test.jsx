import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import Questionnaire from "./Questionnaire";

const messages = {
  "select.default.option.label": "Select...",
  "yes.option": "Yes",
  "no.option": "No",
};

const smearSource = {
  id: "cytology",
  item: [
    {
      linkId: "smearSource",
      text: "Source of Smear",
      type: "choice",
      answerOption: [
        { valueCoding: { code: "cervix", display: "Cervix" } },
        { valueCoding: { code: "sputum", display: "Sputum" } },
      ],
    },
  ],
};

const renderQuestionnaire = (props) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <Questionnaire questionnaire={smearSource} {...props} />
    </IntlProvider>,
  );

describe("Questionnaire", () => {
  it("shows a one-answer choice question's stored answer without a controlled/uncontrolled warning", () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    const onAnswerChange = vi.fn();
    renderQuestionnaire({ getAnswer: () => "sputum", onAnswerChange });

    const question = screen.getByLabelText("Source of Smear");
    expect(question).toHaveValue("sputum");
    fireEvent.change(question, { target: { value: "cervix" } });
    expect(onAnswerChange).toHaveBeenCalledTimes(1);
    expect(
      errors.mock.calls.some(([message]) =>
        String(message).includes("controlled or uncontrolled"),
      ),
    ).toBe(false);
    errors.mockRestore();
  });
});
