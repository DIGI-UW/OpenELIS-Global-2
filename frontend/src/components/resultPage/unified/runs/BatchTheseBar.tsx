import React, { useContext, useEffect, useState } from "react";
import { Button, DismissibleTag, InlineNotification } from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { postToOpenElisServerJsonResponse } from "../../../utils/Utils";
import { requestFailed, serverMessage } from "../../../utils/requestOutcome";
import { NotificationContext } from "../../../layout/Layout";
import { NotificationKinds } from "../../../common/CustomNotification";
import QcLayoutSelect from "../../../workplan/batch/QcLayoutSelect";

interface CreatedBatch {
  runId?: number;
  name?: string;
  message?: string;
  status?: unknown;
  continuedIn?: { name?: string }[];
}

export interface BatchPick {
  testId: string;
  /** The row as the technician knows it: lab number and test. */
  label: string;
}

interface BatchTheseBarProps {
  /** The picked pending rows, by analysis id. */
  picks: Record<string, BatchPick>;
  onRemove: (analysisId: string) => void;
  onClear: () => void;
  onOpenRun: (runId: number) => void;
}

/**
 * OGC-1200 FR-B4 "Batch these": two or more pending rows of one test, picked on
 * the worklist, become a workplan batch released at once as a run, and the run
 * opens with its control and lot ready to enter. Rows of different tests are
 * not batched together; the button says why it is off. Picks outlive a search,
 * so each is listed here and can be removed on its own. FR-I6: a batch of one
 * test with an active QC layout is laid out by the layout picked here (the
 * test's default until changed); samples past the layout's places go to
 * continuation batches, which the page announces.
 */
const BatchTheseBar: React.FC<BatchTheseBarProps> = ({
  picks,
  onRemove,
  onClear,
  onOpenRun,
}) => {
  const intl = useIntl();
  const notifications = useContext(NotificationContext);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [qcLayoutId, setQcLayoutId] = useState("");
  useEffect(() => setError(null), [picks]);
  const analysisIds = Object.keys(picks);
  const testIds = Array.from(
    new Set(Object.values(picks).map((pick) => pick.testId)),
  );
  const mixed = testIds.length > 1;
  const layoutTestId = testIds.length === 1 ? testIds[0] : null;
  if (!analysisIds.length) {
    return null;
  }
  const enough = analysisIds.length >= 2;

  const batch = () => {
    setBusy(true);
    setError(null);
    postToOpenElisServerJsonResponse(
      "/rest/batch-workplans/batches/from-worklist",
      JSON.stringify({
        analysisIds,
        ...(qcLayoutId ? { qcLayoutId: Number(qcLayoutId) } : {}),
      }),
      (response?: CreatedBatch) => {
        setBusy(false);
        if (requestFailed(response) || !response?.runId) {
          setError(
            serverMessage(response) ||
              intl.formatMessage({ id: "run.batch.failed" }),
          );
          return;
        }
        const continued = response.continuedIn || [];
        if (continued.length > 0) {
          notifications?.addNotification?.({
            kind: NotificationKinds.info,
            title: intl.formatMessage({ id: "notification.title" }),
            message: intl.formatMessage(
              { id: "workplan.batch.qcLayout.continued" },
              {
                name: response.name || "",
                names: continued.map((batch) => batch.name).join(", "),
              },
            ),
            timeout: 0,
          });
          notifications?.setNotificationVisible?.(true);
        }
        onClear();
        onOpenRun(response.runId);
      },
    );
  };

  return (
    <div className="runBatchBar" data-testid="batch-these-bar">
      <span data-testid="batch-these-count">
        <FormattedMessage
          id="run.batch.selected"
          values={{ count: analysisIds.length }}
        />
      </span>
      <Button
        size="sm"
        kind="primary"
        disabled={busy || mixed || !enough}
        onClick={batch}
        data-testid="batch-these"
      >
        <FormattedMessage id="run.action.batchThese" />
      </Button>
      <Button size="sm" kind="ghost" onClick={onClear}>
        <FormattedMessage id="run.batch.clear" />
      </Button>
      <QcLayoutSelect
        id="batch-these-qc-layout"
        size="sm"
        testId={layoutTestId}
        testSectionId={null}
        value={qcLayoutId}
        onChange={setQcLayoutId}
      />
      {(mixed || !enough) && (
        <span className="runsChipNote" data-testid="batch-these-hint">
          <FormattedMessage
            id={mixed ? "run.batch.mixedTests" : "run.batch.needTwo"}
          />
        </span>
      )}
      <div className="runBatchPicks" data-testid="batch-these-picks">
        {analysisIds.map((analysisId) => {
          const remove = intl.formatMessage(
            { id: "run.batch.remove" },
            { row: picks[analysisId].label },
          );
          return (
            <DismissibleTag
              key={analysisId}
              type="blue"
              size="sm"
              text={picks[analysisId].label}
              title={remove}
              dismissTooltipLabel={remove}
              onClose={() => onRemove(analysisId)}
            />
          );
        })}
      </div>
      {error && (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={error}
          data-testid="batch-these-error"
        />
      )}
    </div>
  );
};

export default BatchTheseBar;
