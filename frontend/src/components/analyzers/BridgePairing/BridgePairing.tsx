import React, { useEffect, useState } from "react";
import {
  Button,
  Callout,
  CopyButton,
  InlineNotification,
  Layer,
  Modal,
  TextInput,
} from "@carbon/react";
import { CheckmarkFilled } from "@carbon/icons-react";
import { useIntl } from "react-intl";
import {
  getRemoteBridges,
  getRemoteBridgeStatus,
  pairRemoteBridge,
  type RemoteBridge,
  getBridgePairing,
  pairBridge,
  type BridgePairingStatus,
} from "../../../services/analyzerService";
import "./BridgePairing.css";

// Errors about the code itself belong on the field; the rest are about the
// Bridge or OpenELIS and show as a notification.
const CODE_ERRORS = new Set([
  "analyzer.bridgePairing.error.codeRequired",
  "analyzer.bridgePairing.error.wrongCode",
]);
const KNOWN_ERRORS = new Set([
  ...CODE_ERRORS,
  "analyzer.bridgePairing.error.invalidRemote",
  "analyzer.bridgePairing.error.duplicateRemote",
  "analyzer.bridgePairing.error.certificateMismatch",
  "analyzer.bridgePairing.error.closed",
  "analyzer.bridgePairing.error.fingerprintRequired",
  "analyzer.bridgePairing.error.bundledCertificate",
  "analyzer.bridgePairing.error.identity",
  "analyzer.bridgePairing.error.invalidAnswer",
  "analyzer.bridgePairing.error.notConfigured",
  "analyzer.bridgePairing.error.refused",
  "analyzer.bridgePairing.error.unreachable",
]);

/** The pairing-code field with the one explanation of where the code comes from. */
const PairingForm = ({
  code,
  errorKey,
  disabled,
  fingerprint,
  onFingerprint,
  onCode,
  onSubmit,
  withSubmit,
  prefix = "",
}: {
  prefix?: string;
  code: string;
  errorKey: string | null;
  disabled: boolean;
  fingerprint: string | undefined;
  onFingerprint: (value: string) => void;
  onCode: (code: string) => void;
  onSubmit: (event: React.FormEvent) => void;
  withSubmit: boolean;
}) => {
  const intl = useIntl();
  const codeError = errorKey && CODE_ERRORS.has(errorKey) ? errorKey : null;
  return (
    <form
      className="bridge-pairing__form"
      data-testid="bridge-pairing-form"
      onSubmit={onSubmit}
    >
      <Layer>
        <TextInput
          id={prefix + "bridge-pairing-code"}
          labelText={intl.formatMessage({
            id: "analyzer.bridgePairing.code.label",
          })}
          helperText={intl.formatMessage({
            id: "analyzer.bridgePairing.code.help",
          })}
          value={code}
          autoComplete="off"
          invalid={Boolean(codeError)}
          invalidText={codeError ? intl.formatMessage({ id: codeError }) : ""}
          onChange={(event: React.ChangeEvent<HTMLInputElement>) =>
            onCode(event.target.value)
          }
        />
        {fingerprint !== undefined && (
          <TextInput
            id={prefix + "bridge-pairing-fingerprint"}
            labelText={intl.formatMessage({
              id: "analyzer.bridgePairing.fingerprint.label",
            })}
            helperText={intl.formatMessage({
              id: "analyzer.bridgePairing.fingerprint.help",
            })}
            value={fingerprint}
            autoComplete="off"
            onChange={(event: React.ChangeEvent<HTMLInputElement>) =>
              onFingerprint(event.target.value)
            }
          />
        )}
      </Layer>
      {errorKey && !codeError && (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          data-testid="bridge-pairing-error"
          title={intl.formatMessage({ id: errorKey })}
        />
      )}
      {withSubmit && (
        <Button
          type="submit"
          kind="primary"
          size="md"
          disabled={disabled}
          data-testid="bridge-pairing-submit"
        >
          {intl.formatMessage({ id: "analyzer.bridgePairing.pair" })}
        </Button>
      )}
    </form>
  );
};

/**
 * Whether OpenELIS is paired with the Analyzer Bridge, as a status row, and
 * the way to pair it with the code the Bridge shows or was configured with.
 */
const DefaultPairing = () => {
  const intl = useIntl();
  const [status, setStatus] = useState<BridgePairingStatus | undefined>();
  const [pairingAgain, setPairingAgain] = useState(false);
  const [fingerprint, setFingerprint] = useState("");
  const [code, setCode] = useState("");
  const [errorKey, setErrorKey] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    getBridgePairing(setStatus, controller.signal);
    return () => controller.abort();
  }, []);

  if (!status) {
    return null;
  }

  if (!status.bridgeUrl) {
    return (
      <div className="bridge-pairing" data-testid="bridge-pairing">
        <Callout
          kind="warning"
          lowContrast
          data-testid="bridge-pairing-not-configured"
          title={intl.formatMessage({
            id: "analyzer.bridgePairing.error.notConfigured",
          })}
        />
      </div>
    );
  }

  const disabled =
    submitting ||
    !code.trim() ||
    (!status.bundledCertificate && !fingerprint.trim());
  const submit = (event?: React.FormEvent) => {
    event?.preventDefault();
    if (disabled) return;
    setSubmitting(true);
    setErrorKey(null);
    pairBridge(code, fingerprint, (response) => {
      setSubmitting(false);
      if (response && response.paired && !response.errorKey) {
        setStatus(response);
        setPairingAgain(false);
        setCode("");
        setFingerprint("");
      } else {
        setErrorKey(
          response?.errorKey && KNOWN_ERRORS.has(response.errorKey)
            ? response.errorKey
            : "analyzer.bridgePairing.error.refused",
        );
      }
    });
  };

  const onCode = (value: string) => {
    setCode(value);
    if (errorKey && CODE_ERRORS.has(errorKey)) setErrorKey(null);
  };

  const stalePin =
    status.paired &&
    (status.pinCheck === "OTHER_CERTIFICATE" ||
      status.pinCheck === "BRIDGE_UNPAIRED");

  if (status.paired && status.pinCheck === "UNREACHABLE") {
    return (
      <div className="bridge-pairing" data-testid="bridge-pairing">
        <Callout
          kind="error"
          lowContrast
          data-testid="bridge-pairing-unreachable"
          title={intl.formatMessage({
            id: "analyzer.bridgePairing.error.unreachable",
          })}
          subtitle={status.bridgeUrl}
        />
      </div>
    );
  }

  if (stalePin) {
    const key =
      status.pinCheck === "OTHER_CERTIFICATE"
        ? "analyzer.bridgePairing.stale.otherCertificate"
        : "analyzer.bridgePairing.stale.bridgeUnpaired";
    return (
      <div className="bridge-pairing" data-testid="bridge-pairing">
        <Callout
          kind="warning"
          lowContrast
          data-testid="bridge-pairing-stale"
          title={intl.formatMessage({ id: `${key}.title` })}
          subtitle={`${intl.formatMessage(
            { id: `${key}.subtitle` },
            {
              url: status.bridgeUrl,
              fingerprint: (status.bridgeCertificateSha256 || "").slice(0, 16),
            },
          )} ${intl.formatMessage({
            id:
              status.pairsAutomatically &&
              status.pinCheck !== "OTHER_CERTIFICATE"
                ? "analyzer.bridgePairing.automatic"
                : "analyzer.bridgePairing.unpaired.subtitle",
          })}`}
        />
        <PairingForm
          code={code}
          errorKey={errorKey}
          disabled={disabled}
          fingerprint={status.bundledCertificate ? undefined : fingerprint}
          onFingerprint={setFingerprint}
          onCode={onCode}
          onSubmit={submit}
          withSubmit
        />
      </div>
    );
  }

  if (!status.paired) {
    return (
      <div className="bridge-pairing" data-testid="bridge-pairing">
        <Callout
          kind="warning"
          lowContrast
          data-testid="bridge-pairing-unpaired"
          title={intl.formatMessage({
            id: "analyzer.bridgePairing.unpaired.title",
          })}
          subtitle={intl.formatMessage({
            id:
              status.clientKeyReadable === false
                ? "analyzer.bridgePairing.keyUnreadable.subtitle"
                : status.pairsAutomatically
                  ? "analyzer.bridgePairing.automatic"
                  : "analyzer.bridgePairing.unpaired.subtitle",
          })}
        />
        <PairingForm
          code={code}
          errorKey={errorKey}
          disabled={disabled}
          fingerprint={status.bundledCertificate ? undefined : fingerprint}
          onFingerprint={setFingerprint}
          onCode={onCode}
          onSubmit={submit}
          withSubmit
        />
      </div>
    );
  }

  const displayedFingerprint = (status.bridgeCertificateSha256 || "").slice(
    0,
    16,
  );
  return (
    <div className="bridge-pairing" data-testid="bridge-pairing">
      <div className="bridge-pairing__row" data-testid="bridge-pairing-paired">
        <div className="bridge-pairing__state">
          <CheckmarkFilled
            className="bridge-pairing__icon bridge-pairing__icon--paired"
            aria-hidden="true"
          />
          <span>
            {intl.formatMessage({ id: "analyzer.bridgePairing.paired.title" })}
          </span>
        </div>
        <dl className="bridge-pairing__facts">
          <div>
            <dt>
              {intl.formatMessage({ id: "analyzer.bridgePairing.bridge" })}
            </dt>
            <dd>{status.bridgeUrl}</dd>
          </div>
          <div>
            <dt>
              {intl.formatMessage({ id: "analyzer.bridgePairing.certificate" })}
            </dt>
            <dd>
              <code>{displayedFingerprint}</code>
              {status.bridgeCertificateSha256 && (
                <CopyButton
                  size="sm"
                  align="top"
                  iconDescription={intl.formatMessage({
                    id: "analyzer.bridgePairing.copyCertificate",
                  })}
                  feedback={intl.formatMessage({
                    id: "analyzer.bridgePairing.copied",
                  })}
                  onClick={() =>
                    navigator.clipboard?.writeText(
                      status.bridgeCertificateSha256 || "",
                    )
                  }
                />
              )}
            </dd>
          </div>
          <div>
            <dt>
              {intl.formatMessage({ id: "analyzer.bridgePairing.pairedOn" })}
            </dt>
            <dd>
              {status.pairedAt
                ? intl.formatDate(status.pairedAt, {
                    dateStyle: "medium",
                    timeStyle: "short",
                  })
                : "-"}
            </dd>
          </div>
        </dl>
        <Button
          kind="ghost"
          size="sm"
          data-testid="bridge-pairing-again"
          onClick={() => {
            setErrorKey(null);
            setPairingAgain(true);
          }}
        >
          {intl.formatMessage({ id: "analyzer.bridgePairing.pairAgain" })}
        </Button>
      </div>
      {pairingAgain && (
        <Modal
          open
          size="sm"
          modalHeading={intl.formatMessage({
            id: "analyzer.bridgePairing.modal.title",
          })}
          primaryButtonText={intl.formatMessage({
            id: "analyzer.bridgePairing.pair",
          })}
          secondaryButtonText={intl.formatMessage({
            id: "analyzer.bridgePairing.cancel",
          })}
          primaryButtonDisabled={disabled}
          onRequestSubmit={() => submit()}
          onRequestClose={() => {
            setPairingAgain(false);
            setErrorKey(null);
            setCode("");
            setFingerprint("");
          }}
        >
          <PairingForm
            code={code}
            errorKey={errorKey}
            disabled={disabled}
            fingerprint={status.bundledCertificate ? undefined : fingerprint}
            onFingerprint={setFingerprint}
            onCode={onCode}
            onSubmit={submit}
            withSubmit={false}
          />
        </Modal>
      )}
    </div>
  );
};

const RemoteStatus = ({
  bridge,
  onPair,
}: {
  bridge: RemoteBridge;
  onPair: () => void;
}) => {
  const intl = useIntl();
  const [status, setStatus] = useState<BridgePairingStatus | null>();
  useEffect(() => {
    const controller = new AbortController();
    setStatus(undefined);
    getRemoteBridgeStatus(
      bridge.id,
      (result) => {
        if (!controller.signal.aborted) setStatus(result || null);
      },
      controller.signal,
    );
    return () => controller.abort();
  }, [bridge]);
  const label =
    status === undefined
      ? "checking"
      : status?.clientKeyReadable === false
        ? "error.identity"
        : status?.pinCheck === "MATCHES"
          ? "paired.title"
          : status?.pinCheck === "OTHER_CERTIFICATE"
            ? "stale.otherCertificate.title"
            : status?.pinCheck === "BRIDGE_UNPAIRED"
              ? "stale.bridgeUnpaired.title"
              : status?.pinCheck === "UNREACHABLE"
                ? "error.unreachable"
                : "unknown";
  return (
    <div className="bridge-pairing">
      <div className="bridge-pairing__row bridge-pairing__remote">
        <div>
          <strong>{bridge.name}</strong>
          <div role="status">
            {intl.formatMessage({ id: "analyzer.bridgePairing." + label })}
          </div>
        </div>
        <dl className="bridge-pairing__facts">
          <div>
            <dt>{intl.formatMessage({ id: "analyzer.bridgePairing.url" })}</dt>
            <dd>{bridge.url}</dd>
          </div>
          <div>
            <dt>
              {intl.formatMessage({ id: "analyzer.bridgePairing.certificate" })}
            </dt>
            <dd>
              <code>{bridge.fingerprint}</code>
            </dd>
          </div>
        </dl>
        <Button size="sm" kind="ghost" onClick={onPair}>
          {intl.formatMessage({ id: "analyzer.bridgePairing.pairAgain" })}
        </Button>
      </div>
    </div>
  );
};

type BridgeProps = { onBridges?: (bridges: RemoteBridge[]) => void };
const RemotePairing = ({ onBridges }: BridgeProps) => {
  const intl = useIntl();
  const [bridges, setBridges] = useState<RemoteBridge[] | null>(null);
  const [editing, setEditing] = useState<Partial<RemoteBridge> | null>(null);
  const [code, setCode] = useState("");
  const [fingerprint, setFingerprint] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    getRemoteBridges(
      (rows) => setBridges(Array.isArray(rows) ? rows : null),
      controller.signal,
    );
    return () => controller.abort();
  }, []);
  useEffect(() => {
    if (bridges) onBridges?.(bridges);
  }, [bridges, onBridges]);
  if (!bridges) return null;
  const close = () => {
    setEditing(null);
    setError(null);
    setCode("");
    setFingerprint("");
  };
  const name = editing?.name || "";
  const url = editing?.url || "";
  const disabled =
    busy || !name.trim() || !url.trim() || !code.trim() || !fingerprint.trim();
  const submit = (event?: React.FormEvent) => {
    event?.preventDefault();
    if (disabled) return;
    setBusy(true);
    pairRemoteBridge(
      {
        id: editing?.id,
        name: name.trim(),
        url: url.trim(),
        code,
        fingerprint,
      },
      (response) => {
        setBusy(false);
        if (!response?.id || response.errorKey) {
          setError(
            response?.errorKey && KNOWN_ERRORS.has(response.errorKey)
              ? response.errorKey
              : "analyzer.bridgePairing.error.refused",
          );
          return;
        }
        setBridges([
          ...bridges.filter((row) => row.id !== response.id),
          response,
        ]);
        close();
      },
    );
  };
  const msg = (key: string) =>
    intl.formatMessage({ id: "analyzer.bridgePairing." + key });
  return (
    <>
      {bridges.map((bridge) => (
        <RemoteStatus
          key={bridge.id}
          bridge={bridge}
          onPair={() => setEditing(bridge)}
        />
      ))}
      <Button kind="tertiary" size="sm" onClick={() => setEditing({})}>
        {msg("add")}
      </Button>
      {editing && (
        <Modal
          open
          size="sm"
          modalHeading={msg(editing.id ? "pairAgain" : "add")}
          primaryButtonText={msg("pair")}
          secondaryButtonText={msg("cancel")}
          primaryButtonDisabled={disabled}
          onRequestSubmit={() => submit()}
          onRequestClose={() => {
            if (!busy) close();
          }}
        >
          <TextInput
            id="remote-bridge-name"
            labelText={msg("name")}
            maxLength={100}
            value={name}
            onChange={(event) =>
              setEditing({ ...editing, name: event.target.value })
            }
          />
          <TextInput
            id="remote-bridge-url"
            labelText={msg("url")}
            value={url}
            placeholder="https://bridge.example.org:8442"
            onChange={(event) =>
              setEditing({ ...editing, url: event.target.value })
            }
          />
          <PairingForm
            code={code}
            fingerprint={fingerprint}
            disabled={disabled}
            errorKey={error}
            onFingerprint={setFingerprint}
            onCode={setCode}
            onSubmit={submit}
            withSubmit={false}
            prefix="remote-"
          />
        </Modal>
      )}
    </>
  );
};

const BridgePairing = ({ onBridges }: BridgeProps) => (
  <>
    <DefaultPairing />
    <RemotePairing onBridges={onBridges} />
  </>
);
export default BridgePairing;
