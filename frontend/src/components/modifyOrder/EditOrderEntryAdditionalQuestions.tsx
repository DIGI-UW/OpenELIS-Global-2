import React, {
  useEffect,
  useState,
  type ChangeEvent,
  type Dispatch,
  type SetStateAction,
} from "react";
import { Stack, InlineLoading } from "@carbon/react";
import { FormattedMessage } from "react-intl";
import "../../index.css";
import "../Style.css";
import { getFromOpenElisServer } from "../utils/Utils";
import {
  ProgramSelect,
  programDomainForOrder,
} from "../addOrder/OrderEntryAdditionalQuestions";
import Questionnaire from "../common/Questionnaire";
import {
  answeredQuestionnaireResponse,
  questionnaireAnswer,
} from "../common/questionnaireAnswers";
import type {
  ModifyOrderForm,
  ProgramQuestionnaire,
  ProgramQuestionnaireResponse,
} from "./types";

type QuestionnaireResult =
  | ProgramQuestionnaire
  | "Check server logs"
  | null
  | undefined;

interface EditOrderEntryAdditionalQuestionsProps {
  orderFormValues: ModifyOrderForm;
  setOrderFormValues?: Dispatch<SetStateAction<ModifyOrderForm>>;
}

/**
 * Modify Order's program step: the order's program and its questions with the
 * stored answers. A changed answer goes on the order the page saves
 * (OGC-1239); before, the form showed the change but never kept it, so the save
 * stored the answers Enter Order had stored. The questions load when the order
 * (its lab number and program) arrives, not again on each answer.
 */
const EditOrderEntryAdditionalQuestions = ({
  orderFormValues,
  setOrderFormValues = () => {
    console.debug("default setOrderFormValues change function does nothing");
  },
}: EditOrderEntryAdditionalQuestionsProps) => {
  const [questionnaire, setQuestionnaire] = useState<
    ProgramQuestionnaire | null | undefined
  >({});
  const [questionnaireResponse, setQuestionnaireResponse] = useState<
    ProgramQuestionnaireResponse | null | undefined
  >({});
  const [loading, setLoading] = useState(true);
  const programId = orderFormValues?.sampleOrderItems?.programId;
  const labNo = orderFormValues?.sampleOrderItems?.labNo;

  useEffect(() => {
    if (programId) {
      getFromOpenElisServer<QuestionnaireResult>(
        "/rest/program/" + programId + "/questionnaire",
        setDefaultAdditionalQuestions,
      );
    }
    if (labNo && !programId) {
      setLoading(false);
    }
  }, [programId, labNo]);

  const handleProgramSelection = (event: ChangeEvent<HTMLSelectElement>) => {
    if (!event.target.value) {
      setAdditionalQuestions(null);
      setOrderFormValues({
        ...orderFormValues,
        sampleOrderItems: {
          ...orderFormValues.sampleOrderItems,
          programId: "",
        },
      });
    } else {
      getFromOpenElisServer<QuestionnaireResult>(
        "/rest/program/" + event.target.value + "/questionnaire",
        setAdditionalQuestions,
      );
      setOrderFormValues({
        ...orderFormValues,
        sampleOrderItems: {
          ...orderFormValues.sampleOrderItems,
          programId: event.target.value,
        },
      });
    }
  };

  function convertQuestionnaireToResponse(
    questionnaire: ProgramQuestionnaire | null | undefined,
  ) {
    var items: NonNullable<ProgramQuestionnaireResponse["item"]> = [];
    if (questionnaire && "item" in questionnaire) {
      for (let i = 0; i < questionnaire.item!.length; i++) {
        let currentItem = questionnaire.item![i];
        items.push({
          linkId: currentItem.linkId,
          definition: currentItem.definition,
          text: currentItem.text,
          answer: [],
        });
      }

      var convertedQuestionnaireResponse = {
        resourceType: "QuestionnaireResponse",
        id: "",
        questionnaire: "Questionnaire/" + questionnaire.id,
        status: "in-progress",
        item: items,
      };
      return convertedQuestionnaireResponse;
    }
    return null;
  }

  function setAdditionalQuestions(res: QuestionnaireResult) {
    console.debug(res);
    if (res !== "Check server logs") {
      setQuestionnaire(res);
      var convertedQuestionnaireResponse = convertQuestionnaireToResponse(res);
      setQuestionnaireResponse(convertedQuestionnaireResponse);
    }
  }

  function setDefaultAdditionalQuestions(res: QuestionnaireResult) {
    console.debug(res);
    if (res !== "Check server logs") {
      setQuestionnaire(res);
      setQuestionnaireResponse(
        orderFormValues.sampleOrderItems.additionalQuestions,
      );
    }
    if (loading) {
      setLoading(false);
    }
  }

  const answerChange = (e: { target: { id: string; value: unknown } }) => {
    const answered = answeredQuestionnaireResponse(
      questionnaire,
      questionnaireResponse,
      e.target,
    );
    if (answered === questionnaireResponse) {
      return;
    }
    setQuestionnaireResponse(answered);
    setOrderFormValues((prev) => ({
      ...prev,
      sampleOrderItems: {
        ...prev.sampleOrderItems,
        additionalQuestions: answered,
      },
    }));
  };

  const getAnswer = (linkId: string) =>
    questionnaireAnswer(questionnaire, questionnaireResponse, linkId);

  return (
    <>
      <Stack gap={10}>
        <div className="orderLegendBody">
          <h3>
            <FormattedMessage id="label.program" />
          </h3>
          <ProgramSelect
            orderFormValues={orderFormValues}
            programChange={handleProgramSelection}
            editable={true}
            domain={programDomainForOrder(orderFormValues)}
          />
          <Questionnaire
            questionnaire={questionnaire}
            onAnswerChange={answerChange}
            getAnswer={getAnswer}
          />
          {questionnaireResponse && (
            <input
              type="hidden"
              name="additionalQuestions"
              value={String(questionnaireResponse)}
            />
          )}
          {loading && <InlineLoading />}
        </div>
      </Stack>
    </>
  );
};

export default EditOrderEntryAdditionalQuestions;
