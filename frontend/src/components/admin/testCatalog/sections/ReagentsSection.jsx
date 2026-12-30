import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Stack,
  Button,
  Select,
  SelectItem,
  NumberInput,
  ComboBox,
  Modal,
  DataTable,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  TableContainer,
  DataTableSkeleton,
  Tag,
  InlineNotification,
} from "@carbon/react";
import CultureMediaDefaultsModal from "./CultureMediaDefaultsModal";
import { Add, TrashCan } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServer,
  deleteFromOpenElisServer,
} from "../../../utils/Utils";
import LinkReagentModal from "./LinkReagentModal";

/**
 * OGC-949 M15 / OGC-991 + OGC-992 + OGC-993 (epic OGC-762) — Reagents section.
 *
 * Lists reagents linked to this test (GET /rest/test-catalog/{testId}/reagents,
 * OGC-987) with current stock from inventory (OGC-991); links reagents via the
 * Link Reagent modal (OGC-992); and edits usage type / quantity / unit inline
 * with auto-save on blur, plus per-row unlink with confirmation (OGC-993).
 */

// Common reagent-consumption units; the ComboBox also accepts custom values.
const UNIT_OPTIONS = ["mL", "µL", "L", "mg", "g", "count", "drops", "units"];

const seedOf = (r) => ({
  usageType: r.usageType || "PRIMARY",
  quantityPerTest: r.quantityPerTest != null ? String(r.quantityPerTest) : "",
  quantityUnit: r.quantityUnit || "",
});

/** quantity_unit holds 50 characters, stored as typed (OGC-1465). */
const UNIT_MAX_LENGTH = 50;

const unitTooLong = (unit) => (unit || "").length > UNIT_MAX_LENGTH;

const ReagentsSection = ({ testId }) => {
  const intl = useIntl();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [cultureTarget, setCultureTarget] = useState(null);
  const [reagents, setReagents] = useState([]);
  const [edits, setEdits] = useState({});
  const [linkModalOpen, setLinkModalOpen] = useState(false);
  const [unlinkTarget, setUnlinkTarget] = useState(null);
  const [notification, setNotification] = useState(null);
  const [saving, setSaving] = useState(false);

  /**
   * Fetches the links. A background reload keeps the section (and an open Link
   * dialog) mounted and leaves the list as it is if the fetch fails.
   */
  const load = useCallback(
    (background = false) => {
      if (!testId) {
        return;
      }
      if (!background) {
        setLoading(true);
        setError(false);
      }
      getFromOpenElisServer(`/rest/test-catalog/${testId}/reagents`, (res) => {
        setLoading(false);
        if (!res) {
          if (!background) {
            setError(true);
          }
          return;
        }
        setReagents(res);
      });
    },
    [testId],
  );

  useEffect(() => {
    load();
  }, [load]);

  const seededFrom = useRef({});

  // Seed a row's editable model when it is new or its stored values changed; a
  // pending edit on any other row survives a reload or another row's save.
  useEffect(() => {
    const previous = seededFrom.current;
    const seeds = {};
    reagents.forEach((r) => {
      seeds[r.id] = seedOf(r);
    });
    seededFrom.current = seeds;
    setEdits((prev) => {
      const next = {};
      Object.entries(seeds).forEach(([id, seed]) => {
        const unchanged =
          prev[id] &&
          previous[id] &&
          JSON.stringify(previous[id]) === JSON.stringify(seed);
        next[id] = unchanged ? prev[id] : seed;
      });
      return next;
    });
  }, [reagents]);

  const byId = {};
  reagents.forEach((r) => {
    byId[r.id] = r;
  });

  const setEdit = (id, field, value) => {
    setEdits((prev) => ({ ...prev, [id]: { ...prev[id], [field]: value } }));
  };

  const stockTagType = (link) => {
    const stock = link.currentStock != null ? link.currentStock : 0;
    if (stock <= 0) {
      return "red";
    }
    if (link.lowStockThreshold != null && stock <= link.lowStockThreshold) {
      return "yellow";
    }
    return "green";
  };

  /** Whether this row's pending edit differs from what the server holds. */
  const isRowDirty = (id) => {
    const link = byId[id];
    if (!link) {
      return false;
    }
    const current = edits[id] || {};
    return !(
      current.usageType === (link.usageType || "PRIMARY") &&
      String(current.quantityPerTest ?? "") ===
        (link.quantityPerTest != null ? String(link.quantityPerTest) : "") &&
      (current.quantityUnit || "") === (link.quantityUnit || "")
    );
  };

  // PUT one row (usage type / quantity / unit). Driven by Save, never by leaving a
  // field. On failure the edited values stay on screen, and Save sends them again.
  const saveRow = (id, overrides, onDone) => {
    const link = byId[id];
    if (!link) {
      onDone(false);
      return;
    }
    const current = { ...edits[id], ...overrides };
    const unchanged =
      current.usageType === (link.usageType || "PRIMARY") &&
      String(current.quantityPerTest ?? "") ===
        (link.quantityPerTest != null ? String(link.quantityPerTest) : "") &&
      (current.quantityUnit || "") === (link.quantityUnit || "");
    if (unchanged) {
      onDone(true);
      return;
    }
    const payload = {
      usageType: current.usageType,
      quantityPerTest:
        current.quantityPerTest === "" || current.quantityPerTest == null
          ? null
          : Number(current.quantityPerTest),
      quantityUnit: current.quantityUnit || null,
    };
    putToOpenElisServer(
      `/rest/test-catalog/${testId}/reagents/${link.reagentId}`,
      JSON.stringify(payload),
      (status) => {
        const ok = status >= 200 && status < 300;
        if (ok) {
          setReagents((prev) =>
            prev.map((r) => (r.id === id ? { ...r, ...payload } : r)),
          );
        }
        onDone(ok);
      },
    );
  };

  const dirtyRowIds = reagents.map((r) => r.id).filter(isRowDirty);

  // Commit every pending row edit. One outcome for the batch, so a partial failure
  // leaves the edits in place to retry rather than reporting success.
  const handleSave = () => {
    if (dirtyRowIds.length === 0 || saving) {
      return;
    }
    if (dirtyRowIds.some((id) => unitTooLong(edits[id]?.quantityUnit))) {
      setNotification({
        kind: "error",
        text: intl.formatMessage({
          id: "label.testCatalog.reagents.unitTooLong",
        }),
      });
      return;
    }
    setSaving(true);
    setNotification(null);
    let pending = dirtyRowIds.length;
    let failed = 0;
    dirtyRowIds.forEach((id) => {
      saveRow(id, {}, (ok) => {
        if (!ok) {
          failed += 1;
        }
        pending -= 1;
        if (pending > 0) {
          return;
        }
        setSaving(false);
        setNotification({
          kind: failed > 0 ? "error" : "success",
          text: intl.formatMessage({
            id:
              failed > 0
                ? "label.testCatalog.reagents.saveError"
                : "label.testCatalog.reagents.updated",
          }),
        });
      });
    });
  };

  const handleCancel = () => {
    setEdits(reagents.reduce((acc, r) => ({ ...acc, [r.id]: seedOf(r) }), {}));
    setNotification(null);
  };

  const confirmUnlink = () => {
    const link = unlinkTarget;
    if (!link) {
      return;
    }
    deleteFromOpenElisServer(
      `/rest/test-catalog/${testId}/reagents/${link.reagentId}`,
      (status) => {
        setUnlinkTarget(null);
        if (status >= 200 && status < 300) {
          setNotification({
            kind: "success",
            text: intl.formatMessage({
              id: "label.testCatalog.reagents.unlinked",
            }),
          });
          load();
        } else {
          setNotification({
            kind: "error",
            text: intl.formatMessage({
              id: "label.testCatalog.reagents.unlinkError",
            }),
          });
        }
      },
    );
  };

  const headers = [
    {
      key: "reagentName",
      header: intl.formatMessage({ id: "label.testCatalog.reagents.col.name" }),
    },
    {
      key: "usageType",
      header: intl.formatMessage({
        id: "label.testCatalog.reagents.col.usage",
      }),
    },
    {
      key: "quantityPerTest",
      header: intl.formatMessage({ id: "label.testCatalog.reagents.col.qty" }),
    },
    {
      key: "stock",
      header: intl.formatMessage({
        id: "label.testCatalog.reagents.col.stock",
      }),
    },
    {
      key: "actions",
      header: intl.formatMessage({
        id: "label.testCatalog.reagents.col.actions",
      }),
    },
  ];

  // DataTable drives column sorting; sort keys are the server-side values.
  // Editable cells below read from `edits`/`byId`, keyed by the stable row id.
  const rows = reagents.map((link) => ({
    id: link.id,
    reagentName: link.reagentName,
    usageType: link.usageType,
    quantityPerTest: link.quantityPerTest != null ? link.quantityPerTest : "",
    stock: link.currentStock != null ? link.currentStock : 0,
    actions: "",
  }));

  if (loading) {
    return (
      <DataTableSkeleton
        columnCount={headers.length}
        rowCount={3}
        showHeader={false}
        showToolbar={false}
        data-testid="reagents-skeleton"
      />
    );
  }

  if (error) {
    return (
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title={intl.formatMessage({ id: "error.title" })}
        subtitle={intl.formatMessage({
          id: "label.testCatalog.reagents.loadError",
        })}
      />
    );
  }

  return (
    <Stack gap={6} data-testid="reagents-section">
      {cultureTarget && (
        <CultureMediaDefaultsModal
          testId={testId}
          link={cultureTarget}
          onClose={() => setCultureTarget(null)}
          onSaved={() => {
            setCultureTarget(null);
            load();
          }}
        />
      )}
      {notification && (
        <InlineNotification
          kind={notification.kind}
          lowContrast
          title={notification.text}
          onCloseButtonClick={() => setNotification(null)}
        />
      )}

      <div style={{ display: "flex", justifyContent: "flex-end" }}>
        <Button
          kind="ghost"
          size="sm"
          renderIcon={Add}
          onClick={() => setLinkModalOpen(true)}
          data-testid="link-reagent-button"
        >
          {intl.formatMessage({ id: "label.testCatalog.reagents.linkButton" })}
        </Button>
      </div>

      {reagents.length === 0 ? (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({ id: "label.testCatalog.reagents.empty" })}
        />
      ) : (
        <DataTable rows={rows} headers={headers} isSortable>
          {({
            rows: sortedRows,
            headers: hdrs,
            getHeaderProps,
            getTableProps,
          }) => (
            <TableContainer>
              <Table
                {...getTableProps()}
                aria-label={intl.formatMessage({
                  id: "label.testCatalog.section.reagents",
                })}
              >
                <TableHead>
                  <TableRow>
                    {hdrs.map((header) => {
                      const { key, ...headerProps } = getHeaderProps({
                        header,
                      });
                      return (
                        <TableHeader key={key} {...headerProps}>
                          {header.header}
                        </TableHeader>
                      );
                    })}
                  </TableRow>
                </TableHead>
                <TableBody>
                  {sortedRows.map((row) => {
                    const link = byId[row.id];
                    const e = edits[row.id] || {};
                    if (!link) {
                      return null;
                    }
                    return (
                      <TableRow
                        key={row.id}
                        data-testid={`reagent-row-${link.id}`}
                      >
                        <TableCell>{link.reagentName}</TableCell>
                        <TableCell>
                          <Select
                            id={`usage-${link.id}`}
                            labelText=""
                            size="sm"
                            value={e.usageType || "PRIMARY"}
                            onChange={(ev) =>
                              setEdit(link.id, "usageType", ev.target.value)
                            }
                          >
                            <SelectItem
                              value="PRIMARY"
                              text={intl.formatMessage({
                                id: "label.testCatalog.reagents.usage.PRIMARY",
                              })}
                            />
                            <SelectItem
                              value="SECONDARY"
                              text={intl.formatMessage({
                                id: "label.testCatalog.reagents.usage.SECONDARY",
                              })}
                            />
                          </Select>
                        </TableCell>
                        <TableCell>
                          <div style={{ display: "flex", gap: "0.5rem" }}>
                            <NumberInput
                              id={`qty-${link.id}`}
                              label=""
                              hideLabel
                              size="sm"
                              min={0}
                              step={0.000001}
                              allowEmpty
                              value={e.quantityPerTest ?? ""}
                              onChange={(ev, data) =>
                                setEdit(
                                  link.id,
                                  "quantityPerTest",
                                  data?.value ?? ev.target.value,
                                )
                              }
                            />
                            <ComboBox
                              id={`unit-${link.id}`}
                              titleText=""
                              size="sm"
                              allowCustomValue
                              placeholder={intl.formatMessage({
                                id: "label.testCatalog.reagents.unitPlaceholder",
                              })}
                              items={UNIT_OPTIONS}
                              selectedItem={e.quantityUnit || null}
                              invalid={unitTooLong(e.quantityUnit)}
                              invalidText={intl.formatMessage({
                                id: "label.testCatalog.reagents.unitTooLong",
                              })}
                              onChange={({ selectedItem }) => {
                                if (
                                  (selectedItem || "") !==
                                  (e.quantityUnit || "")
                                ) {
                                  setEdit(
                                    link.id,
                                    "quantityUnit",
                                    selectedItem || "",
                                  );
                                }
                              }}
                              onInputChange={(text) => {
                                if ((text || "") !== (e.quantityUnit || "")) {
                                  setEdit(link.id, "quantityUnit", text || "");
                                }
                              }}
                            />
                          </div>
                        </TableCell>
                        <TableCell>
                          <Tag type={stockTagType(link)}>
                            {link.currentStock != null ? link.currentStock : 0}
                          </Tag>
                        </TableCell>
                        <TableCell>
                          {link.microbiologyMedium && (
                            <Button
                              kind="ghost"
                              size="sm"
                              onClick={() => setCultureTarget(link)}
                            >
                              {intl.formatMessage({
                                id: "microbiology.culture.mediaDefaults",
                              })}
                            </Button>
                          )}
                          <Button
                            kind="ghost"
                            size="sm"
                            hasIconOnly
                            renderIcon={TrashCan}
                            iconDescription={intl.formatMessage({
                              id: "label.testCatalog.reagents.unlink.action",
                            })}
                            onClick={() => setUnlinkTarget(link)}
                            data-testid={`unlink-${link.id}`}
                          />
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </TableContainer>
          )}
        </DataTable>
      )}

      {dirtyRowIds.length > 0 && (
        <InlineNotification
          kind="warning"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "label.testCatalog.reagents.unsaved",
          })}
        />
      )}

      <div style={{ display: "flex", gap: "0.5rem" }}>
        <Button
          kind="primary"
          data-testid="reagents-save"
          disabled={saving || dirtyRowIds.length === 0}
          onClick={handleSave}
        >
          <FormattedMessage id="label.button.save" />
        </Button>
        <Button
          kind="ghost"
          data-testid="reagents-cancel"
          disabled={saving || dirtyRowIds.length === 0}
          onClick={handleCancel}
        >
          <FormattedMessage id="label.button.cancel" />
        </Button>
      </div>

      <LinkReagentModal
        open={linkModalOpen}
        onClose={() => setLinkModalOpen(false)}
        testId={testId}
        linkedReagentIds={reagents.map((r) => r.reagentId)}
        onLinked={() => load(true)}
      />

      <Modal
        open={!!unlinkTarget}
        danger
        modalHeading={intl.formatMessage({
          id: "label.testCatalog.reagents.unlink.title",
        })}
        primaryButtonText={intl.formatMessage({
          id: "label.testCatalog.reagents.unlink.confirm",
        })}
        secondaryButtonText={intl.formatMessage({ id: "button.cancel" })}
        onRequestClose={() => setUnlinkTarget(null)}
        onRequestSubmit={confirmUnlink}
      >
        {unlinkTarget &&
          intl.formatMessage(
            { id: "label.testCatalog.reagents.unlink.body" },
            { name: unlinkTarget.reagentName },
          )}
      </Modal>
    </Stack>
  );
};

export default ReagentsSection;
