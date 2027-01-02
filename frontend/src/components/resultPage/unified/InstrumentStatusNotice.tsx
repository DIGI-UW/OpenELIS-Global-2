import React from "react";
import { InlineNotification } from "@carbon/react";
import { useIntl } from "react-intl";
import type { IntlShape } from "react-intl";
import ServiceStatusTag, {
  SERVICE_STATUS_TAG,
  reasonSentence,
} from "../../analyzers/ServiceStatusTag";
import type { ServiceReason } from "../../analyzers/ServiceStatusTag";

/**
 * One instrument's service status summary as the server sends it
 * (`GET /rest/analyzer/service-status`); `status` is absent for a retired
 * instrument.
 */
export interface InstrumentStatus {
  analyzerId: string;
  status?: string | null;
  reasonCount?: number;
  firstReason?: ServiceReason | null;
}

/** Every instrument's status summary, by analyzer id. */
export const statusesById = (list: unknown): Record<string, InstrumentStatus> =>
  Object.fromEntries(
    (Array.isArray(list) ? (list as InstrumentStatus[]) : [])
      .filter((summary) => summary && summary.analyzerId)
      .map((summary) => [String(summary.analyzerId), summary]),
  );

/**
 * An instrument's name as an option of the instrument field, with its service
 * status in words (OGC-1015 FR-F2); the name alone when it has none.
 */
export const instrumentOption = (
  intl: IntlShape,
  name: string,
  status?: InstrumentStatus | null,
): string => {
  const tag = status?.status ? SERVICE_STATUS_TAG[status.status] : undefined;
  return tag
    ? intl.formatMessage(
        { id: "analyzer.picker.option" },
        { name, status: intl.formatMessage({ id: tag.id }) },
      )
    : name;
};

interface InstrumentStatusNoticeProps {
  status?: InstrumentStatus | null;
  testId: string;
  /** False where the Tag is already shown beside the instrument's name. */
  showTag?: boolean;
}

/**
 * OGC-1015 FR-F2: the service status of the instrument named for a result, as
 * its Tag, and one inline warning with the first reason when the instrument is
 * out of service. It stays selectable because the result may still need
 * recording. Nothing for an instrument without a status, nor for one in
 * service when the Tag is shown elsewhere.
 */
const InstrumentStatusNotice: React.FC<InstrumentStatusNoticeProps> = ({
  status,
  testId,
  showTag = true,
}) => {
  const intl = useIntl();
  if (!status?.status || !SERVICE_STATUS_TAG[status.status]) {
    return null;
  }
  if (!showTag && status.status !== "OUT_OF_SERVICE") {
    return null;
  }
  const more = (status.reasonCount || 0) - 1;
  const reason = status.firstReason
    ? [
        reasonSentence(intl, status.firstReason),
        more > 0
          ? intl.formatMessage(
              { id: "analyzer.service.moreReasons" },
              { count: more },
            )
          : "",
      ]
        .filter(Boolean)
        .join(" ")
    : "";
  return (
    <div className="instrumentStatusNotice" data-testid={testId}>
      {showTag && (
        <ServiceStatusTag
          status={status.status}
          size="sm"
          testId={`${testId}-tag`}
        />
      )}
      {status.status === "OUT_OF_SERVICE" && (
        <InlineNotification
          kind="warning"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({ id: "analyzer.picker.outOfService" })}
          subtitle={reason}
          data-testid={`${testId}-warning`}
        />
      )}
    </div>
  );
};

export default InstrumentStatusNotice;
