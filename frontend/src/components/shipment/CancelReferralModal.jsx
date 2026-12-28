import { useState, useContext, useRef } from "react";
import { Modal, TextArea, InlineNotification } from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { NotificationContext } from "../layout/Layout";
import { putToOpenElisServerFullResponse } from "../utils/Utils";

const CancelReferralModal = ({
  open,
  onClose,
  sample,
  onSuccess,
  onPartialSuccess,
}) => {
  const intl = useIntl();
  const { addNotification } = useContext(NotificationContext);

  const [reason, setReason] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState(null);
  const completedRef = useRef({ sample: null, ids: [] });

  const referralTests = Array.isArray(sample?.referralTests)
    ? sample.referralTests
    : [];

  const destinationOrganizations = [
    ...new Set(
      referralTests.map((t) => t?.organizationName?.trim()).filter(Boolean),
    ),
  ];
  const destinationDisplay =
    destinationOrganizations.length > 0
      ? destinationOrganizations.join(", ")
      : sample?.destinationFacilityName || "-";

  const testNames = referralTests
    .map((t) => t?.testName?.trim())
    .filter(Boolean);
  const referralTestDisplay =
    testNames.length > 0
      ? testNames.join(", ")
      : sample?.referralTestName || "-";

  const cancelSingleReferral = (referralId, payload) =>
    new Promise((resolve) => {
      putToOpenElisServerFullResponse(
        `/rest/unassigned-sample/${referralId}/cancel`,
        payload,
        (response) => resolve(response),
      );
    });

  const handleSubmit = async () => {
    const trimmedReason = reason.trim();
    if (!trimmedReason) {
      setError(intl.formatMessage({ id: "shipment.error.reasonRequired" }));
      return;
    }

    const allReferralIds = [
      ...new Set(referralTests.map((t) => t?.referralId).filter(Boolean)),
    ];
    if (allReferralIds.length === 0 && sample?.referralId) {
      allReferralIds.push(sample.referralId);
    }

    if (allReferralIds.length === 0) {
      setError(intl.formatMessage({ id: "shipment.error.noReferralId" }));
      return;
    }

    if (completedRef.current.sample !== sample) {
      completedRef.current = { sample, ids: [] };
    }
    const completedIds = completedRef.current.ids;
    const pendingReferralIds = allReferralIds.filter(
      (id) => !completedIds.includes(id),
    );

    setSubmitting(true);
    setError(null);

    const payload = JSON.stringify({ reason: trimmedReason });
    const succeededIds = [...completedIds];

    try {
      for (const referralId of pendingReferralIds) {
        const response = await cancelSingleReferral(referralId, payload);
        if (!response?.ok) {
          const errorText = response ? await response.text() : "";
          const errorMessage =
            errorText ||
            intl.formatMessage({ id: "shipment.error.cancelReferral" });
          completedRef.current = { sample, ids: succeededIds };
          setError(errorMessage);
          addNotification({
            kind: "error",
            title: intl.formatMessage({ id: "notification.error" }),
            message: errorMessage,
          });
          return;
        }
        succeededIds.push(referralId);
      }

      completedRef.current = { sample, ids: [] };
      addNotification({
        kind: "success",
        title: intl.formatMessage({ id: "notification.success" }),
        message: intl.formatMessage({
          id: "shipment.notification.referralCancelled",
        }),
      });

      if (onSuccess) {
        onSuccess();
      }
      onClose();
    } catch {
      completedRef.current = { sample, ids: succeededIds };
      const errorMessage = intl.formatMessage({
        id: "shipment.error.cancelReferral",
      });
      setError(errorMessage);
      addNotification({
        kind: "error",
        title: intl.formatMessage({ id: "notification.error" }),
        message: errorMessage,
      });
    } finally {
      setSubmitting(false);
    }
  };

  const handleClose = () => {
    if (completedRef.current.ids.length > 0) {
      const completedIds = [...completedRef.current.ids];
      completedRef.current = { sample, ids: [] };
      if (onPartialSuccess) {
        onPartialSuccess(completedIds);
      } else if (onSuccess) {
        onSuccess();
      }
    }
    onClose();
  };

  return (
    <Modal
      open={open}
      onRequestClose={handleClose}
      onRequestSubmit={handleSubmit}
      modalHeading={intl.formatMessage({
        id: "shipment.modal.cancelReferral.title",
      })}
      primaryButtonText={intl.formatMessage({
        id: "shipment.action.cancelReferral",
      })}
      secondaryButtonText={intl.formatMessage({ id: "label.cancel" })}
      primaryButtonDisabled={submitting || !reason.trim()}
      danger
    >
      {error && (
        <InlineNotification
          kind="error"
          title={intl.formatMessage({ id: "notification.error" })}
          subtitle={error}
          lowContrast
          hideCloseButton
        />
      )}

      <div style={{ marginBottom: "1rem" }}>
        <p>
          <strong>
            <FormattedMessage id="sample.label.accessionNumber" />:
          </strong>{" "}
          {sample?.accessionNumber}
        </p>
        {sample?.typeOfSample && (
          <p>
            <strong>
              <FormattedMessage id="sample.label.typeOfSample" />:
            </strong>{" "}
            {sample.typeOfSample}
          </p>
        )}
        <p>
          <strong>
            <FormattedMessage id="shipment.label.destination" />:
          </strong>{" "}
          {destinationDisplay}
        </p>
        <p>
          <strong>
            <FormattedMessage id="shipment.label.referralTest" />:
          </strong>{" "}
          {referralTestDisplay}
        </p>
      </div>

      <InlineNotification
        kind="warning"
        title={intl.formatMessage({
          id: "shipment.modal.cancelReferral.warning.title",
        })}
        subtitle={intl.formatMessage({
          id: "shipment.modal.cancelReferral.warning.message",
        })}
        lowContrast
        hideCloseButton
      />

      <TextArea
        id="cancel-reason"
        labelText={intl.formatMessage({
          id: "shipment.modal.cancelReferral.reason",
        })}
        placeholder={intl.formatMessage({
          id: "shipment.modal.cancelReferral.reasonPlaceholder",
        })}
        value={reason}
        onChange={(e) => setReason(e.target.value)}
        disabled={submitting}
        rows={4}
        required
      />
    </Modal>
  );
};

export default CancelReferralModal;
