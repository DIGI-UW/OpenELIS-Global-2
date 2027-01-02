import type { ComponentType } from "react";
import type { IntlShape } from "react-intl";

/** A reason an instrument is out of service, as the server sends it. */
export interface ServiceReason {
  code: string;
  text?: string;
  date?: string | null;
  checkId?: string | null;
  eventId?: string | null;
  eventTypeLabel?: string | null;
  certificateNumber?: string | null;
  userName?: string | null;
  note?: string | null;
}

export interface ServiceStatusTagProps {
  status?: string | null;
  testId?: string;
  size?: "sm" | "md" | "lg";
}

export declare const SERVICE_STATUS_TAG: Record<
  string,
  { type: string; id: string }
>;

export declare const reasonSentence: (
  intl: IntlShape,
  reason: ServiceReason,
) => string;

declare const ServiceStatusTag: ComponentType<ServiceStatusTagProps>;

export default ServiceStatusTag;
