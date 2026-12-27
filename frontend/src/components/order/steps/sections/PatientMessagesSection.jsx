import React from "react";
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
} from "@carbon/react";
import { anyTicked, choiceFor, withChoice } from "../../patientMessageChoices";

/**
 * The order's patient messages (OGC-1506 FR-F1): one row per test with a
 * Patient SMS and a Patient email box, under the label "Patient agreed to
 * receive messages from the lab". The tick is the patient's consent; each tick
 * and untick is recorded in the order history when the order is saved. A
 * ticked box asks for one "results ready" notice when every result of the order
 * is released.
 *
 * @param {Array<{id: string, name: string}>} tests the order's tests
 * @param {Array<{testId: string, sms: boolean, email: boolean}>} choices
 * @param {Function} onChange receives the new choices
 * @param {boolean} hasContact whether the patient has a phone number or email;
 *   undefined when it is not known
 */
const PatientMessagesSection = ({
  tests = [],
  choices = [],
  onChange,
  hasContact,
  isReadOnly = false,
}) => {
  const intl = useIntl();
  if (tests.length === 0) {
    return null;
  }
  const ticked = anyTicked(tests, choices);
  const change =
    (testId, channel) =>
    (_event, { checked }) =>
      onChange(withChoice(choices, testId, channel, checked));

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
              <FormattedMessage id="label.delivery.order.col.patientSms" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.delivery.order.col.patientEmail" />
            </TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          {tests.map((test) => {
            const choice = choiceFor(choices, test.id);
            return (
              <TableRow key={test.id}>
                <TableCell>{test.name}</TableCell>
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
      {ticked && (
        <p data-testid="patient-messages-summary">
          <FormattedMessage id="message.delivery.order.summary.notice" />
        </p>
      )}
    </div>
  );
};

export default PatientMessagesSection;
