import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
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

const conditions = {
  id: "cytology",
  item: [
    {
      linkId: "condition",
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

const renderQuestionnaire = (props, questionnaire = smearSource) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <Questionnaire questionnaire={questionnaire} {...props} />
    </IntlProvider>,
  );

const conditionsWith = (getAnswer, onAnswerChange = vi.fn()) => (
  <IntlProvider locale="en" messages={messages}>
    <Questionnaire
      questionnaire={conditions}
      getAnswer={getAnswer}
      onAnswerChange={onAnswerChange}
    />
  </IntlProvider>
);

const conditionBox = () => screen.getByRole("combobox", { name: /^Condition/ });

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

  /**
   * OGC-1239: a page that draws the questions before the order's stored answers
   * arrive (Modify Order) showed a multi-select empty, and the next pick there
   * replaced every stored choice with that one pick.
   */
  it("shows a multi-select's stored choices when they arrive after it is drawn", () => {
    const { rerender } = render(conditionsWith(() => []));
    expect(conditionBox()).toHaveAccessibleName(/Total items selected: 0/);

    rerender(
      conditionsWith(() => ["Clinically Indicated", "Previous abnormal smear"]),
    );

    expect(conditionBox()).toHaveAccessibleName(/Total items selected: 2/);
  });

  it("keeps a multi-select's stored choices when another one is picked", async () => {
    const onAnswerChange = vi.fn();
    render(conditionsWith(() => ["Previous abnormal smear"], onAnswerChange));

    fireEvent.click(conditionBox());
    fireEvent.click(screen.getByRole("option", { name: "Routine Call" }));

    await waitFor(() => expect(onAnswerChange).toHaveBeenCalledTimes(1));
    const { id, value } = onAnswerChange.mock.calls[0][0].target;
    expect(id).toBe("condition");
    expect(value.map((choice) => choice.value)).toEqual([
      "Previous abnormal smear",
      "Routine Call",
    ]);
  });

  /**
   * OGC-1239: a page keeps the answers in its own state, so every pick draws
   * the questions again. The open list then lost its order (chosen first) and
   * sorted itself again under the pointer, and a quick second click landed on
   * a different choice than the one aimed at.
   */
  it("keeps the order of an open multi-select's choices when one is picked", async () => {
    const AnsweringPage = () => {
      const [answers, setAnswers] = React.useState({
        condition: ["Routine Call"],
      });
      return (
        <IntlProvider locale="en" messages={messages}>
          <Questionnaire
            questionnaire={conditions}
            getAnswer={(linkId) => answers[linkId] ?? ""}
            onAnswerChange={(e) =>
              setAnswers((prev) => ({
                ...prev,
                [e.target.id]: e.target.value.map((choice) => choice.value),
              }))
            }
          />
        </IntlProvider>
      );
    };
    const shownChoices = () =>
      screen.getAllByRole("option").map((option) => option.textContent);
    render(<AnsweringPage />);

    fireEvent.click(conditionBox());
    const opened = shownChoices();
    fireEvent.click(
      screen.getByRole("option", { name: "Clinically Indicated" }),
    );
    await waitFor(() =>
      expect(conditionBox()).toHaveAccessibleName(/Total items selected: 2/),
    );

    expect(opened).toEqual([
      "Routine Call",
      "Clinically Indicated",
      "Previous abnormal smear",
    ]);
    expect(shownChoices()).toEqual(opened);
  });
});
