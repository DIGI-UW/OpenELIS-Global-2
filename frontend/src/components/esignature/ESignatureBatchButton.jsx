import React, { useContext, useState } from "react";
import { Button, InlineNotification } from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import ESignatureModal from "./ESignatureModal";
import { isEsigEnabled } from "./api";

/**
 * ESignatureBatchButton - one signature ceremony for several results saved
 * together (Results Entry "Save all").
 *
 * On click it checks whether electronic signatures are on, then asks
 * `prepare` for the results to sign. With signatures on, one ceremony signs
 * them all (one signing grant per result, which the result's own save
 * presents); with them off, nothing is signed. Either way `onSign` then
 * receives the grants (null when off) and the prepared results.
 *
 * When the check cannot be made, nothing is prepared, signed or saved: the
 * button says so and offers to try again, so the batch is never left waiting
 * on a ceremony that cannot sign.
 *
 * Props:
 * - prepare: async function returning Array<{analysisId, meaning, label}>;
 *   an empty list or a rejection ends the click with nothing signed
 * - onSign: function(grants | null, results)
 * - onCancel: function(results) - the ceremony was cancelled (optional)
 * - context: string - What is being signed (shown in the ceremony)
 * - disabled, kind, size, children, data-testid: as for a Carbon Button
 */
const ESignatureBatchButton = ({
  prepare,
  onSign,
  onCancel,
  context,
  disabled = false,
  kind = "primary",
  size,
  children,
  "data-testid": testId,
}) => {
  const intl = useIntl();
  const { userSessionDetails } = useContext(UserSessionDetailsContext);
  const [esigEnabled, setEsigEnabled] = useState(null);
  const [checking, setChecking] = useState(false);
  const [checkFailed, setCheckFailed] = useState(false);
  const [pending, setPending] = useState(null);

  const resolveEsigEnabled = async () => {
    if (esigEnabled !== null) {
      return esigEnabled;
    }
    setChecking(true);
    try {
      const result = await isEsigEnabled();
      if (typeof result?.enabled !== "boolean") {
        throw new Error("no answer");
      }
      setEsigEnabled(result.enabled);
      return result.enabled;
    } finally {
      setChecking(false);
    }
  };

  const handleClick = async () => {
    let enabled;
    try {
      enabled = await resolveEsigEnabled();
    } catch {
      setCheckFailed(true);
      return;
    }
    setCheckFailed(false);

    let results;
    try {
      results = await prepare();
    } catch {
      return;
    }
    if (!results || !results.length) {
      return;
    }
    if (!enabled) {
      onSign(null, results);
      return;
    }
    setPending(results);
  };

  const handleCancel = () => {
    const results = pending;
    setPending(null);
    if (onCancel) {
      onCancel(results);
    }
  };

  const handleSigned = (signatures) => {
    const results = pending;
    setPending(null);
    onSign(signatures, results);
  };

  const isLoggedIn = !!userSessionDetails?.userId;

  return (
    <>
      <Button
        kind={kind}
        size={size}
        disabled={disabled || !isLoggedIn || checking || Boolean(pending)}
        onClick={handleClick}
        data-testid={testId}
      >
        {children}
      </Button>
      {checkFailed && (
        <>
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            data-testid={testId ? `${testId}-check-failed` : undefined}
            title={intl.formatMessage({ id: "esig.batch.checkFailed" })}
          />
          <Button
            kind="tertiary"
            size="sm"
            disabled={disabled || !isLoggedIn || checking}
            onClick={handleClick}
          >
            <FormattedMessage id="esig.button.retry" />
          </Button>
        </>
      )}
      <ESignatureModal
        open={Boolean(pending)}
        onClose={handleCancel}
        onSuccess={handleSigned}
        context={context}
        results={pending || undefined}
      />
    </>
  );
};

export default ESignatureBatchButton;
