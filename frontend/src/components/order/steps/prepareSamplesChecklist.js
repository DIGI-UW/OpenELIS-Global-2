import { isPlausibleTemperature } from "./sections/handlingRules";
import { sampleTimesValid } from "../dateUtils";

/**
 * The complete level of Prepare Samples (FR-A7, FR-D7): what the "To
 * continue" checklist lists before Save and next. A sample type on the order;
 * for every sample still live (typed, not rejected) at least one test or
 * panel (the server refuses a sample without, OGC-1443), a container when the
 * catalog names containers for its tests (OGC-1611 FR-G8), and a collection date
 * and time not before the admission date, sample times that read hh:mm
 * (OGC-1657); and consent where the laboratory
 * requires it. The collector is optional (OGC-1419): many tubes arrive with no
 * name on them, so it never holds the step.
 */
export function prepareSamplesToContinue({
  samples = [],
  labNumber,
  consentSatisfied,
  intl,
}) {
  const sampleName = ({ sample, index }) =>
    `${labNumber || ""}-${index + 1} ${sample.sampleTypeName || ""}`.trim();
  const items = [];
  if (!samples.some((s) => s.sampleTypeId)) {
    items.push({
      id: "order.continue.item.sampleType",
      label: intl.formatMessage({ id: "order.continue.item.sampleType" }),
      targetId: "sampleType-0",
    });
  }
  samples
    .map((sample, index) => ({ sample, index }))
    .filter(({ sample }) => sample.sampleTypeId && !sample.sampleRejected)
    .forEach((entry) => {
      const { sample, index } = entry;
      if (!isPlausibleTemperature(sample.arrivalTemperature)) {
        items.push({
          id: `arrivalTemperature-${index}`,
          label: intl.formatMessage(
            { id: "order.continue.item.arrivalTemperature" },
            { sample: sampleName(entry) },
          ),
          targetId: `arrivalTemperature-${index}`,
        });
      }
      if (!sample.tests?.length && !sample.panels?.length) {
        items.push({
          id: `noTests-${index}`,
          label: intl.formatMessage(
            { id: "order.continue.item.noTestsOnSample" },
            { sample: sampleName(entry) },
          ),
          targetId: `sampleType-${index}`,
        });
      }
      if (sample.containerRequired && !sample.containerTypeId) {
        items.push({
          id: `container-${index}`,
          label: intl.formatMessage(
            { id: "order.continue.item.container" },
            { sample: sampleName(entry) },
          ),
          targetId: `containerType-${index}`,
        });
      }
      if (!sampleTimesValid(sample)) {
        items.push({
          id: `sampleTimes-${index}`,
          label: intl.formatMessage(
            { id: "order.continue.item.sampleTimes" },
            { sample: sampleName(entry) },
          ),
          targetId: `collectionTime-${index}`,
        });
      }
      if (!sample.collectionDate || !sample.collectionTime) {
        items.push({
          id: `collectionTime-${index}`,
          label: intl.formatMessage(
            { id: "order.continue.item.collectionTime" },
            { sample: sampleName(entry) },
          ),
          targetId: `collectionDate-${index}`,
        });
      }
    });
  if (!consentSatisfied) {
    items.push({
      id: "order.continue.item.consent",
      label: intl.formatMessage({ id: "order.continue.item.consent" }),
      targetId: "consent-section",
    });
  }
  return items;
}

/**
 * Whether the order has a person who can give consent. An EQA proficiency
 * sample has none, so it is neither held for consent (OGC-1483) nor asked for
 * it (OGC-1239).
 */
export function hasPersonToConsent(orderData = {}) {
  return !orderData?.sampleOrderItems?.isEQASample;
}

/**
 * Whether the laboratory's consent rule applies to this order. A site whose
 * regulator requires consent turns CONSENT_REQUIRED_FOR_COLLECTION on.
 */
export function consentApplies(configurationProperties = {}, orderData = {}) {
  return (
    configurationProperties.CONSENT_REQUIRED_FOR_COLLECTION === "true" &&
    hasPersonToConsent(orderData)
  );
}
