import React, { useEffect, useRef, useState } from "react";
import {
  ActionableNotification,
  Button,
  ComboBox,
  IconButton,
  InlineNotification,
  NumberInput,
  Tag,
} from "@carbon/react";
import { Add, TrashCan } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import { getFromOpenElisServer } from "../../utils/Utils";

export const MAX_REAGENT_ENTRIES = 12;
const SEARCH_DEBOUNCE_MS = 250;

export interface ReagentSearchMatch {
  matchType: "LOT" | "REAGENT";
  reagentId: number;
  reagentName: string;
  unit?: string;
  reorderThreshold?: number | null;
  activeLotCount?: number;
  lotId?: number | null;
  lotNumber?: string | null;
  expirationDate?: string | number | null;
  receiptDate?: string | number | null;
  remainingQuantity?: number | null;
  expired?: boolean;
  expiringSoon?: boolean;
  selectable?: boolean;
  fifoSuggested?: boolean;
}

export interface ReagentLotOption {
  lotId: number;
  lotNumber: string;
  reagentId: number;
  reagentName: string;
  unit?: string;
  reorderThreshold?: number | null;
  expirationDate?: string | number | null;
  receiptDate?: string | number | null;
  remainingQuantity?: number;
  expired?: boolean;
  expiringSoon?: boolean;
  selectable?: boolean;
  fifoSuggested?: boolean;
}

export interface ReagentUsageEntryDraft {
  key: string;
  state: "empty" | "picking_lot" | "resolved";
  reagentId?: number;
  reagentName?: string;
  unit?: string;
  reorderThreshold?: number | null;
  lotId?: number;
  lotNumber?: string;
  expirationDate?: string | number | null;
  remainingQuantity?: number;
  /** Net quantity already persisted for this analysis so edits check delta. */
  savedQuantity?: number;
  quantityUsed: string;
}

export interface ReagentSyncFailure {
  lotId?: number;
  lotNumber?: string;
  code?: string;
  message?: string;
  remainingQuantity?: number | null;
  reconcileUrl?: string;
}

interface ReagentFallbackPickerProps {
  analysisId?: string;
  editable: boolean;
  entries?: ReagentUsageEntryDraft[];
  onEntriesChange?: (
    entries: ReagentUsageEntryDraft[],
    validationError: string | null,
    isUserEdit?: boolean,
    hasSavedUsage?: boolean,
  ) => void;
  syncFailures?: ReagentSyncFailure[];
  reloadVersion?: number;
}

export const createEmptyReagentEntry = (
  suffix?: string,
): ReagentUsageEntryDraft => ({
  key: `reagent-entry-${Date.now()}-${suffix || Math.random().toString(36).slice(2, 7)}`,
  state: "empty",
  quantityUsed: "",
  savedQuantity: 0,
});

const formatExpiry = (value?: string | number | null): string => {
  if (value === undefined || value === null || value === "") {
    return "";
  }
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) {
    return String(value);
  }
  const day = String(parsed.getDate()).padStart(2, "0");
  const month = String(parsed.getMonth() + 1).padStart(2, "0");
  const year = parsed.getFullYear();
  return `${day}/${month}/${year}`;
};

const stepForUnit = (unit?: string): number => {
  const normalized = (unit || "").trim().toLowerCase();
  if (
    normalized === "ml" ||
    normalized === "µl" ||
    normalized === "ul" ||
    normalized === "l"
  ) {
    return 0.1;
  }
  return 1;
};

export const validateReagentEntries = (
  entries: ReagentUsageEntryDraft[],
  intl: ReturnType<typeof useIntl>,
): string | null => {
  for (const entry of entries) {
    if (entry.state !== "resolved" || entry.quantityUsed.trim() === "") {
      continue;
    }
    const qty = Number(entry.quantityUsed);
    if (!Number.isFinite(qty) || qty <= 0) {
      return intl.formatMessage({ id: "label.results.reagents.amountInvalid" });
    }
    const maxAllowed =
      (entry.remainingQuantity ?? 0) + (entry.savedQuantity ?? 0);
    if (entry.remainingQuantity !== undefined && qty > maxAllowed) {
      return intl.formatMessage(
        { id: "error.results.reagentUsage.exceedsRemaining" },
        {
          0: qty,
          1: maxAllowed,
          2: entry.unit || "",
        },
      );
    }
  }
  return null;
};

/**
 * #3530 fallback free-form reagent & lot picker rendered when a test has no
 * Test Catalog reagent links (or to inspect/edit saved unlinked reagent usage).
 */
const ReagentFallbackPicker: React.FC<ReagentFallbackPickerProps> = ({
  analysisId,
  editable,
  entries: controlledEntries,
  onEntriesChange,
  syncFailures = [],
  reloadVersion = 0,
}) => {
  const intl = useIntl();
  const [localEntries, setLocalEntries] = useState<ReagentUsageEntryDraft[]>([
    createEmptyReagentEntry("init"),
  ]);
  const entries = controlledEntries ?? localEntries;

  const [searchResults, setSearchResults] = useState<
    Record<string, ReagentSearchMatch[]>
  >({});
  const [fifoLotsByEntry, setFifoLotsByEntry] = useState<
    Record<string, ReagentLotOption[]>
  >({});
  const debounceTimers = useRef<Record<string, ReturnType<typeof setTimeout>>>(
    {},
  );
  const loadedAnalysisRef = useRef<string | null>(null);
  const hasSavedUsageRef = useRef<boolean>(false);

  const commitEntries = (next: ReagentUsageEntryDraft[], isUserEdit = true) => {
    const safeNext =
      next.length === 0 ? [createEmptyReagentEntry("reset")] : next;
    if (!controlledEntries) {
      setLocalEntries(safeNext);
    }
    onEntriesChange?.(
      safeNext,
      validateReagentEntries(safeNext, intl),
      isUserEdit,
      hasSavedUsageRef.current,
    );
  };

  useEffect(() => {
    const timers = debounceTimers.current;
    return () => {
      Object.values(timers).forEach((timer) => clearTimeout(timer));
    };
  }, []);

  useEffect(() => {
    if (!analysisId) {
      return;
    }
    const reloadKey = `${analysisId}:${reloadVersion}`;
    if (loadedAnalysisRef.current === reloadKey) {
      return;
    }
    loadedAnalysisRef.current = reloadKey;
    getFromOpenElisServer(
      `/rest/inventory/reagent-consumption-events/analysis/${analysisId}`,
      (body?: {
        activeEntries?: Array<{
          lotId: number;
          lotNumber: string;
          reagentId: number;
          reagentName: string;
          quantityUsed: number;
          unit?: string;
          remainingQuantity?: number;
          reorderThreshold?: number | null;
          expirationDate?: string | number | null;
        }>;
      }) => {
        const active = Array.isArray(body?.activeEntries)
          ? body.activeEntries
          : [];
        if (active.length === 0) {
          hasSavedUsageRef.current = false;
          if (reloadVersion > 0) {
            commitEntries([createEmptyReagentEntry("cleared")], false);
          }
          return;
        }
        hasSavedUsageRef.current = true;
        const hydrated: ReagentUsageEntryDraft[] = active.map((item, idx) => ({
          key: `saved-${analysisId}-${item.lotId}-${idx}`,
          state: "resolved",
          reagentId: item.reagentId,
          reagentName: item.reagentName,
          unit: item.unit,
          reorderThreshold: item.reorderThreshold,
          lotId: item.lotId,
          lotNumber: item.lotNumber,
          expirationDate: item.expirationDate,
          remainingQuantity: item.remainingQuantity,
          savedQuantity: item.quantityUsed,
          quantityUsed: String(item.quantityUsed),
        }));
        commitEntries(hydrated, false);
      },
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [analysisId, reloadVersion]);

  const handleSearchInput = (entryKey: string, inputValue: string) => {
    if (debounceTimers.current[entryKey]) {
      clearTimeout(debounceTimers.current[entryKey]);
    }
    const q = (inputValue || "").trim();
    if (!q) {
      setSearchResults((prev) => ({ ...prev, [entryKey]: [] }));
      return;
    }
    debounceTimers.current[entryKey] = setTimeout(() => {
      getFromOpenElisServer(
        `/rest/inventory/reagents/search?q=${encodeURIComponent(q)}`,
        (body?: ReagentSearchMatch[]) => {
          setSearchResults((prev) => ({
            ...prev,
            [entryKey]: Array.isArray(body) ? body : [],
          }));
        },
      );
    }, SEARCH_DEBOUNCE_MS);
  };

  const handleSelectMatch = (
    entryKey: string,
    selectedItem: ReagentSearchMatch | null | undefined,
  ) => {
    if (!selectedItem) {
      return;
    }
    if (selectedItem.matchType === "LOT" && selectedItem.lotId) {
      if (selectedItem.expired || selectedItem.selectable === false) {
        return;
      }
      commitEntries(
        entries.map((entry) =>
          entry.key === entryKey
            ? {
                ...entry,
                state: "resolved",
                reagentId: selectedItem.reagentId,
                reagentName: selectedItem.reagentName,
                unit: selectedItem.unit,
                reorderThreshold: selectedItem.reorderThreshold,
                lotId: selectedItem.lotId || undefined,
                lotNumber: selectedItem.lotNumber || undefined,
                expirationDate: selectedItem.expirationDate,
                remainingQuantity: selectedItem.remainingQuantity ?? undefined,
                quantityUsed: "",
              }
            : entry,
        ),
      );
      return;
    }

    // Reagent name match -> collapse ComboBox and load FIFO lots oldest-first.
    commitEntries(
      entries.map((entry) =>
        entry.key === entryKey
          ? {
              ...entry,
              state: "picking_lot",
              reagentId: selectedItem.reagentId,
              reagentName: selectedItem.reagentName,
              unit: selectedItem.unit,
              reorderThreshold: selectedItem.reorderThreshold,
              lotId: undefined,
              lotNumber: undefined,
              quantityUsed: "",
            }
          : entry,
      ),
    );
    getFromOpenElisServer(
      `/rest/inventory/reagents/${selectedItem.reagentId}/lots/fifo`,
      (body?: ReagentLotOption[]) => {
        setFifoLotsByEntry((prev) => ({
          ...prev,
          [entryKey]: Array.isArray(body) ? body : [],
        }));
      },
    );
  };

  const handlePickFifoLot = (entryKey: string, lot: ReagentLotOption) => {
    if (lot.expired || lot.selectable === false) {
      return;
    }
    commitEntries(
      entries.map((entry) =>
        entry.key === entryKey
          ? {
              ...entry,
              state: "resolved",
              reagentId: lot.reagentId ?? entry.reagentId,
              reagentName: lot.reagentName ?? entry.reagentName,
              unit: lot.unit ?? entry.unit,
              reorderThreshold:
                lot.reorderThreshold !== undefined
                  ? lot.reorderThreshold
                  : entry.reorderThreshold,
              lotId: lot.lotId,
              lotNumber: lot.lotNumber,
              expirationDate: lot.expirationDate,
              remainingQuantity: lot.remainingQuantity,
              quantityUsed: "",
            }
          : entry,
      ),
    );
  };

  const handleResetEntry = (entryKey: string) => {
    commitEntries(
      entries.map((entry) =>
        entry.key === entryKey
          ? {
              ...createEmptyReagentEntry(entryKey),
              key: entry.key,
              savedQuantity: entry.savedQuantity,
            }
          : entry,
      ),
    );
  };

  const handleQuantityChange = (entryKey: string, value: string) => {
    commitEntries(
      entries.map((entry) =>
        entry.key === entryKey ? { ...entry, quantityUsed: value } : entry,
      ),
    );
  };

  const handleAddEntry = () => {
    if (entries.length >= MAX_REAGENT_ENTRIES) {
      return;
    }
    commitEntries([...entries, createEmptyReagentEntry()]);
  };

  const handleRemoveEntry = (entryKey: string) => {
    const remaining = entries.filter((entry) => entry.key !== entryKey);
    commitEntries(remaining);
  };

  const resolvedSaved = entries.filter((e) => e.state === "resolved");
  if (!editable) {
    if (resolvedSaved.length === 0) {
      return null;
    }
    return (
      <div
        className="unifiedReagentFallbackList"
        data-testid="reagent-fallback-readonly"
      >
        {resolvedSaved.map((entry) => (
          <div className="unifiedReagentFallbackRow" key={entry.key}>
            <div className="unifiedReagentResolvedLine">
              <span className="unifiedReagentChip">
                <span className="unifiedAccession">{entry.lotNumber}</span>
                <span>· {entry.reagentName}</span>
              </span>
              <span className="unifiedHistoryFootnote">
                {entry.quantityUsed} {entry.unit || ""}
              </span>
            </div>
          </div>
        ))}
      </div>
    );
  }

  return (
    <div
      className="unifiedReagentFallbackList"
      data-testid="reagent-fallback-picker"
    >
      {entries.map((entry, idx) => {
        const items = searchResults[entry.key] || [];
        const fifoLots = fifoLotsByEntry[entry.key] || [];
        const qtyNum = Number(entry.quantityUsed);
        const hasQty =
          entry.quantityUsed.trim() !== "" && Number.isFinite(qtyNum);
        const maxAllowed =
          (entry.remainingQuantity ?? 0) + (entry.savedQuantity ?? 0);
        const exceedsRemaining =
          entry.state === "resolved" &&
          hasQty &&
          entry.remainingQuantity !== undefined &&
          qtyNum > maxAllowed;
        const delta = hasQty ? qtyNum - (entry.savedQuantity ?? 0) : 0;
        const projectedRemaining =
          entry.remainingQuantity !== undefined
            ? Math.max(0, Number((entry.remainingQuantity - delta).toFixed(2)))
            : undefined;
        const belowReorderThreshold =
          entry.state === "resolved" &&
          !exceedsRemaining &&
          hasQty &&
          delta > 0 &&
          entry.reorderThreshold !== null &&
          entry.reorderThreshold !== undefined &&
          projectedRemaining !== undefined &&
          projectedRemaining < entry.reorderThreshold;

        return (
          <div
            className="unifiedReagentFallbackRow"
            key={entry.key}
            data-testid={`reagent-entry-${idx}`}
          >
            {entry.state === "empty" && (
              <div className="unifiedReagentFallbackSearchLine">
                <div className="unifiedReagentSearchCombo">
                  <ComboBox
                    id={`reagent-search-${analysisId || "row"}-${entry.key}`}
                    size="sm"
                    titleText=""
                    aria-label={intl.formatMessage({
                      id: "label.results.reagents.searchPlaceholder",
                    })}
                    placeholder={intl.formatMessage({
                      id: "label.results.reagents.searchPlaceholder",
                    })}
                    items={items}
                    shouldFilterItem={() => true}
                    itemToString={(item: ReagentSearchMatch | null) => {
                      if (!item) {
                        return "";
                      }
                      if (item.matchType === "LOT") {
                        const exp = formatExpiry(item.expirationDate);
                        return `${item.lotNumber || ""} · ${item.reagentName}${exp ? ` · ${exp}` : ""}`;
                      }
                      return `${item.reagentName} · ${intl.formatMessage(
                        { id: "label.results.reagents.lotCount" },
                        { 0: item.activeLotCount ?? 0 },
                      )}`;
                    }}
                    itemToElement={(item: ReagentSearchMatch) =>
                      item.matchType === "LOT" ? (
                        <span>
                          <span className="unifiedAccession">
                            {item.lotNumber}
                          </span>{" "}
                          · {item.reagentName}
                          {formatExpiry(item.expirationDate)
                            ? ` · ${formatExpiry(item.expirationDate)}`
                            : ""}
                        </span>
                      ) : (
                        <span>
                          {item.reagentName} ·{" "}
                          {intl.formatMessage(
                            { id: "label.results.reagents.lotCount" },
                            { 0: item.activeLotCount ?? 0 },
                          )}
                        </span>
                      )
                    }
                    onInputChange={(val: string) =>
                      handleSearchInput(entry.key, val)
                    }
                    onChange={({ selectedItem }) =>
                      handleSelectMatch(entry.key, selectedItem)
                    }
                  />
                </div>
                <IconButton
                  kind="ghost"
                  size="sm"
                  label={intl.formatMessage({
                    id: "label.results.reagents.remove",
                  })}
                  onClick={() => handleRemoveEntry(entry.key)}
                  data-testid={`remove-reagent-${idx}`}
                >
                  <TrashCan />
                </IconButton>
              </div>
            )}

            {entry.state === "picking_lot" && (
              <div
                className="unifiedReagentFifoGroup"
                data-testid={`fifo-picker-${idx}`}
              >
                <div className="unifiedReagentHead">
                  <strong>{entry.reagentName}</strong>
                  <span className="unifiedHistoryFootnote">
                    <FormattedMessage id="label.results.reagents.availableLotsFifo" />
                  </span>
                  <Button
                    kind="ghost"
                    size="sm"
                    onClick={() => handleResetEntry(entry.key)}
                  >
                    <FormattedMessage id="label.results.reagents.change" />
                  </Button>
                  <IconButton
                    kind="ghost"
                    size="sm"
                    label={intl.formatMessage({
                      id: "label.results.reagents.remove",
                    })}
                    onClick={() => handleRemoveEntry(entry.key)}
                    data-testid={`remove-reagent-${idx}`}
                  >
                    <TrashCan />
                  </IconButton>
                </div>
                {fifoLots.length === 0 && (
                  <div className="unifiedHistoryFootnote">
                    <FormattedMessage id="label.results.reagents.noLots" />
                  </div>
                )}
                {fifoLots.map((lot) => {
                  const disabled = Boolean(lot.expired || !lot.selectable);
                  return (
                    <button
                      type="button"
                      key={lot.lotId}
                      disabled={disabled}
                      title={
                        lot.expired
                          ? intl.formatMessage({
                              id: "label.results.reagents.expiredTooltip",
                            })
                          : undefined
                      }
                      className={`unifiedLotCard unifiedLotCardBtn${lot.expired ? " unifiedLotCardExpired" : ""}`}
                      onClick={() => handlePickFifoLot(entry.key, lot)}
                      data-testid={`fifo-lot-${lot.lotNumber}`}
                    >
                      <span className="unifiedAccession">{lot.lotNumber}</span>
                      {lot.fifoSuggested && (
                        <Tag size="sm" type="teal">
                          <FormattedMessage id="label.results.reagents.fifo" />
                        </Tag>
                      )}
                      {lot.expiringSoon && !lot.expired && (
                        <Tag size="sm" type="warm-gray">
                          <FormattedMessage id="label.results.reagents.expiring" />
                        </Tag>
                      )}
                      <span className="unifiedHistoryFootnote">
                        {formatExpiry(lot.expirationDate) && (
                          <FormattedMessage
                            id="label.results.reagents.expires"
                            values={{ 0: formatExpiry(lot.expirationDate) }}
                          />
                        )}{" "}
                        <FormattedMessage
                          id="label.results.reagents.remaining"
                          values={{
                            0: lot.remainingQuantity ?? "—",
                            1: lot.unit || entry.unit || "",
                          }}
                        />
                      </span>
                    </button>
                  );
                })}
              </div>
            )}

            {entry.state === "resolved" && (
              <>
                <div className="unifiedReagentResolvedLine">
                  <span
                    className="unifiedReagentChip"
                    data-testid={`resolved-chip-${idx}`}
                  >
                    <span className="unifiedAccession">{entry.lotNumber}</span>
                    <span>· {entry.reagentName}</span>
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() => handleResetEntry(entry.key)}
                      data-testid={`change-reagent-${idx}`}
                    >
                      <FormattedMessage id="label.results.reagents.change" />
                    </Button>
                  </span>
                  <NumberInput
                    id={`reagent-fallback-qty-${analysisId || "row"}-${entry.key}`}
                    size="sm"
                    label={intl.formatMessage({
                      id: "label.results.reagents.quantityUsed",
                    })}
                    min={0}
                    step={stepForUnit(entry.unit)}
                    value={entry.quantityUsed}
                    invalid={exceedsRemaining}
                    invalidText={
                      exceedsRemaining
                        ? intl.formatMessage(
                            {
                              id: "error.results.reagentUsage.exceedsRemaining",
                            },
                            {
                              0: qtyNum,
                              1: maxAllowed,
                              2: entry.unit || "",
                            },
                          )
                        : undefined
                    }
                    onChange={(
                      e: unknown,
                      data?: { value?: number | string },
                    ) => {
                      const target = (
                        e as { target?: HTMLInputElement } | undefined
                      )?.target;
                      const nextVal =
                        data?.value !== undefined
                          ? String(data.value)
                          : (target?.value ?? "");
                      handleQuantityChange(entry.key, nextVal);
                    }}
                    className="unifiedMiniNumber"
                  />
                  {entry.unit && (
                    <span className="unifiedHistoryFootnote">{entry.unit}</span>
                  )}
                  <IconButton
                    kind="ghost"
                    size="sm"
                    label={intl.formatMessage({
                      id: "label.results.reagents.remove",
                    })}
                    onClick={() => handleRemoveEntry(entry.key)}
                    data-testid={`remove-reagent-${idx}`}
                  >
                    <TrashCan />
                  </IconButton>
                </div>
                {belowReorderThreshold && (
                  <InlineNotification
                    kind="warning"
                    lowContrast
                    hideCloseButton
                    title={intl.formatMessage(
                      { id: "label.results.reagents.lowStockWarning" },
                      {
                        0: entry.lotNumber,
                        1: projectedRemaining,
                        2: entry.unit || "",
                      },
                    )}
                    data-testid={`low-stock-warning-${idx}`}
                  />
                )}
              </>
            )}
          </div>
        );
      })}

      {entries.length < MAX_REAGENT_ENTRIES && (
        <div>
          <Button
            kind="ghost"
            size="sm"
            renderIcon={Add}
            onClick={handleAddEntry}
            data-testid="add-another-reagent"
          >
            <FormattedMessage id="label.results.reagents.addAnother" />
          </Button>
        </div>
      )}

      {syncFailures.map((failure, index) => (
        <ActionableNotification
          key={`${failure.lotId || index}`}
          kind="error"
          inline
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "label.results.reagents.reconcileTitle",
          })}
          subtitle={intl.formatMessage(
            { id: "label.results.reagents.reconcileDetail" },
            {
              0: failure.lotNumber || String(failure.lotId || ""),
              1: failure.message || failure.code || "",
            },
          )}
          actionButtonLabel={intl.formatMessage({
            id: "label.results.reagents.reconcile",
          })}
          onActionButtonClick={() => {
            window.location.assign(
              failure.reconcileUrl || `/inventory?lotId=${failure.lotId || ""}`,
            );
          }}
          statusIconDescription={intl.formatMessage({
            id: "notification.title",
          })}
          data-testid="reagent-reconcile-notification"
        />
      ))}
    </div>
  );
};

export default ReagentFallbackPicker;
