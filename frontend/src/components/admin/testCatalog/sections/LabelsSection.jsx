import React, { useCallback, useEffect, useState } from "react";
import {
  Stack,
  Dropdown,
  Toggle,
  Checkbox,
  NumberInput,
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
  Button,
  InlineNotification,
} from "@carbon/react";
import { TrashCan } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServer,
} from "../../../utils/Utils";
import OrderEntryPreview from "../../testManagement/labelsTab/OrderEntryPreview";

/**
 * OGC-949 M14 / OGC-988 + OGC-989 (epic OGC-761) — Labels section.
 *
 * Per-test label presets (OGC-988): a table of the fixed system presets linked
 * to this test, with default/max quantity and an allow-override flag, plus the
 * global "allow override at order entry" toggle (OGC-989). Backed by the OGC-285
 * label-config API ({@code GET/PUT /rest/api/tests/{id}/labelConfig}) which
 * full-replaces the config, and the system presets from
 * {@code GET /api/labelPresets}.
 */
const LabelsSection = ({ testId }) => {
  const intl = useIntl();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [allowOverride, setAllowOverride] = useState(true);
  const [links, setLinks] = useState([]);
  const [presets, setPresets] = useState([]);
  const [removeTarget, setRemoveTarget] = useState(null);
  const [notification, setNotification] = useState(null);
  const [saving, setSaving] = useState(false);
  // What the server holds, so the section can tell whether anything is pending and
  // put it back on Cancel.
  const [baseline, setBaseline] = useState({ links: [], allowOverride: true });

  const load = useCallback(() => {
    if (!testId) {
      return;
    }
    setLoading(true);
    setError(false);
    getFromOpenElisServer(`/rest/api/tests/${testId}/labelConfig`, (res) => {
      setLoading(false);
      if (!res) {
        setError(true);
        return;
      }
      setAllowOverride(res.allowOrderEntryOverride !== false);
      setLinks(res.links || []);
      setBaseline({
        links: res.links || [],
        allowOverride: res.allowOrderEntryOverride !== false,
      });
    });
    // Every active per-sample preset feeds the "Add Label Type" picker — both
    // system and custom presets (FR-66). Only order-only presets (printsPerSample
    // === false) are excluded, since they never print per specimen.
    getFromOpenElisServer("/api/labelPresets?status=ACTIVE", (res) => {
      setPresets(
        (Array.isArray(res) ? res : []).filter(
          (p) => p.printsPerSample !== false,
        ),
      );
    });
  }, [testId]);

  useEffect(() => {
    load();
  }, [load]);

  // Full-replace PUT of the whole config (toggle + links). A failed save keeps the
  // edits on screen so the admin can retry or Cancel back to the baseline.
  const configOf = (nextLinks, nextAllowOverride) => ({
    allowOrderEntryOverride: nextAllowOverride,
    links: (nextLinks || []).map((l) => ({
      presetId: l.presetId,
      defaultQty: l.defaultQty,
      maxQty: l.maxQty,
      allowOverride: l.allowOverride,
    })),
  });

  const dirty =
    JSON.stringify(configOf(links, allowOverride)) !==
    JSON.stringify(configOf(baseline.links, baseline.allowOverride));

  /** Every row must keep max >= default, checked once for the whole set on Save. */
  const invalidRow = links.find((l) => Number(l.maxQty) < Number(l.defaultQty));

  const handleSave = () => {
    if (!dirty || saving) {
      return;
    }
    if (invalidRow) {
      setNotification({
        kind: "error",
        text: intl.formatMessage({
          id: "label.testCatalog.labels.maxLtDefault",
        }),
      });
      return;
    }
    setSaving(true);
    setNotification(null);
    persist(links, allowOverride);
  };

  const handleCancel = () => {
    setLinks(baseline.links);
    setAllowOverride(baseline.allowOverride);
    setNotification(null);
  };

  const persist = (nextLinks, nextAllowOverride) => {
    const payload = {
      allowOrderEntryOverride: nextAllowOverride,
      links: nextLinks.map((l) => ({
        presetId: l.presetId,
        defaultQty: l.defaultQty,
        maxQty: l.maxQty,
        allowOverride: l.allowOverride,
      })),
    };
    putToOpenElisServer(
      `/rest/api/tests/${testId}/labelConfig`,
      JSON.stringify(payload),
      (status) => {
        setSaving(false);
        if (status >= 200 && status < 300) {
          setBaseline({
            links: nextLinks,
            allowOverride: nextAllowOverride,
          });
          setNotification({
            kind: "success",
            text: intl.formatMessage({ id: "label.testCatalog.labels.saved" }),
          });
        } else {
          setNotification({
            kind: "error",
            text: intl.formatMessage({
              id: "label.testCatalog.labels.saveError",
            }),
          });
        }
      },
    );
  };

  const linkedPresetIds = new Set(links.map((l) => l.presetId));
  const available = presets.filter((p) => !linkedPresetIds.has(p.id));

  const addPreset = (preset) => {
    if (!preset) {
      return;
    }
    const next = [
      ...links,
      {
        presetId: preset.id,
        presetName: preset.name,
        defaultQty: 1,
        maxQty: 1,
        allowOverride: true,
      },
    ];
    setLinks(next);
  };

  const setLinkField = (presetId, field, value) => {
    setLinks((prev) =>
      prev.map((l) => (l.presetId === presetId ? { ...l, [field]: value } : l)),
    );
  };

  const confirmRemove = () => {
    const target = removeTarget;
    setRemoveTarget(null);
    if (!target) {
      return;
    }
    setLinks(links.filter((l) => l.presetId !== target.presetId));
  };

  const toggleOverride = (checked) => {
    setAllowOverride(checked);
  };

  const headers = [
    {
      key: "presetName",
      header: intl.formatMessage({ id: "label.testCatalog.labels.col.preset" }),
    },
    {
      key: "defaultQty",
      header: intl.formatMessage({
        id: "label.testCatalog.labels.col.defaultQty",
      }),
    },
    {
      key: "maxQty",
      header: intl.formatMessage({ id: "label.testCatalog.labels.col.maxQty" }),
    },
    {
      key: "allowOverride",
      header: intl.formatMessage({
        id: "label.testCatalog.labels.col.allowOverride",
      }),
    },
    {
      key: "actions",
      header: intl.formatMessage({
        id: "label.testCatalog.labels.col.actions",
      }),
    },
  ];

  const rows = links.map((l) => ({
    id: String(l.presetId),
    presetName: l.presetName,
    defaultQty: l.defaultQty,
    maxQty: l.maxQty,
    allowOverride: l.allowOverride ? "1" : "0",
    actions: "",
  }));

  if (loading) {
    return (
      <DataTableSkeleton
        columnCount={headers.length}
        rowCount={3}
        showHeader={false}
        showToolbar={false}
        data-testid="labels-skeleton"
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
          id: "label.testCatalog.labels.loadError",
        })}
      />
    );
  }

  const byPresetId = {};
  links.forEach((l) => {
    byPresetId[l.presetId] = l;
  });

  return (
    <Stack gap={6} data-testid="labels-section">
      {notification && (
        <InlineNotification
          kind={notification.kind}
          lowContrast
          title={notification.text}
          onCloseButtonClick={() => setNotification(null)}
        />
      )}

      <div style={{ maxWidth: "20rem" }}>
        <Dropdown
          id="add-label-preset"
          titleText={intl.formatMessage({
            id: "label.testCatalog.labels.addLabelType",
          })}
          label={intl.formatMessage({
            id: "label.testCatalog.labels.addLabelType.placeholder",
          })}
          items={available}
          itemToString={(item) => (item ? item.name : "")}
          selectedItem={null}
          disabled={available.length === 0}
          onChange={({ selectedItem }) => addPreset(selectedItem)}
        />
      </div>

      {links.length === 0 ? (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({ id: "label.testCatalog.labels.empty" })}
        />
      ) : (
        <DataTable rows={rows} headers={headers}>
          {({ rows: dtRows, headers: hdrs, getHeaderProps, getTableProps }) => (
            <TableContainer>
              <Table
                {...getTableProps()}
                aria-label={intl.formatMessage({
                  id: "label.testCatalog.section.labels",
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
                  {dtRows.map((row) => {
                    const link = byPresetId[row.id];
                    if (!link) {
                      return null;
                    }
                    return (
                      <TableRow
                        key={row.id}
                        data-testid={`label-row-${row.id}`}
                      >
                        <TableCell>
                          <Tag type="teal">{link.presetName}</Tag>
                        </TableCell>
                        <TableCell>
                          <NumberInput
                            id={`default-${row.id}`}
                            label=""
                            hideLabel
                            size="sm"
                            min={0}
                            max={999}
                            value={link.defaultQty}
                            onChange={(ev, data) =>
                              setLinkField(
                                link.presetId,
                                "defaultQty",
                                Number((data?.value ?? ev.target.value) || 0),
                              )
                            }
                          />
                        </TableCell>
                        <TableCell>
                          <NumberInput
                            id={`max-${row.id}`}
                            label=""
                            hideLabel
                            size="sm"
                            min={0}
                            max={999}
                            value={link.maxQty}
                            onChange={(ev, data) =>
                              setLinkField(
                                link.presetId,
                                "maxQty",
                                Number((data?.value ?? ev.target.value) || 0),
                              )
                            }
                          />
                        </TableCell>
                        <TableCell>
                          <Checkbox
                            id={`override-${row.id}`}
                            labelText=""
                            checked={!!link.allowOverride}
                            onChange={(_e, { checked }) =>
                              setLinkField(
                                link.presetId,
                                "allowOverride",
                                checked,
                              )
                            }
                          />
                        </TableCell>
                        <TableCell>
                          <Button
                            kind="ghost"
                            size="sm"
                            hasIconOnly
                            renderIcon={TrashCan}
                            iconDescription={intl.formatMessage({
                              id: "label.testCatalog.labels.remove.action",
                            })}
                            onClick={() => setRemoveTarget(link)}
                            data-testid={`remove-label-${row.id}`}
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

      <h5 style={{ marginTop: "1rem" }}>
        <FormattedMessage id="label.testCatalog.labels.generationSettings" />
      </h5>
      <Toggle
        id="allow-order-entry-override"
        labelText={intl.formatMessage({
          id: "label.testCatalog.labels.allowOverride.label",
        })}
        labelA={intl.formatMessage({ id: "label.no" })}
        labelB={intl.formatMessage({ id: "label.yes" })}
        toggled={allowOverride}
        onToggle={toggleOverride}
      />

      {/* FR-67: show how Order Entry will pre-populate labels for this test. */}
      <OrderEntryPreview links={links} masterOverride={allowOverride} />

      {dirty && (
        <InlineNotification
          kind="warning"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "label.testCatalog.labels.unsaved",
          })}
        />
      )}

      <div style={{ display: "flex", gap: "0.5rem" }}>
        <Button
          kind="primary"
          data-testid="labels-save"
          disabled={saving || !dirty}
          onClick={handleSave}
        >
          <FormattedMessage id="label.button.save" />
        </Button>

        <Button
          kind="ghost"
          data-testid="labels-cancel"
          disabled={saving || !dirty}
          onClick={handleCancel}
        >
          <FormattedMessage id="label.button.cancel" />
        </Button>
      </div>

      <Modal
        open={!!removeTarget}
        danger
        modalHeading={intl.formatMessage({
          id: "label.testCatalog.labels.remove.title",
        })}
        primaryButtonText={intl.formatMessage({
          id: "label.testCatalog.labels.remove.confirm",
        })}
        secondaryButtonText={intl.formatMessage({ id: "button.cancel" })}
        onRequestClose={() => setRemoveTarget(null)}
        onRequestSubmit={confirmRemove}
      >
        {removeTarget &&
          intl.formatMessage(
            { id: "label.testCatalog.labels.remove.body" },
            { name: removeTarget.presetName },
          )}
      </Modal>
    </Stack>
  );
};

export default LabelsSection;
