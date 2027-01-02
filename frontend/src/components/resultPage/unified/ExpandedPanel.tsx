import React, { useContext, useEffect, useState } from "react";
import {
  Button,
  InlineNotification,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  Tag,
  TextInput,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import { rangeNotAppliedKey } from "../../common/rangeNotApplied";
import PolymorphicResultCell, {
  ResultCellRow,
  worklistRowKey,
} from "./PolymorphicResultCell";
import {
  AttachmentsSection,
  OrderInfoSection,
  ProgrammeSection,
  StorageSection,
  useOrderContext,
} from "./orderContextSections";
import CriticalBanner from "./CriticalBanner";
import CriticalCallbackAction from "./CriticalCallbackAction";
import HistorySection from "./HistorySection";
import InterpretationSection from "./InterpretationSection";
import ReagentsQcSection from "./ReagentsQcSection";
import type {
  ReagentSyncFailure,
  ReagentUsageEntryDraft,
} from "./ReagentFallbackPicker";
import type { WaitingRun } from "./runs/WaitingTag";
import AliquotsSection from "./AliquotsSection";
import ReferralAction, {
  ReferralDraft,
  datePlaceholderId,
  emptyReferralDraft,
} from "./ReferralAction";
// the shipped inline non-conformity form (FR-E1) — plain jsx, no types
// eslint-disable-next-line @typescript-eslint/ban-ts-comment
// @ts-ignore
import InlineNceForm from "../../nonconform/common/InlineNceForm";
import MacroTextArea from "../../common/textMacro/MacroTextArea";
import { FlagChip, accentClass } from "./flags";
import { resultFlagFor } from "./resultFlagFor";
import SampleKindTag from "../SampleKindTag";
import EQABadge from "../../eqa/EQABadge";
import { getFromOpenElisServer } from "../../utils/Utils";
import { AnalysisNote, noteVisibleOnRow } from "./noteScope";
import { NceDisposition } from "./nceDisposition";
import { ResultsDomain, formatDomainMessage } from "./domainIntl";
import { dilutionApplies, computeDilutedValue } from "./dilution";
import {
  SectionLayout,
  isSectionOpen,
  rememberSectionChoice,
  resetSectionLayout,
} from "./sectionLayout";
import { labNow } from "../../utils/labClock";
import { ConfigurationContext } from "../../layout/Layout";
import { methodOptions, useTestMethodChoices } from "./methodChoices";
import InstrumentStatusNotice, {
  instrumentOption,
} from "./InstrumentStatusNotice";
import type { InstrumentStatus } from "./InstrumentStatusNotice";

/**
 * OGC-1021 (R2 of OGC-811) — the expanded row panel.
 *
 * Work zone on top, always open (FR-C1): result value + Method + Analyzer
 * (FR-B1/B2) + dilution factor (FR-D5) + dual-axis notes (FR-J1/J2) + the row
 * actions. Below it the reference zone: collapsed-but-summarized sections
 * (FR-C3) that render only when they have content (FR-C5), with the layout
 * remembered per user and a Reset control (FR-C4). The context strip is one
 * compact line with no decorative leading icon (FR-C2, D19).
 */

export interface IdValue {
  id: string;
  value: string;
}

export type { AnalysisNote } from "./noteScope";
export { noteVisibleOnRow } from "./noteScope";

export interface PanelRow extends ResultCellRow {
  accessionNumber?: string;
  testName?: string;
  patientName?: string;
  patientInfo?: string;
  sampleType?: string;
  normalRange?: string;
  rangeNotAppliedReason?: string | null;
  testDate?: string;
  receivedDate?: string;
  technician?: string;
  testMethod?: string;
  analyzerId?: string;
  /** OGC-1015 FR-F3: the test needs the instrument used named before a save. */
  instrumentRequired?: boolean;
  referredOut?: boolean;
  /** QC kind of the sample (BLANK, CONTROL, DUPLICATE); a client sample has none. */
  qcType?: string;
  analysisNotes?: AnalysisNote[];
  /** OGC-1022 (R3): NORMAL | ABNORMAL | CRITICAL | INVALID, computed server-side. */
  resultFlag?: string;
  /** OGC-1022 (R3): display string for the authored critical bounds. */
  criticalRange?: string;
  [key: string]: unknown;
}

export interface NoteDraft {
  text: string;
  visibility: "I" | "E";
}

export interface DilutionDraft {
  measuredValue: string;
  factor: string;
}

export interface RejectDraft {
  rejectReasonId: string;
}

/**
 * Today in the lab's date format, which the server reads the referral date in:
 * dd/MM/yyyy under fr-FR, MM/dd/yyyy otherwise. FR-F2's "defaults to now".
 */
export const todayForReferral = (dateLocale?: string): string => {
  const now = labNow();
  const dd = String(now.getDate()).padStart(2, "0");
  const mm = String(now.getMonth() + 1).padStart(2, "0");
  return dateLocale === "fr-FR"
    ? `${dd}/${mm}/${now.getFullYear()}`
    : `${mm}/${dd}/${now.getFullYear()}`;
};

interface ExpandedPanelProps {
  row: PanelRow;
  domain: ResultsDomain;
  editable: boolean;
  /** Whether attachments can be uploaded/deleted (false for finalized rows). */
  attachmentsEditable?: boolean;
  editing: boolean;
  /**
   * OGC-1200: the row is resulted from a run (its value waits there, or the
   * run's failed control holds it), so nothing is saved from the worklist and
   * no referral or rejection is offered.
   */
  inRun?: boolean;
  /** the worklist's lab unit — scopes OGC-1025 control capture. */
  testSectionId?: string;
  /** analyzerId as loaded from the server — drives the provenance tag (FR-B2). */
  loadedAnalyzerId?: string;
  methods: IdValue[];
  analyzers: IdValue[];
  /** OGC-1015 FR-F2: each instrument's service status, by analyzer id. */
  analyzerStatuses?: Record<string, InstrumentStatus>;
  noteDraft: NoteDraft;
  dilutionDraft: DilutionDraft;
  sectionLayout: SectionLayout;
  onSectionLayoutChange: (layout: SectionLayout) => void;
  onFieldChange: (
    field: "testMethod" | "analyzerId" | "eqaAnalystId",
    value: string,
  ) => void;
  /**
   * #2891: the user cleared this row's Method, so the test's default is no
   * longer offered in its place. The page keeps it across a collapse, which
   * unmounts the panel.
   */
  methodCleared?: boolean;
  onValueChange: (
    field: "resultValue" | "multiSelectResultValues",
    value: string,
  ) => void;
  onNoteDraftChange: (draft: NoteDraft) => void;
  onDilutionDraftChange: (draft: DilutionDraft) => void;
  actions: React.ReactNode;
  /**
   * OGC-1023 (R4): gates result rejection only. Reporting a non-conformity is
   * always available, matching the legacy Results page where the configuration
   * adds/removes the reject column and nothing else.
   */
  allowResultRejection: boolean;
  nceOpen: boolean;
  onNceOpenChange: (open: boolean) => void;
  referralOrganizations: IdValue[];
  referralReasons: IdValue[];
  referralDraft: ReferralDraft | null;
  onReferralDraftChange: (draft: ReferralDraft | null) => void;
  referenceLabReportDate?: string;
  onReferenceLabReportDateChange?: (value: string) => void;
  rejectReasons: IdValue[];
  rejectDraft: RejectDraft | null;
  onRejectDraftChange: (draft: RejectDraft | null) => void;
  interpretationDraft: string | null;
  onInterpretationDraftChange: (draft: string | null) => void;
  nceDisposition: NceDisposition;
  onNceDispositionChange: (disposition: NceDisposition) => void;
  nceRejectReasonId: string;
  onNceRejectReasonChange: (reasonId: string) => void;
  onNceApplyDisposition: (
    disposition: NceDisposition,
    rejectReasonId: string,
  ) => void;
  /** OGC-1200: a control recorded on the row held or released it. */
  onRowHoldChange?: (waitingRun: WaitingRun | null) => void;
  /** #3530 fallback reagent usage entries for unlinked tests. */
  reagentEntries?: ReagentUsageEntryDraft[];
  onReagentEntriesChange?: (
    entries: ReagentUsageEntryDraft[],
    validationError: string | null,
    isUserEdit?: boolean,
    hasSavedUsage?: boolean,
  ) => void;
  reagentSyncFailures?: ReagentSyncFailure[];
  reagentReloadVersion?: number;
  /**
   * Called with true while a phrase code in the note or the interpretation
   * waits for the phrases, then false; the row's saves wait meanwhile.
   */
  onPhrasePendingChange?: (
    field: "note" | "interpretation",
    pending: boolean,
  ) => void;
}

const noteVisibilityTag = (noteType?: string) =>
  noteType === "E" ? (
    <Tag type="teal" size="sm">
      <FormattedMessage id="label.results.note.external" />
    </Tag>
  ) : (
    <Tag type="gray" size="sm">
      <FormattedMessage id="label.results.note.internal" />
    </Tag>
  );

const noteContextTag = (subject?: string) =>
  subject && subject.includes("Modification") ? (
    <Tag type="warm-gray" size="sm">
      <FormattedMessage id="label.results.note.context.modification" />
    </Tag>
  ) : (
    <Tag type="blue" size="sm">
      <FormattedMessage id="label.results.note.context.entry" />
    </Tag>
  );

const ExpandedPanel: React.FC<ExpandedPanelProps> = ({
  row,
  domain,
  editable,
  attachmentsEditable,
  editing,
  inRun = false,
  testSectionId,
  loadedAnalyzerId,
  methods,
  analyzers,
  analyzerStatuses = {},
  noteDraft,
  dilutionDraft,
  sectionLayout,
  onSectionLayoutChange,
  onFieldChange,
  methodCleared = false,
  onValueChange,
  onNoteDraftChange,
  onDilutionDraftChange,
  actions,
  allowResultRejection,
  nceOpen,
  onNceOpenChange,
  referralOrganizations,
  referralReasons,
  referralDraft,
  onReferralDraftChange,
  referenceLabReportDate = "",
  onReferenceLabReportDateChange = () => {},
  rejectReasons,
  rejectDraft,
  onRejectDraftChange,
  interpretationDraft,
  onInterpretationDraftChange,
  nceDisposition,
  onNceDispositionChange,
  nceRejectReasonId,
  onNceRejectReasonChange,
  onNceApplyDisposition,
  onRowHoldChange,
  reagentEntries,
  onReagentEntriesChange,
  reagentSyncFailures,
  reagentReloadVersion,
  onPhrasePendingChange,
}) => {
  const intl = useIntl();
  const { configurationProperties } = (useContext(ConfigurationContext) ||
    {}) as { configurationProperties?: Record<string, string> };
  const rowKey = worklistRowKey(row);

  const methodName =
    methods.find((m) => m.id === row.testMethod)?.value || row.testMethod || "";
  const { choices: methodChoices, defaultMethodId } = useTestMethodChoices(
    row.testId as string | undefined,
  );
  const methodsOffered = methodOptions(
    methodChoices,
    methods,
    row.testMethod as string | undefined,
  );
  const [clearedMethodFor, setClearedMethodFor] = useState<string | null>(null);
  const userClearedMethod = methodCleared || clearedMethodFor === rowKey;
  const displayedMethod =
    row.testMethod || (!userClearedMethod && editable && defaultMethodId) || "";
  const analyzerName =
    analyzers.find((a) => a.id === row.analyzerId)?.value ||
    row.analyzerId ||
    "";

  const reported = computeDilutedValue(
    dilutionDraft.measuredValue,
    dilutionDraft.factor,
  );

  const applyDilution = (draft: DilutionDraft) => {
    onDilutionDraftChange(draft);
    const computed = computeDilutedValue(draft.measuredValue, draft.factor);
    if (computed !== null) {
      onValueChange("resultValue", computed);
    }
  };

  const eqaSchemeId = row.eqaPerAnalyst
    ? (row.eqaSchemeId as string | undefined)
    : undefined;
  const [eqaAnalysts, setEqaAnalysts] = useState<
    { id: string; displayName: string }[]
  >([]);
  const [aliquotsCreated, setAliquotsCreated] = useState(0);
  useEffect(() => {
    if (!eqaSchemeId) {
      return undefined;
    }
    let active = true;
    getFromOpenElisServer(
      `/rest/eqa/schemes/${eqaSchemeId}/eligible-analysts`,
      (list: { id: string; displayName: string }[]) => {
        if (active) {
          setEqaAnalysts(list || []);
        }
      },
    );
    return () => {
      active = false;
    };
  }, [eqaSchemeId]);
  const eqaAnalystId = (row.eqaAnalystId as string | undefined) || "";

  // one order-record fetch per accession feeds Order info + Programme
  const orderContext = useOrderContext(row.accessionNumber);
  // notes and the interpretation are component-scoped on component rows;
  // legacy analysis-level notes (no component id) still show everywhere
  const rowComponentId = row.testResultComponentId as string | undefined;
  // OGC-1200 FR-D6, FR-D7: the run the row's result is recorded in, or the
  // open run it waits in, batched in or opened by its control.
  const rowRunId =
    (row.runId as number | undefined) ??
    (row.waitingRun as { runId?: number } | undefined)?.runId ??
    null;
  const notes = (row.analysisNotes || []).filter((note) =>
    noteVisibleOnRow(note, rowComponentId),
  );
  const latestInterpretation = [...notes]
    .reverse()
    .find((note) => note.subject === "Interpretation")?.text;

  const toggleSection = (sectionId: string, open: boolean) =>
    onSectionLayoutChange(rememberSectionChoice(sectionId, open));

  const flag = resultFlagFor({
    ...row,
    resultValue: editable
      ? row.resultValue
      : (row.rawResultValue ?? row.resultValue),
  });

  return (
    <div className="unifiedExpandedPanel" data-testid={`panel-${rowKey}`}>
      {/* Context strip (FR-C2) — one compact line, no decorative icon */}
      <div className="unifiedContextStrip">
        {domain === "CLINICAL" ? (
          <>
            <span className="unifiedContextPrimary">
              {row.patientName || row.accessionNumber}
            </span>
            {row.patientInfo && <span>{row.patientInfo}</span>}
          </>
        ) : (
          <>
            <span className="unifiedContextPrimary">{row.accessionNumber}</span>
            {row.sampleType && <span>{row.sampleType}</span>}
          </>
        )}
        <span>{row.testName}</span>
        <span
          className="unifiedContextSampleKind"
          data-testid={`sample-kind-${rowKey}`}
        >
          <FormattedMessage id="column.name.sampleKind" />
          {row.eqaSample ? (
            <EQABadge priority={row.eqaPriority} />
          ) : (
            <SampleKindTag qcType={row.qcType} />
          )}
        </span>
        {row.referredOut && (
          <Tag type="cyan" size="sm">
            <FormattedMessage id="label.results.referredOut" />
          </Tag>
        )}
      </div>

      {/* WORK ZONE (FR-C1) — always open */}
      <div className="unifiedWorkZone">
        <div className="unifiedWorkZoneGrid">
          <div>
            <div className="cds--label">
              <FormattedMessage id="label.results.result" />
            </div>
            <div className={`unifiedWorkZoneValue ${accentClass(flag)}`}>
              <PolymorphicResultCell
                row={row}
                editable={editable}
                onValueChange={onValueChange}
                scope="panel"
              />
              {row.unitsOfMeasure && <span>{row.unitsOfMeasure}</span>}
              <FlagChip flag={flag} />
            </div>
            {rangeNotAppliedKey(row) && (
              <div
                className="unifiedWorkZoneRange"
                data-testid="range-not-applied"
              >
                <FormattedMessage id={rangeNotAppliedKey(row) as string} />
              </div>
            )}
            {row.normalRange && (
              <div className="unifiedWorkZoneRange">
                {formatDomainMessage(intl, "label.results.range", domain)}:{" "}
                {row.normalRange} {row.unitsOfMeasure || ""}
                {row.criticalRange && (
                  <span className="unifiedCriticalRange">
                    {" "}
                    <FormattedMessage id="label.results.critical.range" />:{" "}
                    {row.criticalRange}
                  </span>
                )}
              </div>
            )}
          </div>

          <div>
            <div className="cds--label">
              <FormattedMessage id="label.results.method" />
              {loadedAnalyzerId && (
                <Tag type="cool-gray" size="sm" className="unifiedProvenance">
                  <FormattedMessage id="label.results.fromAnalyzer" />
                </Tag>
              )}
            </div>
            {editable ? (
              <Select
                id={`method-${rowKey}`}
                noLabel
                value={displayedMethod}
                onChange={(e: React.ChangeEvent<HTMLSelectElement>) => {
                  setClearedMethodFor(e.target.value === "" ? rowKey : null);
                  onFieldChange("testMethod", e.target.value);
                }}
              >
                <SelectItem text="" value="" />
                {methodsOffered.map((m) => (
                  <SelectItem text={m.value} value={m.id} key={m.id} />
                ))}
              </Select>
            ) : (
              <span>{methodName || "—"}</span>
            )}

            <div className="cds--label unifiedFieldSpacer">
              <FormattedMessage id="label.results.analyzer" />
              {row.instrumentRequired && (
                <span data-testid={`analyzer-required-${rowKey}`}>
                  {" "}
                  <FormattedMessage id="analyzer.picker.required" />
                </span>
              )}
            </div>
            {editable ? (
              <Select
                id={`analyzer-${rowKey}`}
                noLabel
                value={row.analyzerId || ""}
                invalid={Boolean(row.instrumentRequired && !row.analyzerId)}
                invalidText={intl.formatMessage({
                  id: "analyzer.picker.instrumentRequired",
                })}
                onChange={(e: React.ChangeEvent<HTMLSelectElement>) =>
                  onFieldChange("analyzerId", e.target.value)
                }
              >
                <SelectItem
                  text={intl.formatMessage({
                    id: "label.results.analyzer.none",
                  })}
                  value=""
                />
                {analyzers.map((a) => (
                  <SelectItem
                    text={instrumentOption(
                      intl,
                      a.value,
                      analyzerStatuses[String(a.id)],
                    )}
                    value={a.id}
                    key={a.id}
                  />
                ))}
              </Select>
            ) : (
              <span>
                {analyzerName || (
                  <FormattedMessage id="label.results.analyzer.none" />
                )}
              </span>
            )}
            {row.analyzerId && (
              <InstrumentStatusNotice
                status={analyzerStatuses[String(row.analyzerId)]}
                testId={`analyzer-status-${rowKey}`}
              />
            )}
            <div className="unifiedFieldHint">
              <FormattedMessage id="label.results.methodAnalyzerHint" />
            </div>

            {eqaSchemeId && (
              <>
                <div className="cds--label unifiedFieldSpacer">
                  <FormattedMessage id="eqa.result.analyst" />
                </div>
                {editable ? (
                  <Select
                    id={`eqaAnalyst-${rowKey}`}
                    noLabel
                    value={eqaAnalystId}
                    invalid={!eqaAnalystId}
                    invalidText={intl.formatMessage({
                      id: "eqa.result.analystRequired",
                    })}
                    onChange={(e: React.ChangeEvent<HTMLSelectElement>) =>
                      onFieldChange("eqaAnalystId", e.target.value)
                    }
                  >
                    <SelectItem
                      text={intl.formatMessage({
                        id: "eqa.result.analystChoose",
                      })}
                      value=""
                    />
                    {eqaAnalysts.map((analyst) => (
                      <SelectItem
                        text={analyst.displayName}
                        value={analyst.id}
                        key={analyst.id}
                      />
                    ))}
                  </Select>
                ) : (
                  <span>
                    {eqaAnalysts.find((a) => a.id === eqaAnalystId)
                      ?.displayName || "—"}
                  </span>
                )}
              </>
            )}
          </div>
        </div>

        {/* Dual-axis notes (FR-J1/J2) */}
        <div className="unifiedNotes">
          <div className="cds--label">
            <FormattedMessage id="label.results.notes" /> ({notes.length})
          </div>
          {notes.map((note, index) => (
            <div className="unifiedNoteItem" key={index}>
              <div className="unifiedNoteMeta">
                <span>{note.date}</span>
                <span>{note.author}</span>
                {noteContextTag(note.subject)}
                {noteVisibilityTag(note.noteType)}
                {rowComponentId && !note.testResultComponentId && (
                  <Tag type="cool-gray" size="sm">
                    <FormattedMessage id="label.results.note.analysisLevel" />
                  </Tag>
                )}
              </div>
              <div>{note.text}</div>
            </div>
          ))}
          {editable && (
            <div className="unifiedNoteComposer">
              <div className="unifiedNoteMeta">
                <FormattedMessage id="label.results.note.context" />:{" "}
                {editing ? (
                  <Tag type="warm-gray" size="sm">
                    <FormattedMessage id="label.results.note.context.modification" />
                  </Tag>
                ) : (
                  <Tag type="blue" size="sm">
                    <FormattedMessage id="label.results.note.context.entry" />
                  </Tag>
                )}
                <span className="unifiedFieldHint">
                  <FormattedMessage id="label.results.note.context.auto" />
                </span>
              </div>
              <RadioButtonGroup
                legendText={intl.formatMessage({
                  id: "label.results.note.visibility",
                })}
                name={`note-visibility-${rowKey}`}
                valueSelected={noteDraft.visibility}
                onChange={(value: string) =>
                  onNoteDraftChange({
                    ...noteDraft,
                    visibility: value === "E" ? "E" : "I",
                  })
                }
              >
                <RadioButton
                  id={`note-internal-${rowKey}`}
                  labelText={intl.formatMessage({
                    id: "label.results.note.internal",
                  })}
                  value="I"
                />
                <RadioButton
                  id={`note-external-${rowKey}`}
                  labelText={intl.formatMessage({
                    id: "label.results.note.external",
                  })}
                  value="E"
                />
              </RadioButtonGroup>
              <MacroTextArea
                id={`note-text-${rowKey}`}
                context="RESULT_NOTE"
                labelText={intl.formatMessage({ id: "label.results.notes" })}
                hideLabel
                rows={2}
                placeholder={intl.formatMessage({
                  id: "label.results.note.placeholder",
                })}
                value={noteDraft.text}
                onChange={(e: React.ChangeEvent<HTMLTextAreaElement>) =>
                  onNoteDraftChange({ ...noteDraft, text: e.target.value })
                }
                onPendingChange={
                  onPhrasePendingChange &&
                  ((pending: boolean) => onPhrasePendingChange("note", pending))
                }
              />
              {noteDraft.visibility === "E" && (
                <InlineNotification
                  kind="warning"
                  lowContrast
                  hideCloseButton
                  title={intl.formatMessage({
                    id: "label.results.note.externalWarning",
                  })}
                />
              )}
            </div>
          )}
        </div>

        <div className="unifiedWorkZoneActions">
          {actions}
          <Button
            kind="tertiary"
            size="sm"
            className="unifiedNceButton"
            onClick={() => onNceOpenChange(!nceOpen)}
            data-testid={`nce-toggle-${rowKey}`}
          >
            <FormattedMessage id="label.results.nce.report" />
          </Button>
          {allowResultRejection && !inRun && (
            <Button
              kind="ghost"
              size="sm"
              onClick={() =>
                onRejectDraftChange(rejectDraft ? null : { rejectReasonId: "" })
              }
              data-testid={`reject-toggle-${rowKey}`}
            >
              <FormattedMessage id="label.results.reject.result" />
            </Button>
          )}
          {/* A referred test cannot be referred again: the save has no way to
              amend an existing referral, so a second click would raise a rival
              one. The referral is edited or cancelled from Referred Out. */}
          {!inRun && (
            <>
              <Button
                kind="ghost"
                size="sm"
                disabled={row.referredOut}
                onClick={() =>
                  onReferralDraftChange(
                    referralDraft
                      ? null
                      : emptyReferralDraft(
                          todayForReferral(
                            configurationProperties?.DEFAULT_DATE_LOCALE,
                          ),
                        ),
                  )
                }
                data-testid={`referral-toggle-${rowKey}`}
              >
                {row.referredOut ? (
                  <FormattedMessage id="label.results.referredOut" />
                ) : referralDraft ? (
                  <FormattedMessage id="label.results.referral.editing" />
                ) : (
                  <FormattedMessage id="label.results.referral.refer" />
                )}
              </Button>
              <span className="unifiedFieldHint">
                <FormattedMessage id="label.results.saveHint" />
              </span>
            </>
          )}
        </div>

        {allowResultRejection && rejectReasons.length > 0 && rejectDraft && (
          <div className="unifiedRejectRow" data-testid={`reject-${rowKey}`}>
            <Select
              id={`reject-reason-${rowKey}`}
              labelText={intl.formatMessage({
                id: "label.results.reject.reason",
              })}
              value={rejectDraft.rejectReasonId}
              onChange={(e: React.ChangeEvent<HTMLSelectElement>) =>
                onRejectDraftChange({ rejectReasonId: e.target.value })
              }
            >
              <SelectItem value="" text="" />
              {rejectReasons.map((reason) => (
                <SelectItem
                  key={reason.id}
                  value={reason.id}
                  text={reason.value}
                />
              ))}
            </Select>
            <span className="unifiedFieldHint">
              <FormattedMessage id="label.results.reject.hint" />
            </span>
            <Button
              kind="ghost"
              size="sm"
              onClick={() => onRejectDraftChange(null)}
            >
              <FormattedMessage id="label.results.referral.cancel" />
            </Button>
          </div>
        )}

        {referralDraft && (
          <ReferralAction
            rowKey={rowKey}
            organizations={referralOrganizations}
            reasons={referralReasons}
            draft={referralDraft}
            onDraftChange={(draft) => onReferralDraftChange(draft)}
            onCancel={() => onReferralDraftChange(null)}
          />
        )}

        {/* Typing in a result the reference laboratory reported: its own report
            date belongs to the referral, not to this laboratory's entry date,
            and the External Referrals report prints it. */}
        {row.referredOut && (
          <div data-testid={`referral-report-date-row-${rowKey}`}>
            <TextInput
              id={`referral-report-date-${rowKey}`}
              labelText={intl.formatMessage({
                id: "label.results.referral.reportDate",
              })}
              placeholder={intl.formatMessage({
                id: datePlaceholderId(
                  configurationProperties?.DEFAULT_DATE_LOCALE,
                ),
              })}
              value={referenceLabReportDate}
              onChange={(e: React.ChangeEvent<HTMLInputElement>) =>
                onReferenceLabReportDateChange(e.target.value)
              }
            />
          </div>
        )}
      </div>

      {/* Inline NCE (FR-E1/E2) — the shipped form, embedded, auto-linked to
          this sample + result */}
      {nceOpen && (
        <div className="unifiedNceEmbed" data-testid={`nce-${rowKey}`}>
          <InlineNceForm
            resultRow={row}
            onClose={() => onNceOpenChange(false)}
            onSubmitSuccess={() => {
              onNceApplyDisposition(nceDisposition, nceRejectReasonId);
              onNceOpenChange(false);
            }}
          />
          {/* FR-E3 — result disposition applied when the NCE is submitted;
              refer-out is a separate row action, never a disposition */}
          <div
            className="unifiedDisposition"
            data-testid={`disposition-${rowKey}`}
          >
            <span className="cds--label">
              <FormattedMessage id="label.results.nce.disposition" />
            </span>
            <div className="unifiedDispositionTiles">
              {(
                [
                  ["NONE", "label.results.nce.disposition.none"],
                  ["CANCEL", "label.results.nce.disposition.cancel"],
                  ["REJECT", "label.results.nce.disposition.reject"],
                  ["RETEST", "label.results.nce.disposition.retest"],
                ] as [NceDisposition, string][]
              )
                .filter(([value]) => value !== "REJECT" || allowResultRejection)
                .map(([value, labelKey]) => (
                  <button
                    type="button"
                    key={value}
                    className={`unifiedDispositionTile${
                      nceDisposition === value
                        ? " unifiedDispositionTile--selected"
                        : ""
                    }`}
                    onClick={() => onNceDispositionChange(value)}
                    data-testid={`disposition-${value}`}
                  >
                    <strong>
                      <FormattedMessage id={labelKey} />
                    </strong>
                    <span className="unifiedBucketText">
                      <FormattedMessage id={`${labelKey}.detail`} />
                    </span>
                  </button>
                ))}
            </div>
            {nceDisposition === "REJECT" && (
              <Select
                id={`nce-reject-reason-${rowKey}`}
                labelText={intl.formatMessage({
                  id: "label.results.reject.reason",
                })}
                value={nceRejectReasonId}
                onChange={(e: React.ChangeEvent<HTMLSelectElement>) =>
                  onNceRejectReasonChange(e.target.value)
                }
              >
                <SelectItem value="" text="" />
                {rejectReasons.map((reason) => (
                  <SelectItem
                    key={reason.id}
                    value={reason.id}
                    text={reason.value}
                  />
                ))}
              </Select>
            )}
            <span className="unifiedFieldHint">
              <FormattedMessage id="label.results.nce.disposition.hint" />
            </span>
          </div>
        </div>
      )}

      {/* Critical banner (FR-C2) — the one full-width banner. The person
          entering the value acknowledges it at Save (OGC-1417); the banner's
          dashboard acknowledgement is the follow-up. */}
      {flag === "CRITICAL" && !row.eqaSample && (
        <CriticalBanner
          analysisId={row.analysisId as string | undefined}
          criticalRange={row.criticalRange}
        />
      )}
      {flag === "CRITICAL" && !editable && !row.eqaSample && (
        <CriticalCallbackAction
          row={{
            resultId: row.resultId as string | undefined,
            testName: row.testName as string | undefined,
            resultValue: row.resultValue as string | undefined,
            unitsOfMeasure: row.unitsOfMeasure as string | undefined,
            accessionNumber: row.accessionNumber as string | undefined,
          }}
        />
      )}

      {/* CONSUMABLES & QUALITY (R5/R6 — OGC-1024/OGC-1025) */}
      <ReagentsQcSection
        testId={row.testId as string | undefined}
        analysisId={row.analysisId as string | undefined}
        runId={rowRunId}
        hasSavedResult={Boolean(row.resultId)}
        runOfOneOpen={Boolean(row.runOfOneOpen)}
        onRowHoldChange={onRowHoldChange}
        reagentEntries={reagentEntries}
        onReagentEntriesChange={onReagentEntriesChange}
        reagentSyncFailures={reagentSyncFailures}
        reagentReloadVersion={reagentReloadVersion}
        editable={editable}
        resultType={row.resultType}
        testSectionId={testSectionId}
        unitOfMeasure={row.unitsOfMeasure}
        fromAnalyzerId={loadedAnalyzerId}
        analyzerName={
          analyzers.find((a) => a.id === loadedAnalyzerId)?.value as
            | string
            | undefined
        }
        open={isSectionOpen(sectionLayout, "combo", true)}
        onToggle={(open) => toggleSection("combo", open)}
        dilution={
          editable && dilutionApplies(row.resultType) ? (
            <div className="unifiedDilution">
              <TextInput
                id={`dilution-measured-${rowKey}`}
                labelText={intl.formatMessage({
                  id: "label.results.dilution.measured",
                })}
                type="number"
                value={dilutionDraft.measuredValue}
                onChange={(e: React.ChangeEvent<HTMLInputElement>) =>
                  applyDilution({
                    ...dilutionDraft,
                    measuredValue: e.target.value,
                  })
                }
              />
              <TextInput
                id={`dilution-factor-${rowKey}`}
                labelText={intl.formatMessage({
                  id: "label.results.dilution.factor",
                })}
                type="number"
                value={dilutionDraft.factor}
                onChange={(e: React.ChangeEvent<HTMLInputElement>) =>
                  applyDilution({ ...dilutionDraft, factor: e.target.value })
                }
              />
              {reported !== null && (
                <span className="unifiedDilutionComputed">
                  <FormattedMessage
                    id="label.results.dilution.reported"
                    values={{ 0: reported }}
                  />
                </span>
              )}
            </div>
          ) : undefined
        }
      />

      {/* REFERENCE ZONE (FR-C3/C4/C5) */}
      <div className="unifiedRefZone">
        <div className="unifiedRefZoneHeader">
          <span className="unifiedRefZoneLabel">
            <FormattedMessage id="label.results.referenceZone" />
          </span>
          {Object.keys(sectionLayout).length > 0 && (
            <Tag type="blue" size="sm">
              <FormattedMessage id="label.results.layoutRemembered" />
            </Tag>
          )}
          <Button
            kind="ghost"
            size="sm"
            onClick={() => onSectionLayoutChange(resetSectionLayout())}
          >
            <FormattedMessage id="label.results.resetLayout" />
          </Button>
        </div>

        <OrderInfoSection
          open={isSectionOpen(sectionLayout, "orderInfo", false)}
          onToggle={(open) => toggleSection("orderInfo", open)}
          order={orderContext}
          sampleType={row.sampleType}
          receivedDate={row.receivedDate}
          technician={row.technician}
        />

        <AliquotsSection
          accessionNumber={row.accessionNumber}
          sampleItemId={row.sampleItemId as string | undefined}
          open={isSectionOpen(sectionLayout, "aliquots", false)}
          onToggle={(open) => toggleSection("aliquots", open)}
          onCreated={() => setAliquotsCreated((count) => count + 1)}
        />

        {domain === "CLINICAL" && (
          <InterpretationSection
            testId={row.testId as string | undefined}
            componentId={row.testResultComponentId as string | undefined}
            resultValue={row.resultValue as string | undefined}
            dictionaryOptions={row.dictionaryResults}
            latestInterpretation={latestInterpretation}
            draft={interpretationDraft}
            onDraftChange={onInterpretationDraftChange}
            editable={editable}
            openOverride={sectionLayout["interpretation"]}
            onToggle={(open) => toggleSection("interpretation", open)}
            onPendingChange={
              onPhrasePendingChange &&
              ((pending: boolean) =>
                onPhrasePendingChange("interpretation", pending))
            }
          />
        )}

        <ProgrammeSection
          open={isSectionOpen(sectionLayout, "program", false)}
          onToggle={(open) => toggleSection("program", open)}
          order={orderContext}
          eqaSample={Boolean(row.eqaSample)}
          eqaPriority={row.eqaPriority as string | undefined}
        />

        <StorageSection
          open={isSectionOpen(sectionLayout, "storage", false)}
          onToggle={(open) => toggleSection("storage", open)}
          sampleItemId={row.sampleItemId as string | undefined}
          accessionNumber={row.accessionNumber}
          sampleType={row.sampleType}
          editable={editable}
          refreshToken={aliquotsCreated}
        />

        <AttachmentsSection
          open={isSectionOpen(sectionLayout, "attachments", false)}
          onToggle={(open) => toggleSection("attachments", open)}
          accessionNumber={row.accessionNumber}
          analysisId={row.analysisId as string | undefined}
          componentId={row.testResultComponentId as string | undefined}
          // Non-finalized saved rows still allow managing attachments without
          // entering result edit mode; finalized/released rows are read-only.
          editable={
            attachmentsEditable !== undefined
              ? attachmentsEditable
              : String(row.analysisStatusId || "") !== "6"
          }
        />

        <HistorySection
          analysisId={row.analysisId as string | undefined}
          componentId={rowComponentId}
          runId={rowRunId}
          testId={row.testId as string | undefined}
          open={isSectionOpen(sectionLayout, "history", false)}
          onToggle={(open) => toggleSection("history", open)}
        />
      </div>
    </div>
  );
};

export default ExpandedPanel;
