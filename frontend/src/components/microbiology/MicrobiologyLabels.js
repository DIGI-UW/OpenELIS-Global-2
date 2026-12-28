export const formatMicrobiologyEnum = (value, intl) => {
  if (!value) {
    return "";
  }

  // i18n-keys: microbiology.enum.*
  const messageId = `microbiology.enum.${String(value)}`;
  return intl.formatMessage({ id: messageId, defaultMessage: String(value) });
};
export const formatMicrobiologyActivityNote = (activity, intl) => {
  if (
    activity?.activityType === "CULTURE_PROTOCOL_CHANGED" &&
    activity.structuredData
  ) {
    try {
      const details = JSON.parse(activity.structuredData);
      if (details.toMethodName && details.reason) {
        return intl.formatMessage(
          { id: "microbiology.case.timeline.protocolChanged" },
          {
            from:
              details.fromMethodName ||
              intl.formatMessage({ id: "microbiology.protocol.noneTitle" }),
            to: details.toMethodName,
            reason: details.reason,
          },
        );
      }
    } catch {
      // Historical malformed JSON falls back to the stored legacy note.
    }
  }
  if (
    ["REQUEST_OWNED", "REQUEST_FULFILLED"].includes(activity?.activityType) &&
    activity.structuredData
  ) {
    try {
      const { testName, specimen } = JSON.parse(activity.structuredData);
      if (testName && specimen) {
        return intl.formatMessage(
          { id: "microbiology.case.timeline.testOnSpecimen" },
          { test: testName, specimen },
        );
      }
    } catch {}
  }
  return activity?.note || "";
};

export const formatCulturePurpose = (intl, value, purposes = []) => {
  if (["CLINICAL_DIAGNOSTIC", "DIAGNOSTIC"].includes(value)) {
    return intl.formatMessage({ id: "microbiology.culturePurpose.clinical" });
  }
  if (["ACTIVE_SCREENING", "SCREENING"].includes(value)) {
    return intl.formatMessage({ id: "microbiology.culturePurpose.screening" });
  }
  if (!value) {
    return intl.formatMessage({
      id: "microbiology.culturePurpose.unspecified",
    });
  }
  return culturePurposeLabel(intl, value, purposes);
};

export const culturePurposeLabel = (intl, value, purposes = []) => {
  const purpose = purposes.find((option) => option.code === value);
  const key = purpose
    ? purpose.displayKey
    : `microbiology.case.purpose.${value}`;
  if (key && intl.messages[key]) {
    return intl.formatMessage({ id: key });
  }
  return purpose?.displayName || value;
};
