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
import { ReturnFocus } from "./returnFocus";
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

  const confirmRelease = async () => {
    setBusy(true);
    setError(null);
    try {
      await service.releaseReport(
        detail.id,
        releaseType,
        pendingIncomingIds,
        newerIds,
        astReasonPayload(astMissing, astReasons),
      );
      await onReleased?.();
      setReleaseType(null);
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
            size="sm"
            disabled={busy || !online || blocked}
            onClick={() =>
              openDialog(detail.amendmentOpen ? "amended" : "final")
            }
          >
            {finalLabel}
          </Button>
        )}
      </div>
      {error && !open && (
        <InlineNotification kind="error" title={failureTitle} hideCloseButton />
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
            onRequestSubmit={confirmRelease}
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
            {(error?.response?.blockers || []).length > 0 && (
              <ul>
                {error.response.blockers.map((blocker) => (
                  <li key={blocker}>{blockerLabel(blocker)}</li>
                ))}
              </ul>
            )}
          </Modal>,
          document.body,
        )}
    </>
  );
}
