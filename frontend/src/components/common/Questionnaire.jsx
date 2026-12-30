import React, { useMemo } from "react";
import { useIntl } from "react-intl";
import {
  FilterableMultiSelect,
  Select,
  SelectItem,
  TextInput,
} from "@carbon/react";
import { format } from "date-fns";
import CustomDatePicker from "./CustomDatePicker";
import useSiteDateFormat from "./useSiteDateFormat";

/**
 * The choices of each multi-select question, by linkId, built once per
 * questionnaire. Carbon keeps the chosen options first in an open list by
 * comparing them by reference, so options built again on every render let the
 * list sort itself again under the pointer after each pick (OGC-1239).
 */
const multiSelectChoices = (questionnaire) => {
  const choices = new Map();
  (questionnaire?.item ?? []).forEach((item) => {
    if (
      item.type == "choice" &&
      item.repeats === true &&
      "answerOption" in item
    ) {
      const options = [];
      item.answerOption.forEach((answerOption) => {
        if ("valueString" in answerOption) {
          options.push({
            value: answerOption.valueString,
            text: answerOption.valueString,
            id: answerOption.valueString,
          });
        }
        if ("valueCoding" in answerOption) {
          options.push({
            value: answerOption.valueCoding.code,
            text: answerOption.valueCoding.display,
            id: answerOption.valueCoding.code,
          });
        }
      });
      choices.set(item.linkId, options);
    }
  });
  return choices;
};

/**
 * A program's questions with the answers `getAnswer(linkId)` gives. Every
 * question shows that answer on each render, a multi-select included: it shows
 * the list of choices `getAnswer` gives for it, so answers that arrive after the
 * form is drawn (an order opened on Modify Order) show, and a pick adds to them
 * (OGC-1239).
 */
const Questionnaire = ({
  questionnaire,
  onAnswerChange = () => {
    console.debug("default onAnswerChange function does nothing");
  },
  getAnswer = () => {
    console.debug("default getAnswer function does nothing");
  },
}) => {
  const intl = useIntl();
  const { formatIsoDate, parseDate } = useSiteDateFormat();

  // The picker speaks the site's date format, the answer is stored as
  // YYYY-MM-DD. Text that names no real date is not passed on.
  const handleDateChange = (linkId, text) => {
    if (text === "") {
      onAnswerChange({ target: { id: linkId, value: "" } });
      return;
    }
    const date = parseDate(text);
    if (date) {
      onAnswerChange({
        target: { id: linkId, value: format(date, "yyyy-MM-dd") },
      });
    }
  };

  const getSelectOption = (answerOption, index) => {
    if ("valueString" in answerOption) {
      return (
        <SelectItem
          key={index}
          value={answerOption.valueString}
          text={answerOption.valueString}
        />
      );
    } else if ("valueCoding" in answerOption) {
      return (
        <SelectItem
          key={index}
          value={answerOption.valueCoding.code}
          text={answerOption.valueCoding.display}
        />
      );
    } else {
      return <></>;
    }
  };

  const choicesByLinkId = useMemo(
    () => multiSelectChoices(questionnaire),
    [questionnaire],
  );

  const renderQuestion = (item) => {
    const options = choicesByLinkId.get(item.linkId) ?? [];

    const selectedChoices = (linkId) => {
      const answer = getAnswer(linkId);
      if (answer === undefined || answer === null || answer === "") {
        return [];
      }
      const chosen = Array.isArray(answer) ? answer : [answer];
      return chosen.map((val) => {
        const picked = val?.value ?? val;
        return (
          options.find((opt) => opt.value === picked) || {
            id: picked,
            value: picked,
            text: picked,
          }
        );
      });
    };

    return (
      <>
        <div className="inputText">
          {item.type == "boolean" && (
            <Select
              id={item.linkId}
              className="inputText"
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId)}
            >
              <SelectItem
                disabled
                value=""
                text={intl.formatMessage({ id: "select.default.option.label" })}
              />
              <SelectItem value="" text="" />
              <SelectItem
                value="true"
                text={intl.formatMessage({ id: "yes.option" })}
              />
              <SelectItem
                value="false"
                text={intl.formatMessage({ id: "no.option" })}
              />
            </Select>
          )}
          {item.type == "choice" && item.repeats !== true && (
            <Select
              id={item.linkId}
              labelText={item.text}
              value={getAnswer(item.linkId)}
              onChange={onAnswerChange}
            >
              <SelectItem
                disabled
                value=""
                text={intl.formatMessage({ id: "select.default.option.label" })}
              />
              <SelectItem value="" text="" />
              {"answerOption" in item &&
                item.answerOption.map((answerOption, index) =>
                  getSelectOption(answerOption, index),
                )}
            </Select>
          )}
          {item.type == "choice" && item.repeats === true && (
            <FilterableMultiSelect
              id={item.linkId}
              titleText={item.text}
              label=""
              items={options}
              itemToString={(option) => (option ? option.text : "")}
              onChange={(changes) => {
                var e = { target: {} };
                e.target.id = item.linkId;
                e.target.value = changes.selectedItems;
                onAnswerChange(e);
              }}
              selectedItems={selectedChoices(item.linkId)}
              selectionFeedback="top-after-reopen"
            />
          )}
          {item.type == "integer" && (
            <TextInput
              id={item.linkId}
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId) || ""}
              type="number"
              step="1"
              pattern="\d+"
            />
          )}
          {item.type == "decimal" && (
            <TextInput
              id={item.linkId}
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId) || ""}
              type="number"
              step="0.01"
            />
          )}
          {item.type == "date" && (
            <CustomDatePicker
              id={item.linkId}
              className="questionnaireDate"
              labelText={item.text}
              onChange={(text) => handleDateChange(item.linkId, text)}
              value={formatIsoDate(getAnswer(item.linkId))}
              updateStateValue
            />
          )}
          {item.type == "time" && (
            <TextInput
              id={item.linkId}
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId) || ""}
              type="time"
            />
          )}
          {item.type == "string" && (
            <TextInput
              id={item.linkId}
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId) || ""}
              type="text"
            />
          )}
          {item.type == "text" && (
            <TextInput
              id={item.linkId}
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId) || ""}
              type="text"
            />
          )}
          {item.type == "quantity" && (
            <TextInput
              id={item.linkId}
              labelText={item.text}
              onChange={onAnswerChange}
              value={getAnswer(item.linkId) || ""}
              type="number"
            />
          )}
        </div>
      </>
    );
  };
  if (questionnaire) {
    var inputs =
      "item" in questionnaire &&
      questionnaire.item.map((item, index) => {
        return <span key={index}>{renderQuestion(item)}</span>;
      });

    var groups = [];
    var children = [];
    var i = 0;
    for (; i < inputs.length; i++) {
      children.push(inputs[i]);
      if (children.length === 2) {
        groups.push(
          <div className="formInlineDiv" key={"group_" + i}>
            {children}
          </div>,
        );
        children = [];
      }
    }
    if (children.length > 0) {
      groups.push(
        <div className="formInlineDiv" key={"group_" + i}>
          {children}
        </div>,
      );
    }

    return <div className="extraQuestions">{groups}</div>;
  } else {
    return <></>;
  }
};

export default Questionnaire;
