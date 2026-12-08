const isBlank = (value) =>
  value === "" || value === undefined || value === null;

const answersFor = (questionnaireItem, value) => {
  if (isBlank(value)) {
    return [];
  }
  switch (questionnaireItem.type) {
    case "boolean":
      return [{ valueBoolean: value }];
    case "decimal":
      return [{ valueDecimal: value }];
    case "integer":
      return [{ valueInteger: value }];
    case "date":
      return [{ valueDate: value }];
    case "time":
      return [{ valueTime: value }];
    case "string":
    case "text":
      return [{ valueString: value }];
    case "quantity":
      return [{ valueQuantity: value }];
    case "choice": {
      const chosen = Array.isArray(value) ? value : [{ value }];
      return chosen.flatMap((choice) => {
        const picked = choice?.value ?? choice;
        const coded = questionnaireItem.answerOption?.find(
          (option) => option?.valueCoding?.code === picked,
        );
        if (coded) {
          return [{ valueCoding: coded.valueCoding }];
        }
        const plain = questionnaireItem.answerOption?.find(
          (option) => option?.valueString === picked,
        );
        return plain ? [{ valueString: plain.valueString }] : [];
      });
    }
    default:
      return [];
  }
};

const choiceValue = (answer) =>
  answer?.valueCoding?.code ?? answer?.valueString ?? "";

/**
 * A question's stored answer as the shared Questionnaire form shows it: the
 * value of a one-answer question, or "" when it has none; for a multi-select
 * (a choice that repeats) the list of every choice held, which is empty when
 * none is (OGC-1239: reading only the first choice showed a multi-select
 * empty on Modify Order, and the next pick there dropped the stored ones).
 */
export const questionnaireAnswer = (questionnaire, response, linkId) => {
  const questionnaireItem = questionnaire?.item?.find(
    (item) => item.linkId === linkId,
  );
  const answers =
    response?.item?.find((item) => item.linkId === linkId)?.answer ?? [];
  if (
    questionnaireItem?.type === "choice" &&
    questionnaireItem.repeats === true
  ) {
    return answers.map(choiceValue).filter((value) => value !== "");
  }
  const answer = answers[0];
  if (!questionnaireItem || !answer) {
    return "";
  }
  switch (questionnaireItem.type) {
    case "boolean":
      return answer.valueBoolean ?? "";
    case "decimal":
      return answer.valueDecimal ?? "";
    case "integer":
      return answer.valueInteger ?? "";
    case "date":
      return answer.valueDate ?? "";
    case "time":
      return answer.valueTime ?? "";
    case "string":
    case "text":
      return answer.valueString ?? "";
    case "quantity":
      return answer.valueQuantity ?? "";
    case "choice":
      return choiceValue(answer);
    default:
      return "";
  }
};

/**
 * The questionnaire response with one question answered from a change of the
 * shared Questionnaire form: `{ id, value }` is the event target, `id` the
 * question's linkId (OGC-1239).
 *
 * Returns a new response and leaves the one given untouched. A response that
 * does not hold the question yet (answers stored before the question was added,
 * or none stored at all) gains it. A change to something that is not a question
 * of the questionnaire returns the response given.
 */
export const answeredQuestionnaireResponse = (
  questionnaire,
  response,
  { id, value },
) => {
  const questionnaireItem = questionnaire?.item?.find(
    (item) => item.linkId === id,
  );
  if (!questionnaireItem) {
    return response;
  }
  const items = Array.isArray(response?.item) ? response.item : [];
  const answer = answersFor(questionnaireItem, value);
  const held = items.some((item) => item.linkId === id);
  return {
    resourceType: "QuestionnaireResponse",
    id: "",
    questionnaire: "Questionnaire/" + questionnaire.id,
    status: "in-progress",
    ...(response || {}),
    item: held
      ? items.map((item) => (item.linkId === id ? { ...item, answer } : item))
      : [
          ...items,
          {
            linkId: id,
            definition: questionnaireItem.definition,
            text: questionnaireItem.text,
            answer,
          },
        ],
  };
};
