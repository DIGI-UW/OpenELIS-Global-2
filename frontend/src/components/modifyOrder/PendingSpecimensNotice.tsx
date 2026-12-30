import React, { useEffect, useState } from "react";
import { InlineNotification, Link, Stack } from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { getFromOpenElisServer } from "../utils/Utils";
import { prepareSamplesPath } from "../order/externalOrder";
import type { OrderSearchResult } from "./types";

interface RequestedSpecimen {
  id: string;
  typeOfSampleName?: string;
  requestedPanelNames?: string;
  requestedTestNames?: string;
  status?: string;
}

interface PendingSpecimens {
  lane: string;
  specimens: RequestedSpecimen[];
}

interface PendingSpecimensNoticeProps {
  labNumber?: string;
}

/** The panels then the tests a requested specimen carries, as one line. */
export const requestedNames = (specimen: RequestedSpecimen) =>
  [specimen.requestedPanelNames, specimen.requestedTestNames]
    .filter(Boolean)
    .join(", ");

/**
 * The specimens an order still asks for that are not prepared yet (OGC-1239).
 *
 * The order flow keeps what Enter Order asked for as requested specimens until
 * Prepare Samples turns them into samples. Modify Order edits samples only, so
 * an order entered but not prepared looked as if it had no tests, and a test
 * added here again was ordered twice once the samples were prepared. This names
 * them and links to the order flow steps that change or prepare them. Only the
 * clinical lane has a Prepare Samples step; Modify Order sends environmental
 * and vector orders to their own Enter step before this shows.
 */
const PendingSpecimensNotice = ({ labNumber }: PendingSpecimensNoticeProps) => {
  const intl = useIntl();
  const [pending, setPending] = useState<PendingSpecimens | null>(null);

  useEffect(() => {
    if (!labNumber) {
      return undefined;
    }
    let current = true;
    getFromOpenElisServer<OrderSearchResult>(
      `/rest/order/search?labNumber=${encodeURIComponent(labNumber)}`,
      (order) => {
        if (!current || !order?.id) {
          return;
        }
        getFromOpenElisServer<RequestedSpecimen[]>(
          `/rest/sample-type-requests/sample/${encodeURIComponent(order.id)}/pending`,
          (specimens) => {
            if (current && Array.isArray(specimens)) {
              setPending({
                lane: order.workflowType || "clinical",
                specimens,
              });
            }
          },
        );
      },
    );
    return () => {
      current = false;
    };
  }, [labNumber]);

  if (!pending || pending.specimens.length === 0) {
    return null;
  }

  return (
    <div
      className="orderLegendBody"
      data-testid="modify-order-pending-specimens"
    >
      <InlineNotification
        kind="info"
        lowContrast
        hideCloseButton
        title={intl.formatMessage({ id: "availabletests.pending.title" })}
        subtitle={intl.formatMessage({
          id: "availabletests.pending.subtitle",
        })}
      >
        <ul className="cds--inline-notification__subtitle">
          {pending.specimens.map((specimen) => (
            <li key={specimen.id}>
              <FormattedMessage
                id="availabletests.pending.item"
                values={{
                  sampleType: specimen.typeOfSampleName,
                  tests: requestedNames(specimen),
                }}
              />
            </li>
          ))}
        </ul>
      </InlineNotification>
      <Stack orientation="horizontal" gap={5}>
        <Link
          href={`/order/${pending.lane}/enter?order=${encodeURIComponent(labNumber!)}`}
        >
          <FormattedMessage id="order.step.enter" />
        </Link>
        {pending.lane === "clinical" && (
          <Link href={prepareSamplesPath(labNumber)}>
            <FormattedMessage id="order.step.prepare" />
          </Link>
        )}
      </Stack>
    </div>
  );
};

export default PendingSpecimensNotice;
