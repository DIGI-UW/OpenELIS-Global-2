/**
 * Fields that put the test, or its result, in a message. On a shared phone or
 * mailbox whoever reads a patient's message sees them (OGC-1503, FR-F2).
 */
export const DISCLOSING_TOKENS = ["[testName]", "[testResult]"];

const usesDisclosingToken = (text) =>
  typeof text === "string" &&
  DISCLOSING_TOKENS.some((token) => text.includes(token));

const hasMessage = (template) =>
  typeof template?.messageTemplate === "string" &&
  template.messageTemplate.trim() !== "";

/** Whether a template's subject or message names the test or its result. */
export function disclosesResult(template, { withSubject = true } = {}) {
  if (!template) {
    return false;
  }
  return (
    usesDisclosingToken(template.messageTemplate) ||
    (withSubject && usesDisclosingToken(template.subjectTemplate))
  );
}

/**
 * Whether a message a patient receives for this test names the test or its
 * result. Each patient channel uses the server's precedence: its own template,
 * then the test default, then the system default. SMS carries no subject.
 */
export function patientNoticeDiscloses({ config, systemDefault }) {
  const testDefault = hasMessage(config?.defaultPayloadTemplate)
    ? config.defaultPayloadTemplate
    : systemDefault;
  const received = (key) =>
    hasMessage(config?.[key]?.payloadTemplate)
      ? config[key].payloadTemplate
      : testDefault;
  return (
    disclosesResult(received("patientEmail")) ||
    disclosesResult(received("patientSMS"), { withSubject: false })
  );
}
