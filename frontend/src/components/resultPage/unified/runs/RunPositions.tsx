import React, { useEffect, useMemo, useState } from "react";
import {
  Button,
  InlineNotification,
  Modal,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextInput,
  Tile,
} from "@carbon/react";
import {
  ArrowDown,
  ArrowUp,
  Barcode,
  Printer,
  TrashCan,
} from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import config from "../../../../config.json";
import {
  deleteFromOpenElisServerFullResponse,
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerJsonResponse,
} from "../../../utils/Utils";
import { requestFailed, serverMessage } from "../../../utils/requestOutcome";

export type RunPositionKind = "SAMPLE" | "BLANK" | "CONTROL" | "DUPLICATE";

export interface RunPositionLine {
  id: number;
  position: number;
  kind: RunPositionKind;
  testId: string;
  testName?: string | null;
  analysisId?: string | null;
  accession?: string | null;
  controlLevel?: string | null;
  parentAnalysisId?: string | null;
  parentAccession?: string | null;
  filled: boolean;
  outcome?: string | null;
  required: boolean;
  aliquotNumber?: string | null;
  aliquotLabel?: string | null;
}

const QC_KINDS: RunPositionKind[] = ["BLANK", "CONTROL", "DUPLICATE"];
const LEVELS = ["LOW", "NORMAL", "HIGH"];

interface RunPositionsProps {
  runId: number;
  active: boolean;
  /** Changes whenever the run records something, so filled places show. */
  reload?: number;
  /** Called after a place is moved, added or removed, so the run's rows follow. */
  onChanged?: () => void;
}

interface AddDraft {
  kind: RunPositionKind;
  testId: string;
  controlLevel: string;
  parentAnalysisId: string;
  position: string;
}

const EMPTY_DRAFT: AddDraft = {
  kind: "BLANK",
  testId: "",
  controlLevel: "",
  parentAnalysisId: "",
  position: "",
};

interface AliquotDraft {
  line: RunPositionLine;
  parentAnalysisId: string;
  quantity: string;
}

/** Opens the existing specimen label printing for one aliquot. */
const printAliquotLabel = (label?: string | null) => {
  if (label) {
    window.open(
      `${config.serverBaseUrl}/LabelMakerServlet?labNo=${encodeURIComponent(
        label,
      )}&type=specimen&quantity=1`,
    );
  }
};

/**
 * OGC-1200 FR-I2, FR-I4: where each sample, blank, control and duplicate of a
 * workplan run sits, as its QC layout or its tests' placement rules laid it out. A planned QC
 * place shows whether it has been recorded; on an open run the technician
 * moves places, adds a blank, control or duplicate, and removes a QC place not
 * yet recorded. A planned duplicate gets its aliquot, numbered from the
 * sample it repeats, and the aliquot's label prints for the tube (FR-I3).
 * Nothing shows for a run with no plan.
 */
const RunPositions: React.FC<RunPositionsProps> = ({
  runId,
  active,
  reload = 0,
  onChanged,
}) => {
  const intl = useIntl();
  const [positions, setPositions] = useState<RunPositionLine[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [draft, setDraft] = useState<AddDraft | null>(null);
  const [removing, setRemoving] = useState<RunPositionLine | null>(null);
  const [aliquoting, setAliquoting] = useState<AliquotDraft | null>(null);

  useEffect(() => {
    let current = true;
    getFromOpenElisServer(
      `/rest/result-runs/${runId}/positions`,
      (res: unknown) => {
        if (current && Array.isArray(res)) {
          setPositions(res as RunPositionLine[]);
        }
      },
    );
    return () => {
      current = false;
    };
  }, [runId, reload]);

  const tests = useMemo(() => {
    const seen = new Map<string, string>();
    positions.forEach((line) => {
      if (!seen.has(line.testId)) {
        seen.set(line.testId, line.testName || line.testId);
      }
    });
    return Array.from(seen.entries());
  }, [positions]);

  if (positions.length === 0) {
    return null;
  }

  const failed = () => intl.formatMessage({ id: "run.positions.failed" });

  const answered = (res: unknown) => {
    setBusy(false);
    if (Array.isArray(res)) {
      setPositions(res as RunPositionLine[]);
      setError(null);
      onChanged?.();
      return true;
    }
    setError(requestFailed(res) ? serverMessage(res) || failed() : failed());
    return false;
  };

  const move = (line: RunPositionLine, to: number) => {
    setBusy(true);
    putToOpenElisServerJsonResponse(
      `/rest/result-runs/${runId}/positions/${line.id}`,
      JSON.stringify({ position: to }),
      answered,
    );
  };

  const remove = (line: RunPositionLine) => {
    setBusy(true);
    deleteFromOpenElisServerFullResponse(
      `/rest/result-runs/${runId}/positions/${line.id}`,
      (response) => {
        if (!response) {
          answered(undefined);
          return;
        }
        response
          .text()
          .then((raw) => {
            const body = raw ? JSON.parse(raw) : {};
            answered(response.ok ? body : { ...body, status: response.status });
          })
          .catch(() => answered({ status: response.status }));
      },
    );
    setRemoving(null);
  };

  const add = () => {
    if (!draft) {
      return;
    }
    setBusy(true);
    postToOpenElisServerJsonResponse(
      `/rest/result-runs/${runId}/positions`,
      JSON.stringify({
        kind: draft.kind,
        testId: draft.testId,
        controlLevel: draft.kind === "CONTROL" ? draft.controlLevel : null,
        parentAnalysisId:
          draft.kind === "DUPLICATE" && draft.parentAnalysisId
            ? draft.parentAnalysisId
            : null,
        position: draft.position === "" ? null : Number(draft.position),
      }),
      (res) => {
        if (answered(res)) {
          setDraft(null);
        }
      },
    );
  };

  const makeAliquot = () => {
    if (!aliquoting) {
      return;
    }
    const { line } = aliquoting;
    setBusy(true);
    postToOpenElisServerJsonResponse(
      `/rest/result-runs/${runId}/positions/${line.id}/aliquot`,
      JSON.stringify({
        parentAnalysisId: line.parentAnalysisId
          ? null
          : aliquoting.parentAnalysisId || null,
        quantity: aliquoting.quantity.trim() || null,
      }),
      (res) => {
        if (answered(res)) {
          setAliquoting(null);
          const made = (res as RunPositionLine[]).find(
            (updated) => updated.id === line.id,
          );
          printAliquotLabel(made?.aliquotLabel);
        }
      },
    );
  };

  const levelName = (level?: string | null) =>
    level
      ? intl.formatMessage({
          id: `admin.testCatalog.qcTargets.level.${level.toLowerCase()}`,
        })
      : "";

  const detailOf = (line: RunPositionLine) => {
    switch (line.kind) {
      case "SAMPLE":
        return line.accession || "";
      case "CONTROL":
        return levelName(line.controlLevel);
      case "DUPLICATE":
        return line.parentAccession
          ? intl.formatMessage(
              { id: "run.qc.item.duplicateOf" },
              { accession: line.parentAccession },
            )
          : intl.formatMessage({ id: "run.positions.technicianPicks" });
      default:
        return "";
    }
  };

  const statusOf = (line: RunPositionLine) => {
    if (line.kind === "SAMPLE") {
      return null;
    }
    if (!line.filled) {
      return (
        <Tag size="sm" type={line.required ? "red" : "gray"}>
          {intl.formatMessage({
            id: line.required
              ? "run.positions.openRequired"
              : "run.positions.open",
          })}
        </Tag>
      );
    }
    return (
      <Tag
        size="sm"
        type={line.outcome === "FAIL" ? "red" : line.outcome ? "green" : "cyan"}
      >
        {line.outcome
          ? intl.formatMessage({ id: `run.positions.outcome.${line.outcome}` })
          : intl.formatMessage({ id: "run.positions.recorded" })}
      </Tag>
    );
  };

  const samplesOf = (testId: string) =>
    positions.filter(
      (line) => line.kind === "SAMPLE" && line.testId === testId,
    );

  const draftReady =
    !!draft &&
    !!draft.testId &&
    (draft.kind !== "CONTROL" || !!draft.controlLevel);

  return (
    <Tile className="runHeaderTile" data-testid="run-positions">
      <h4>
        <FormattedMessage id="run.positions.title" />
      </h4>
      <p className="runsChipNote">
        <FormattedMessage id="run.positions.help" />
      </p>
      {error && (
        <InlineNotification
          kind="error"
          lowContrast
          title={error}
          onClose={() => {
            setError(null);
            return true;
          }}
          data-testid="run-positions-error"
        />
      )}
      <Table size="sm" useZebraStyles={false}>
        <TableHead>
          <TableRow>
            <TableHeader>
              <FormattedMessage id="run.positions.column.position" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="run.positions.column.kind" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="run.positions.column.test" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="run.positions.column.detail" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="run.positions.column.status" />
            </TableHeader>
            {active && (
              <TableHeader>
                <span className="cds--visually-hidden">
                  <FormattedMessage id="run.positions.column.actions" />
                </span>
              </TableHeader>
            )}
          </TableRow>
        </TableHead>
        <TableBody>
          {positions.map((line, index) => (
            <TableRow
              key={line.id}
              data-testid={`run-position-${line.position}`}
            >
              <TableCell>{line.position}</TableCell>
              <TableCell>
                {intl.formatMessage({ id: `run.positions.kind.${line.kind}` })}
              </TableCell>
              <TableCell>{line.testName}</TableCell>
              <TableCell>
                {detailOf(line)}
                {line.aliquotNumber && (
                  <div
                    className="runsChipNote"
                    data-testid={`run-position-aliquot-${line.position}`}
                  >
                    {intl.formatMessage(
                      { id: "run.positions.aliquot" },
                      { number: line.aliquotNumber },
                    )}
                  </div>
                )}
              </TableCell>
              <TableCell>{statusOf(line)}</TableCell>
              {active && (
                <TableCell>
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    renderIcon={ArrowUp}
                    iconDescription={intl.formatMessage({
                      id: "run.positions.moveUp",
                    })}
                    disabled={busy || index === 0}
                    onClick={() => move(line, line.position - 1)}
                    data-testid={`run-position-up-${line.position}`}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    renderIcon={ArrowDown}
                    iconDescription={intl.formatMessage({
                      id: "run.positions.moveDown",
                    })}
                    disabled={busy || index === positions.length - 1}
                    onClick={() => move(line, line.position + 1)}
                    data-testid={`run-position-down-${line.position}`}
                  />
                  {line.kind === "DUPLICATE" && !line.aliquotNumber && (
                    <Button
                      kind="ghost"
                      size="sm"
                      hasIconOnly
                      renderIcon={Barcode}
                      iconDescription={intl.formatMessage({
                        id: "run.positions.makeAliquot",
                      })}
                      disabled={busy}
                      onClick={() => {
                        setError(null);
                        setAliquoting({
                          line,
                          parentAnalysisId: "",
                          quantity: "",
                        });
                      }}
                      data-testid={`run-position-aliquot-make-${line.position}`}
                    />
                  )}
                  {line.aliquotLabel && (
                    <Button
                      kind="ghost"
                      size="sm"
                      hasIconOnly
                      renderIcon={Printer}
                      iconDescription={intl.formatMessage({
                        id: "run.positions.printAliquot",
                      })}
                      onClick={() => printAliquotLabel(line.aliquotLabel)}
                      data-testid={`run-position-aliquot-print-${line.position}`}
                    />
                  )}
                  {line.kind !== "SAMPLE" &&
                    !line.filled &&
                    !line.aliquotNumber && (
                      <Button
                        kind="ghost"
                        size="sm"
                        hasIconOnly
                        renderIcon={TrashCan}
                        iconDescription={intl.formatMessage({
                          id: "run.positions.remove",
                        })}
                        disabled={busy}
                        onClick={() => setRemoving(line)}
                        data-testid={`run-position-remove-${line.position}`}
                      />
                    )}
                </TableCell>
              )}
            </TableRow>
          ))}
        </TableBody>
      </Table>
      {active && !draft && (
        <Button
          kind="tertiary"
          size="sm"
          onClick={() =>
            setDraft({ ...EMPTY_DRAFT, testId: tests[0]?.[0] || "" })
          }
          data-testid="run-position-add"
        >
          <FormattedMessage id="run.positions.add" />
        </Button>
      )}
      {active && draft && (
        <div className="runPositionAdd" data-testid="run-position-add-form">
          <Select
            id="run-position-kind"
            labelText={intl.formatMessage({ id: "run.positions.column.kind" })}
            value={draft.kind}
            onChange={(event) =>
              setDraft({
                ...draft,
                kind: event.target.value as RunPositionKind,
              })
            }
          >
            {QC_KINDS.map((kind) => (
              <SelectItem
                key={kind}
                value={kind}
                text={intl.formatMessage({ id: `run.positions.kind.${kind}` })}
              />
            ))}
          </Select>
          <Select
            id="run-position-test"
            labelText={intl.formatMessage({ id: "run.positions.column.test" })}
            value={draft.testId}
            onChange={(event) =>
              setDraft({
                ...draft,
                testId: event.target.value,
                parentAnalysisId: "",
              })
            }
          >
            {tests.map(([id, name]) => (
              <SelectItem key={id} value={id} text={name} />
            ))}
          </Select>
          {draft.kind === "CONTROL" && (
            <Select
              id="run-position-level"
              labelText={intl.formatMessage({ id: "run.positions.level" })}
              value={draft.controlLevel}
              onChange={(event) =>
                setDraft({ ...draft, controlLevel: event.target.value })
              }
            >
              <SelectItem
                value=""
                text={intl.formatMessage({ id: "run.positions.chooseLevel" })}
              />
              {LEVELS.map((level) => (
                <SelectItem key={level} value={level} text={levelName(level)} />
              ))}
            </Select>
          )}
          {draft.kind === "DUPLICATE" && (
            <Select
              id="run-position-parent"
              labelText={intl.formatMessage({ id: "run.positions.parent" })}
              value={draft.parentAnalysisId}
              onChange={(event) =>
                setDraft({ ...draft, parentAnalysisId: event.target.value })
              }
            >
              <SelectItem
                value=""
                text={intl.formatMessage({
                  id: "run.positions.technicianPicks",
                })}
              />
              {samplesOf(draft.testId).map((line) => (
                <SelectItem
                  key={line.id}
                  value={line.analysisId || ""}
                  text={line.accession || line.analysisId || ""}
                />
              ))}
            </Select>
          )}
          <TextInput
            id="run-position-place"
            type="number"
            min={1}
            labelText={intl.formatMessage({ id: "run.positions.at" })}
            helperText={intl.formatMessage({ id: "run.positions.atHelp" })}
            value={draft.position}
            onChange={(event) =>
              setDraft({ ...draft, position: event.target.value })
            }
          />
          <div className="runHeaderActions">
            <Button
              kind="primary"
              size="sm"
              disabled={busy || !draftReady}
              onClick={add}
              data-testid="run-position-add-save"
            >
              <FormattedMessage id="run.positions.addSave" />
            </Button>
            <Button kind="ghost" size="sm" onClick={() => setDraft(null)}>
              <FormattedMessage id="label.button.cancel" />
            </Button>
          </div>
        </div>
      )}
      <Modal
        open={!!aliquoting}
        size="sm"
        modalHeading={intl.formatMessage({ id: "run.positions.aliquotTitle" })}
        primaryButtonText={intl.formatMessage({
          id: "run.positions.aliquotSave",
        })}
        secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
        primaryButtonDisabled={
          busy ||
          (!!aliquoting &&
            !aliquoting.line.parentAnalysisId &&
            !aliquoting.parentAnalysisId)
        }
        onRequestClose={() => setAliquoting(null)}
        onRequestSubmit={makeAliquot}
        data-testid="run-position-aliquot-modal"
      >
        {aliquoting && (
          <>
            {error && (
              <InlineNotification
                kind="error"
                lowContrast
                hideCloseButton
                title={error}
                data-testid="run-position-aliquot-error"
              />
            )}
            <p>
              <FormattedMessage
                id="run.positions.aliquotBody"
                values={{ position: aliquoting.line.position }}
              />
            </p>
            {aliquoting.line.parentAnalysisId ? (
              <p>{detailOf(aliquoting.line)}</p>
            ) : (
              <Select
                id="run-position-aliquot-parent"
                labelText={intl.formatMessage({ id: "run.positions.parent" })}
                value={aliquoting.parentAnalysisId}
                onChange={(event) =>
                  setAliquoting({
                    ...aliquoting,
                    parentAnalysisId: event.target.value,
                  })
                }
              >
                <SelectItem
                  value=""
                  text={intl.formatMessage({
                    id: "run.positions.chooseParent",
                  })}
                />
                {samplesOf(aliquoting.line.testId).map((sample) => (
                  <SelectItem
                    key={sample.id}
                    value={sample.analysisId || ""}
                    text={sample.accession || sample.analysisId || ""}
                  />
                ))}
              </Select>
            )}
            <TextInput
              id="run-position-aliquot-volume"
              type="number"
              min={0}
              step="any"
              labelText={intl.formatMessage({
                id: "run.positions.aliquotVolume",
              })}
              helperText={intl.formatMessage({
                id: "run.positions.aliquotVolumeHelp",
              })}
              value={aliquoting.quantity}
              onChange={(event) =>
                setAliquoting({ ...aliquoting, quantity: event.target.value })
              }
            />
          </>
        )}
      </Modal>
      <Modal
        open={!!removing}
        danger
        size="xs"
        modalHeading={intl.formatMessage({ id: "run.positions.removeTitle" })}
        primaryButtonText={intl.formatMessage({ id: "run.positions.remove" })}
        secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
        onRequestClose={() => setRemoving(null)}
        onRequestSubmit={() => removing && remove(removing)}
        data-testid="run-position-remove-modal"
      >
        {removing && (
          <p>
            <FormattedMessage
              id="run.positions.removeBody"
              values={{
                kind: intl.formatMessage({
                  id: `run.positions.kind.${removing.kind}`,
                }),
                position: removing.position,
              }}
            />
          </p>
        )}
      </Modal>
    </Tile>
  );
};

export default RunPositions;
