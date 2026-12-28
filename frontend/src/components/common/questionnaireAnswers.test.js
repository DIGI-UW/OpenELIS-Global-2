import { describe, expect, it } from "vitest";
import {
  answeredQuestionnaireResponse,
  questionnaireAnswer,
} from "./questionnaireAnswers";

const questionnaire = {
  id: "q1",
  item: [
    {
      linkId: "source",
      text: "Source of Smear",
      type: "choice",
      answerOption: [{ valueString: "Cervix" }, { valueString: "Vault" }],
    },
    {
      linkId: "result",
      text: "HIV result",
      type: "choice",
      repeats: true,
      answerOption: [
        { valueCoding: { code: "POS", display: "Positive" } },
        { valueCoding: { code: "NEG", display: "Negative" } },
      ],
    },
    { linkId: "vaccinated", text: "Vaccinated?", type: "boolean" },
    { linkId: "notes", text: "Notes", type: "text" },
  ],
};

const stored = {
  resourceType: "QuestionnaireResponse",
  id: "7bdab396",
  questionnaire: "Questionnaire/q1",
  status: "completed",
  item: [
    {
      linkId: "source",
      text: "Source of Smear",
      answer: [{ valueString: "Cervix" }],
    },
    { linkId: "notes", text: "Notes", answer: [{ valueString: "first" }] },
  ],
};

const answerOf = (response, linkId) =>
  response.item.find((item) => item.linkId === linkId)?.answer;

describe("answeredQuestionnaireResponse (OGC-1239)", () => {
  it("replaces the answer of a question the response holds and keeps the rest", () => {
    const answered = answeredQuestionnaireResponse(questionnaire, stored, {
      id: "source",
      value: "Vault",
    });

    expect(answerOf(answered, "source")).toEqual([{ valueString: "Vault" }]);
    expect(answerOf(answered, "notes")).toEqual([{ valueString: "first" }]);
    expect(answered.id).toBe("7bdab396");
    expect(answered.status).toBe("completed");
  });

  it("leaves the response it was given untouched", () => {
    const before = JSON.stringify(stored);

    answeredQuestionnaireResponse(questionnaire, stored, {
      id: "source",
      value: "Vault",
    });

    expect(JSON.stringify(stored)).toBe(before);
  });

  it("adds a question the response does not hold yet", () => {
    const answered = answeredQuestionnaireResponse(questionnaire, stored, {
      id: "vaccinated",
      value: "false",
    });

    expect(answerOf(answered, "vaccinated")).toEqual([
      { valueBoolean: "false" },
    ]);
    expect(answered.item).toHaveLength(3);
  });

  it("starts a response for an order with no stored answers", () => {
    const answered = answeredQuestionnaireResponse(questionnaire, null, {
      id: "source",
      value: "Cervix",
    });

    expect(answered).toMatchObject({
      resourceType: "QuestionnaireResponse",
      questionnaire: "Questionnaire/q1",
      item: [{ linkId: "source", answer: [{ valueString: "Cervix" }] }],
    });
  });

  it("keeps every coded choice of a multi-select and drops an unknown one", () => {
    const answered = answeredQuestionnaireResponse(questionnaire, stored, {
      id: "result",
      value: [{ value: "POS" }, { value: "NEG" }, { value: "MAYBE" }],
    });

    expect(answerOf(answered, "result")).toEqual([
      { valueCoding: { code: "POS", display: "Positive" } },
      { valueCoding: { code: "NEG", display: "Negative" } },
    ]);
  });

  it("clears an answer emptied in the form", () => {
    const answered = answeredQuestionnaireResponse(questionnaire, stored, {
      id: "notes",
      value: "",
    });

    expect(answerOf(answered, "notes")).toEqual([]);
  });

  it("returns the response given for something that is not a question", () => {
    expect(
      answeredQuestionnaireResponse(questionnaire, stored, {
        id: "not-a-question",
        value: "x",
      }),
    ).toBe(stored);
  });
});

describe("questionnaireAnswer (OGC-1239)", () => {
  const answeredEverything = {
    ...stored,
    item: [
      ...stored.item,
      {
        linkId: "result",
        answer: [
          { valueCoding: { code: "POS", display: "Positive" } },
          { valueCoding: { code: "NEG", display: "Negative" } },
        ],
      },
      { linkId: "vaccinated", answer: [{ valueBoolean: false }] },
    ],
  };

  it("gives every stored choice of a multi-select, not only the first", () => {
    expect(
      questionnaireAnswer(questionnaire, answeredEverything, "result"),
    ).toEqual(["POS", "NEG"]);
  });

  it("gives a multi-select's plain-text choices by their text", () => {
    const plain = {
      item: [
        {
          linkId: "result",
          answer: [{ valueString: "Previous abnormal smear" }],
        },
      ],
    };

    expect(questionnaireAnswer(questionnaire, plain, "result")).toEqual([
      "Previous abnormal smear",
    ]);
  });

  it("gives an unanswered multi-select no choices", () => {
    expect(questionnaireAnswer(questionnaire, stored, "result")).toEqual([]);
    expect(questionnaireAnswer(questionnaire, null, "result")).toEqual([]);
  });

  it("gives a one-answer question its single answer", () => {
    expect(questionnaireAnswer(questionnaire, stored, "source")).toBe("Cervix");
    expect(questionnaireAnswer(questionnaire, stored, "notes")).toBe("first");
    expect(
      questionnaireAnswer(questionnaire, answeredEverything, "vaccinated"),
    ).toBe(false);
  });

  it("gives an unanswered or unknown question nothing", () => {
    expect(questionnaireAnswer(questionnaire, stored, "vaccinated")).toBe("");
    expect(questionnaireAnswer(questionnaire, stored, "not-a-question")).toBe(
      "",
    );
    expect(questionnaireAnswer(null, stored, "source")).toBe("");
  });
});
