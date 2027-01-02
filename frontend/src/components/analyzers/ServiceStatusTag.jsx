import React from "react";
import { useIntl } from "react-intl";
import { Tag } from "@carbon/react";
import { CheckmarkFilled, ErrorFilled } from "@carbon/icons-react";

/** Carbon Tag colour, icon and message key per service status. */
export const SERVICE_STATUS_TAG = {
  IN_SERVICE: {
    type: "green",
    icon: CheckmarkFilled,
    id: "analyzer.service.inService",
  },
  RESTRICTED: {
    type: "warm-gray",
    icon: ErrorFilled,
    id: "analyzer.service.restricted",
  },
  OUT_OF_SERVICE: {
    type: "red",
    icon: ErrorFilled,
    id: "analyzer.service.outOfService",
  },
};

/**
 * An instrument's service status (OGC-1015 FR-D1) as a Tag with its icon and
 * word, never colour alone; nothing for a retired instrument.
 */
const ServiceStatusTag = ({ status, testId, size }) => {
  const intl = useIntl();
  const tag = SERVICE_STATUS_TAG[status];
  if (!tag) {
    return null;
  }
  return (
    <Tag type={tag.type} size={size} renderIcon={tag.icon} data-testid={testId}>
      {intl.formatMessage({ id: tag.id })}
    </Tag>
  );
};

/**
 * One reason an instrument is out of service as a sentence in the user's
 * language, from the values the server sends with it.
 */
export const reasonSentence = (intl, reason) =>
  intl.formatMessage(
    { id: `analyzer.service.reason.${reason.code}` },
    {
      type: reason.eventTypeLabel || "",
      certificate: reason.certificateNumber || "",
      date: reason.date || "",
      user: reason.userName || "",
      note: reason.note || "",
    },
  );

export default ServiceStatusTag;
