import React, { useEffect, useState } from "react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  Checkbox,
  InlineNotification,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Toggletip,
  ToggletipButton,
  ToggletipContent,
} from "@carbon/react";
import { Information } from "@carbon/icons-react";
import { getFromOpenElisServer } from "../../../utils/Utils";
import {
  anyTicked,
  choiceFor,
  needsReadyNotice,
  resultCount,
  withChoice,
  withDefaults,
} from "../../patientMessageChoices";
import "./PatientMessagesSection.css";

const SETTING_LABELS = {
  NOTICE_ONLY: "label.delivery.order.patientMessages.noticeOnly",
  ON_REQUEST: "label.delivery.order.patientMessages.onRequest",
  BY_DEFAULT: "label.delivery.order.patientMessages.byDefault",
};

/**
 * The order's patient messages (OGC-1506 FR-F1, FR-F3, FR-F4): one row per
 * test with the test's Patient messages setting, a Patient SMS and a Patient
 * email box under the label "Patient agreed to receive messages from the lab",
 * and "Include the result". The tick is the patient's consent; each tick and
 * untick is recorded in the order history when the order is saved.
 *
 * - A ticked box asks for one "results ready" notice when every result of the
 *   order is released.
 * - "Include the result" beside a ticked box sends that test's result as soon
 *   as it is validated. It is disabled for a test the lab sends to patients as
 *   a ready notice only.
 * - A test whose setting is "Result by default" and that nobody answered yet
 *   starts with the SMS box and "Include the result" ticked when the patient
 *   has a phone number.
 *
 * @param {Array<{id: string, name: string}>} tests the order's tests
 * @param {Array<{testId: string, sms: boolean, email: boolean, includeResult: boolean}>} choices
 * @param {Function} onChange receives the new choices
 * @param {boolean} hasContact whether the patient has a phone number or email;
 *   undefined when it is not known
 * @param {boolean} hasPhone whether the patient has a phone number a text can
 *   go to
 */
const PatientMessagesSection = ({
  tests = [],
  choices = [],
  onChange,
  hasContact,
  hasPhone = false,
  isReadOnly = false,
}) => {
  const intl = useIntl();
  const [settings, setSettings] = useState({});
  const testKey = tests
    .map((test) => String(test.id))
    .sort()
    .join(",");

  useEffect(() => {
    if (!testKey) {
      return undefined;
    }
    const controller = new AbortController();
    getFromOpenElisServer(
      `/rest/order/patient-message-settings?testIds=${encodeURIComponent(testKey)}`,
      (response) => {
        if (
          response &&
          typeof response === "object" &&
          !Array.isArray(response)
        ) {
          setSettings(response);
        }
      },
      controller.signal,
    );
    return () => controller.abort();
  }, [testKey]);

  useEffect(() => {
    if (isReadOnly || !onChange) {
      return;
    }
    const started = withDefaults(choices, tests, settings, hasPhone);
    if (started !== choices) {
      onChange(started);
    }
  }, [settings, hasPhone, testKey, choices, isReadOnly]);

  if (tests.length === 0) {
    return null;
  }
  const ticked = anyTicked(tests, choices);
  const results = resultCount(tests, choices, settings);
  const notice = needsReadyNotice(tests, choices, settings);
  const change =
    (testId, box) =>
    (_event, { checked }) =>
      onChange(withChoice(choices, testId, box, checked));
  const notAllowed = intl.formatMessage({
    id: "message.delivery.order.resultNotAllowed",
  });

  return (
    <div data-testid="patient-messages-section">
      <h4 className="section-title">
        <FormattedMessage id="order.result.reporting.heading" />
      </h4>
      <p id="patient-messages-consent" className="cds--label">
        <FormattedMessage id="label.delivery.order.patientConsent" />
      </p>
      <Table size="sm" aria-describedby="patient-messages-consent">
        <TableHead>
          <TableRow>
            <TableHeader>
              <FormattedMessage id="common.test" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.delivery.order.col.patientMessages" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.delivery.order.col.patientSms" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.delivery.order.col.patientEmail" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.delivery.order.col.includeResult" />
            </TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          {tests.map((test) => {
            const choice = choiceFor(choices, test.id);
            const setting = settings?.[test.id];
            const noticeOnly = setting === "NOTICE_ONLY";
            return (
              <TableRow key={test.id}>
                <TableCell>{test.name}</TableCell>
                <TableCell data-testid={`patient-messages-setting-${test.id}`}>
                  {SETTING_LABELS[setting] && (
                    <FormattedMessage id={SETTING_LABELS[setting]} />
                  )}
                </TableCell>
                <TableCell>
                  <Checkbox
                    id={`patient-sms-${test.id}`}
                    labelText={intl.formatMessage(
                      { id: "label.delivery.order.patientSmsFor" },
                      { test: test.name },
                    )}
                    hideLabel
                    checked={choice.sms}
                    disabled={isReadOnly}
                    onChange={change(test.id, "sms")}
                  />
                </TableCell>
                <TableCell>
                  <Checkbox
                    id={`patient-email-${test.id}`}
                    labelText={intl.formatMessage(
                      { id: "label.delivery.order.patientEmailFor" },
                      { test: test.name },
                    )}
                    hideLabel
                    checked={choice.email}
                    disabled={isReadOnly}
                    onChange={change(test.id, "email")}
                  />
                </TableCell>
                <TableCell>
                  <div className="patient-messages-include">
                    <Checkbox
                      id={`include-result-${test.id}`}
                      labelText={intl.formatMessage(
                        { id: "label.delivery.order.includeResultFor" },
                        { test: test.name },
                      )}
                      hideLabel
                      checked={choice.includeResult && !noticeOnly}
                      disabled={
                        isReadOnly ||
                        noticeOnly ||
                        !(choice.sms || choice.email)
                      }
                      onChange={change(test.id, "includeResult")}
                    />
                    {noticeOnly && (
                      <>
                        <span
                          className="patient-messages-not-allowed"
                          data-testid={`include-result-not-allowed-${test.id}`}
                        >
                          <FormattedMessage id="label.delivery.order.notAllowed" />
                        </span>
                        <Toggletip align="bottom" autoAlign>
                          <ToggletipButton label={notAllowed}>
                            <Information />
                          </ToggletipButton>
                          <ToggletipContent>
                            <p>{notAllowed}</p>
                          </ToggletipContent>
                        </Toggletip>
                      </>
                    )}
                  </div>
                </TableCell>
              </TableRow>
            );
          })}
        </TableBody>
      </Table>
      {ticked && hasContact === false && (
        <InlineNotification
          kind="warning"
          lowContrast
          hideCloseButton
          data-testid="patient-messages-no-contact"
          title={intl.formatMessage({
            id: "message.delivery.order.noPatientContact",
          })}
        />
      )}
      {ticked && results > 0 && (
        <p
          className="patient-messages-line"
          data-testid="patient-messages-summary-results"
        >
          <FormattedMessage
            id="message.delivery.order.summary.results"
            values={{ count: results }}
          />
        </p>
      )}
      {ticked && notice && (
        <p
          className="patient-messages-line"
          data-testid="patient-messages-summary"
        >
          <FormattedMessage id="message.delivery.order.summary.notice" />
        </p>
      )}
      {ticked && !notice && (
        <p
          className="patient-messages-line"
          data-testid="patient-messages-summary-no-notice"
        >
          <FormattedMessage id="message.delivery.order.summary.noNotice" />
        </p>
      )}
    </div>
  );
};

export default PatientMessagesSection;
