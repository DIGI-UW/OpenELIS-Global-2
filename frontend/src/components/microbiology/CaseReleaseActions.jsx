import React, { useRef, useState } from "react";
import ReactDOM from "react-dom";
import { useIntl } from "react-intl";
import {
  Button,
  Checkbox,
  InlineLoading,
  InlineNotification,
  Modal,
} from "@carbon/react";
import ESignatureModal from "../esignature/ESignatureModal";
import { isEsigEnabled } from "../esignature/api";
import { CASE_CURRENT_STEP, ReturnFocus, returnFocus } from "./returnFocus";
import { useOnline } from "./OfflineNotice";
import { serverUnreachable } from "../utils/requestOutcome";
import ReleaseWithoutAstFields, {
  astReasonComplete,
  astReasonPayload,
} from "./ReleaseWithoutAstFields";

const confirmKeys = {
  preliminary: {
    title: "microbiology.release.partial.confirmTitle",
    confirm: "microbiology.release.partial.confirm",
    body: "microbiology.release.partial.confirmBody",
  },
  final: {
    title: "microbiology.release.final.confirmTitle",
    confirm: "microbiology.release.final.confirm",
    body: "microbiology.release.final.confirmBody",
  },
  amended: {
    title: "microbiology.release.amended.confirmTitle",
    confirm: "microbiology.m6.amendedRelease",
    body: "microbiology.release.final.confirmBody",
  },
};

export default function CaseReleaseActions({
  detail,
  service,
  readiness,
  onReleased,
  onBlocked = onReleased,
  focusCurrentStep = true,
  partialReady,
}) {
  const intl = useIntl();
  const online = useOnline();
  const [releaseType, setReleaseType] = useState(null);
  const dialog = useRef(null);
  const open = releaseType !== null;
  const preliminary = releaseType === "preliminary";
  const [summary, setSummary] = useState(null);
  const [current, setCurrent] = useState(null);
  const [confirmIncoming, setConfirmIncoming] = useState(false);
  const [confirmUnselected, setConfirmUnselected] = useState(false);
  const [confirmNewer, setConfirmNewer] = useState(false);
  const [astReasons, setAstReasons] = useState({});
  const [labs, setLabs] = useState([]);
  const [labsFailed, setLabsFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [esigOn, setEsigOn] = useState(false);
  const [signing, setSigning] = useState(false);
  const releaseButton = useRef(null);
  const failure = useRef(null);
  const finalType = detail.amendmentOpen ? "amended" : "final";
  const shown = preliminary ? {} : current || readiness;
  const unchanged = preliminary && current?.partialReportUnchanged;
  const pendingIncomingIds = shown?.pendingIncomingIds || [];
  const unselected = shown?.astResultsNotSelected || 0;
  const newerIds = shown?.astNewerAttemptReadingIds || [];
  const astMissing = shown?.astMissingIsolates || [];
  const blocked =
    !readiness ||
    (!readiness.finalReleaseReady && !readiness.releasableWithReason);
  const finalLabel = detail.amendmentOpen
    ? intl.formatMessage({ id: "microbiology.m6.amendedRelease" })
    : blocked && readiness
      ? intl.formatMessage(
          { id: "microbiology.release.final.missingCount" },
          { count: (readiness.blockers || []).length },
        )
      : intl.formatMessage({ id: "microbiology.m6.finalRelease" });
  // i18n-keys: microbiology.m6.blocker.*, microbiology.m6.field.*
  const blockerLabel = (blocker) => {
    const [code, field] = blocker.split(":");
    if (code === "CLINICAL_FIELD_REQUIRED") {
      return intl.formatMessage(
        { id: "microbiology.m6.blocker.fieldRequired" },
        {
          field: intl.formatMessage({
            id: `microbiology.m6.field.${field}`,
          }),
        },
      );
    }
    const label = intl.formatMessage({ id: `microbiology.m6.blocker.${code}` });
    const detailLabel = readiness?.blockerLabels?.[blocker];
    return detailLabel ? `${label}: ${detailLabel}` : label;
  };

  const failureTitle = intl.formatMessage({
    id: serverUnreachable(error?.response)
      ? "microbiology.case.serverUnreachable"
      : error?.response?.message === "MICROBIOLOGY_AST_NOT_PERFORMED_INVALID"
        ? "microbiology.release.astNotPerformed.invalid"
        : error?.response?.message === "MICROBIOLOGY_RELEASE_SIGNATURE_REQUIRED"
          ? "microbiology.release.signatureRequired"
          : error?.response?.message ===
              "MICROBIOLOGY_RELEASE_SIGNATURE_INVALID"
            ? "microbiology.release.signatureInvalid"
            : error?.response?.message === "PARTIAL_REPORT_UNCHANGED"
              ? "microbiology.release.partial.unchanged"
              : "microbiology.release.failed",
  });

  const load = () =>
    Promise.all([
      service.getReport(detail.id),
      service.getReportVersions(detail.id),
      service.getReadiness(detail.id),
    ])
      .then(([report, versions, fresh]) => {
        setSummary({
          count: report.validatedResults + (report.cultures || []).length,
          version: versions.length + 1,
        });
        setCurrent(fresh);
      })
      .catch((loadError) => setError(loadError));

  const openDialog = (type) => {
    setReleaseType(type);
    setSummary(null);
    setCurrent(null);
    setConfirmIncoming(false);
    setConfirmUnselected(false);
    setConfirmNewer(false);
    const missing =
      type === "preliminary" ? [] : readiness?.astMissingIsolates || [];
    setAstReasons(
      Object.fromEntries(
        missing
          .filter((isolate) => isolate.previous)
          .map((isolate) => [isolate.id, isolate.previous]),
      ),
    );
    setLabsFailed(false);
    setError(null);
    if (missing.length > 0)
      service
        .getIsolateOptions(detail.id)
        .then((options) => setLabs(options.referralOrganizations || []))
        .catch(() => setLabsFailed(true));
    load();
  };

  const release = async (type, signatureId) => {
    setBusy(true);
    setError(null);
    try {
      if (type === "preliminary") {
        await service.releaseReport(detail.id, type, [], [], []);
      } else {
        await service.releaseReport(
          detail.id,
          type,
          pendingIncomingIds,
          newerIds,
          astReasonPayload(astMissing, astReasons),
          signatureId ?? null,
        );
      }
      await onReleased?.();
      setReleaseType(null);
      if (type !== "preliminary" && focusCurrentStep)
        setTimeout(() => document.getElementById(CASE_CURRENT_STEP)?.focus());
    } catch (releaseError) {
      setError(releaseError);
      if (
        releaseError?.response?.message ===
        "MICROBIOLOGY_AST_NEWER_ATTEMPT_CONFIRM_RELEASE"
      ) {
        setSummary(null);
        setConfirmNewer(false);
        load();
      }
      setTimeout(() =>
        dialog.current?.querySelector(".cds--btn--secondary")?.focus(),
      );
    } finally {
      setBusy(false);
    }
  };

  const needsConfirm = (fresh) =>
    (fresh.pendingIncomingIds || []).length > 0 ||
    (fresh.astResultsNotSelected || 0) > 0 ||
    (fresh.astNewerAttemptReadingIds || []).length > 0 ||
    (fresh.astMissingIsolates || []).length > 0;

  const startRelease = async () => {
    const enabled = await isEsigEnabled().then(
      (response) => response?.enabled === true,
      () => false,
    );
    setEsigOn(enabled);
    const fresh = enabled
      ? await service.getReadiness(detail.id).catch(() => null)
      : null;
    if (fresh && !fresh.finalReleaseReady && !fresh.releasableWithReason) {
      setError({ response: { blockers: fresh.blockers || [] } });
      onBlocked?.();
      setTimeout(() => failure.current?.focus());
    } else if (fresh && !needsConfirm(fresh)) {
      setCurrent(fresh);
      setError(null);
      setSigning(true);
    } else openDialog(finalType);
  };

  const blockerList = (error?.response?.blockers || []).length > 0 && (
    <ul>
      {error.response.blockers.map((blocker) => (
        <li key={blocker}>{blockerLabel(blocker)}</li>
      ))}
    </ul>
  );

  const closeSigning = () => {
    setSigning(false);
    setTimeout(() => releaseButton.current?.focus());
  };

  return (
    <>
      <div>
        {detail.canWrite && !detail.amendmentOpen && (
          <Button
            kind="tertiary"
            size="sm"
            disabled={busy || !online || !readiness || !partialReady}
            onClick={() => openDialog("preliminary")}
          >
            {intl.formatMessage({
              id:
                readiness && !partialReady
                  ? "microbiology.release.partial.notReady"
                  : "microbiology.m6.partialRelease",
            })}
          </Button>
        )}
        {detail.canValidate && (
          <Button
            ref={releaseButton}
            size="sm"
            disabled={busy || !online || blocked}
            onClick={startRelease}
          >
            {finalLabel}
          </Button>
        )}
      </div>
      {error && !open && (
        <div ref={failure} tabIndex={-1}>
          <InlineNotification
            kind="error"
            title={failureTitle}
            hideCloseButton
          />
          {blockerList}
        </div>
      )}
      {open && <ReturnFocus />}
      {open &&
        ReactDOM.createPortal(
          <Modal
            ref={dialog}
            open
            selectorPrimaryFocus=".cds--btn--secondary"
            modalHeading={intl.formatMessage({
              id: confirmKeys[releaseType].title,
            })}
            primaryButtonText={intl.formatMessage({
              id: confirmKeys[releaseType].confirm,
            })}
            secondaryButtonText={intl.formatMessage({
              id: "common.cancel",
            })}
            primaryButtonDisabled={
              busy ||
              !online ||
              !summary ||
              unchanged ||
              (pendingIncomingIds.length > 0 && !confirmIncoming) ||
              (unselected > 0 && !confirmUnselected) ||
              (newerIds.length > 0 && !confirmNewer) ||
              !astMissing.every((i) => astReasonComplete(astReasons[i.id]))
            }
            onRequestClose={() => setReleaseType(null)}
            onSecondarySubmit={() => setReleaseType(null)}
            onRequestSubmit={() => {
              if (!esigOn || preliminary) return release(releaseType);
              setReleaseType(null);
              setSigning(true);
            }}
          >
            {summary ? (
              <p>
                {unchanged
                  ? intl.formatMessage({
                      id: "microbiology.release.partial.noChange",
                    })
                  : intl.formatMessage(
                      { id: confirmKeys[releaseType].body },
                      { count: summary.count, version: summary.version },
                    )}
              </p>
            ) : (
              <InlineLoading
                description={intl.formatMessage({ id: "common.loading" })}
              />
            )}
            {astMissing.length > 0 && (
              <ReleaseWithoutAstFields
                isolates={astMissing}
                labs={labs}
                value={astReasons}
                onChange={setAstReasons}
              />
            )}
            {labsFailed && (
              <InlineNotification
                kind="error"
                title={intl.formatMessage({
                  id: "microbiology.case.loadError",
                })}
                hideCloseButton
              />
            )}
            {pendingIncomingIds.length > 0 && (
              <Checkbox
                id="confirm-incoming-release"
                aria-label={intl.formatMessage({
                  id: "microbiology.incoming.confirmRelease",
                })}
                labelText={intl.formatMessage({
                  id: "microbiology.incoming.confirmRelease",
                })}
                checked={confirmIncoming}
                onChange={(_, { checked }) => setConfirmIncoming(checked)}
              />
            )}
            {unselected > 0 && (
              <Checkbox
                id="confirm-unselected-ast-release"
                labelText={intl.formatMessage(
                  { id: "microbiology.release.astNotSelected" },
                  { count: unselected },
                )}
                checked={confirmUnselected}
                onChange={(_, { checked }) => setConfirmUnselected(checked)}
              />
            )}
            {newerIds.length > 0 && (
              <Checkbox
                id="confirm-newer-ast-release"
                labelText={intl.formatMessage(
                  { id: "microbiology.release.astNewerAttempt" },
                  {
                    count: newerIds.length,
                    agents: intl.formatList(shown.astNewerAttemptAgents || []),
                  },
                )}
                checked={confirmNewer}
                onChange={(_, { checked }) => setConfirmNewer(checked)}
              />
            )}
            {error && (
              <InlineNotification
                kind="error"
                title={failureTitle}
                hideCloseButton
              />
            )}
            {blockerList}
          </Modal>,
          document.body,
        )}
      {detail.canValidate && (
        <ESignatureModal
          open={signing}
          onClose={closeSigning}
          onSuccess={async (signature) => {
            setSigning(false);
            await release(finalType, signature?.signatureId);
            returnFocus(releaseButton.current);
          }}
          meaning="VALIDATED_AND_RELEASED"
          recordType="REPORT"
          recordId={Number(detail.sampleItemId)}
          context={intl.formatMessage({
            id: detail.amendmentOpen
              ? "microbiology.m6.amendedRelease"
              : "microbiology.m6.finalRelease",
          })}
        />
      )}
    </>
  );
}
