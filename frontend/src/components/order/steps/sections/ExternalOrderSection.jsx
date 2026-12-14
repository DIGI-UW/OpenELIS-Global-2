import React from "react";
import { useIntl } from "react-intl";
import { InlineLoading, InlineNotification, Stack, Tile } from "@carbon/react";
import SearchableSelect from "../../../common/SearchableSelect";
import { EXTERNAL_ORDER_STATUS } from "../../useExternalOrder";

export const awaitingSpecimenFieldId = (index) => `awaitingSpecimen-${index}`;

/**
 * Where the electronic order an Enter step was opened from stands: loading,
 * filled in, or why nothing was filled in. Tests and panels the order names
 * without a sample type wait here until the user chooses one.
 */
const ExternalOrderSection = ({ externalOrder, isReadOnly = false }) => {
  const intl = useIntl();
  const { status, externalOrderId } = externalOrder;
  if (status === EXTERNAL_ORDER_STATUS.NONE) {
    return null;
  }
  const values = { id: externalOrderId };

  if (status === EXTERNAL_ORDER_STATUS.LOADING) {
    return (
      <Tile className="order-section" data-testid="external-order-section">
        <InlineLoading
          status="active"
          description={intl.formatMessage(
            { id: "order.externalOrder.loading" },
            values,
          )}
        />
      </Tile>
    );
  }

  if (
    status === EXTERNAL_ORDER_STATUS.DISABLED ||
    status === EXTERNAL_ORDER_STATUS.FAILED
  ) {
    const disabled = status === EXTERNAL_ORDER_STATUS.DISABLED;
    return (
      <div data-testid="external-order-section">
        <InlineNotification
          kind={disabled ? "warning" : "error"}
          lowContrast
          hideCloseButton
          title={intl.formatMessage(
            {
              id: disabled
                ? "order.externalOrder.disabled.title"
                : "order.externalOrder.failed.title",
            },
            values,
          )}
          subtitle={[
            externalOrder.message,
            intl.formatMessage({
              id: disabled
                ? "order.externalOrder.disabled.body"
                : "order.externalOrder.failed.body",
            }),
          ]
            .filter(Boolean)
            .join(" ")}
          data-testid={`external-order-${status}`}
        />
      </div>
    );
  }

  return (
    <Tile className="order-section" data-testid="external-order-section">
      <Stack gap={5}>
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage(
            { id: "order.externalOrder.loaded.title" },
            values,
          )}
          subtitle={intl.formatMessage({
            id: "order.externalOrder.loaded.body",
          })}
          data-testid="external-order-loaded"
        />
        {externalOrder.alert && (
          <InlineNotification
            kind="warning"
            lowContrast
            hideCloseButton
            title={intl.formatMessage({ id: "order.externalOrder.alert" })}
            subtitle={externalOrder.alert}
            data-testid="external-order-alert"
          />
        )}
        {externalOrder.patientNotFound && (
          <InlineNotification
            kind="warning"
            lowContrast
            hideCloseButton
            title={intl.formatMessage({
              id: "order.externalOrder.patientNotFound",
            })}
            data-testid="external-order-patient-not-found"
          />
        )}
        {externalOrder.awaitingSpecimen.length > 0 && (
          <div data-testid="external-order-awaiting">
            <h5>
              {intl.formatMessage({ id: "order.externalOrder.awaiting.title" })}
            </h5>
            <p className="helper-text">
              {intl.formatMessage({ id: "order.externalOrder.awaiting.body" })}
            </p>
            {externalOrder.awaitingSpecimen.map((item, index) => (
              <SearchableSelect
                key={`${item.kind}-${item.id}-${item.name}`}
                id={awaitingSpecimenFieldId(index)}
                labelText={intl.formatMessage(
                  { id: "order.externalOrder.awaiting.label" },
                  { name: item.name },
                )}
                placeholder={intl.formatMessage({
                  id: "order.externalOrder.awaiting.placeholder",
                })}
                options={item.choices.map((choice) => ({
                  id: choice.sampleTypeId,
                  value: choice.sampleTypeName,
                }))}
                value=""
                disabled={isReadOnly}
                onChange={(sampleTypeId) => {
                  if (sampleTypeId) {
                    externalOrder.chooseSampleType(item, sampleTypeId);
                  }
                }}
              />
            ))}
          </div>
        )}
      </Stack>
    </Tile>
  );
};

export default ExternalOrderSection;
