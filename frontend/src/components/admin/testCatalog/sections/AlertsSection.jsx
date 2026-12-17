import React, { useCallback, useEffect, useState } from "react";
import {
  Stack,
  Button,
  Toggle,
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
import { Add, Edit, TrashCan } from "@carbon/icons-react";
import { useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
  deleteFromOpenElisServer,
} from "../../../utils/Utils";
import AlertRuleModal from "./AlertRuleModal";
import StaleSaveNotice, {
  isStaleConflict,
} from "../../../common/StaleSaveNotice";

/**
 * OGC-949 / OGC-994 (epic OGC-763) — Alerts section: per-test alert rules.
 *
 * Lists the rules (GET /rest/test-catalog/{testId}/alerts) with trigger,
 * channels, acknowledgment flag and an inline enable/disable toggle; add/edit
 * via {@link AlertRuleModal} (OGC-995/996/997); delete with confirmation.
 */
const AlertsSection = ({ testId }) => {
  const intl = useIntl();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [rules, setRules] = useState([]);
  // Resolved so the list can name what a rule watches rather than print ids.
  const [components, setComponents] = useState([]);
  const [sampleTypes, setSampleTypes] = useState([]);
  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState(null);
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [notification, setNotification] = useState(null);
  const [stale, setStale] = useState(false);

  const load = useCallback(() => {
    if (!testId) {
      return;
    }
    setLoading(true);
    setError(false);
    getFromOpenElisServer(
      `/rest/test-catalog/${testId}/alerts/components`,
      (data) => setComponents(Array.isArray(data) ? data : []),
    );
    getFromOpenElisServer(
      `/rest/test-catalog/${testId}/alerts/sample-types`,
      (data) => setSampleTypes(Array.isArray(data) ? data : []),
    );
    getFromOpenElisServer(`/rest/test-catalog/${testId}/alerts`, (res) => {
      setLoading(false);
      if (!res) {
        setError(true);
        return;
      }
      setRules(res);
    });
  }, [testId]);

  useEffect(() => {
    load();
  }, [load]);

  const byId = {};
  rules.forEach((r) => {
    byId[r.id] = r;
  });

  /**
   * What the rule watches. A rule that names neither reads as the test-wide
   * rule it is, which is what every rule authored before components meant.
   */
  const scopeText = (r) => {
    const parts = [];
    if (r.sampleTypeId) {
      const specimen = sampleTypes.find((t) => t.id === r.sampleTypeId);
      parts.push(specimen ? specimen.value : r.sampleTypeId);
    }
    if (r.componentId) {
      const component = components.find((c) => c.id === r.componentId);
      parts.push(component ? component.value : r.componentId);
    }
    return parts.length
      ? parts.join(" · ")
      : intl.formatMessage({ id: "label.testCatalog.alerts.scope.wholeTest" });
  };

  const channelsText = (r) => {
    const ch = [];
    if (r.notifySms) {
      ch.push(
        intl.formatMessage({ id: "label.testCatalog.alerts.channel.sms" }),
      );
    }
    if (r.notifyEmail) {
      ch.push(
        intl.formatMessage({ id: "label.testCatalog.alerts.channel.email" }),
      );
    }
    return ch.length ? ch.join(", ") : "—";
  };

  const toggleEnabled = (rule, checked) => {
    putToOpenElisServerFullResponse(
      `/rest/test-catalog/${testId}/alerts/${rule.id}`,
      // explicit whitelist — rule comes from GET and carries server-managed
      // fields; only the editable contract fields ride the PUT
      JSON.stringify({
        name: rule.name,
        componentId: rule.componentId,
        sampleTypeId: rule.sampleTypeId,
        triggerType: rule.triggerType,
        triggerValue: rule.triggerValue,
        notifySms: rule.notifySms,
        notifyEmail: rule.notifyEmail,
        notifyOrderingPhysician: rule.notifyOrderingPhysician,
        notifyPatient: rule.notifyPatient,
        notifyReferringFacility: rule.notifyReferringFacility,
        notifyCustomPhone: rule.notifyCustomPhone,
        notifyCustomEmail: rule.notifyCustomEmail,
        notifyRoleId: rule.notifyRoleId,
        acknowledgmentRequired: rule.acknowledgmentRequired,
        enabled: checked,
        version: rule.version,
      }),
      async (response) => {
        const status = response ? response.status : 0;
        const body = response ? await response.json().catch(() => null) : null;
        if (status >= 200 && status < 300) {
          setRules((prev) =>
            prev.map((r) =>
              r.id === rule.id
                ? { ...r, ...(body || {}), enabled: checked }
                : r,
            ),
          );
        } else if (isStaleConflict(status, body)) {
          setStale(true);
        } else {
          setNotification({
            kind: "error",
            text: intl.formatMessage({
              id: "label.testCatalog.alerts.saveError",
            }),
          });
          load();
        }
      },
    );
  };

  const confirmDelete = () => {
    const target = deleteTarget;
    setDeleteTarget(null);
    if (!target) {
      return;
    }
    const version = target.version
      ? `?version=${encodeURIComponent(target.version)}`
      : "";
    deleteFromOpenElisServer(
      `/rest/test-catalog/${testId}/alerts/${target.id}${version}`,
      (status) => {
        if (status === 409) {
          setStale(true);
        } else if (status >= 200 && status < 300) {
          setNotification({
            kind: "success",
            text: intl.formatMessage({
              id: "label.testCatalog.alerts.deleted",
            }),
          });
          load();
        } else {
          setNotification({
            kind: "error",
            text: intl.formatMessage({
              id: "label.testCatalog.alerts.deleteError",
            }),
          });
        }
      },
    );
  };

  const headers = [
    {
      key: "name",
      header: intl.formatMessage({ id: "label.testCatalog.alerts.col.name" }),
    },
    {
      key: "trigger",
      header: intl.formatMessage({
        id: "label.testCatalog.alerts.col.trigger",
      }),
    },
    {
      key: "scope",
      header: intl.formatMessage({ id: "label.testCatalog.alerts.col.scope" }),
    },
    {
      key: "channels",
      header: intl.formatMessage({
        id: "label.testCatalog.alerts.col.channels",
      }),
    },
    {
      key: "ack",
      header: intl.formatMessage({ id: "label.testCatalog.alerts.col.ack" }),
    },
    {
      key: "enabled",
      header: intl.formatMessage({
        id: "label.testCatalog.alerts.col.enabled",
      }),
    },
    {
      key: "actions",
      header: intl.formatMessage({
        id: "label.testCatalog.alerts.col.actions",
      }),
    },
  ];

  const rows = rules.map((r) => ({
    id: r.id,
    name: r.name,
    trigger: r.triggerType,
    channels: channelsText(r),
    ack: r.acknowledgmentRequired ? "1" : "0",
    enabled: r.enabled ? "1" : "0",
    actions: "",
  }));

  if (loading) {
    return (
      <DataTableSkeleton
        columnCount={headers.length}
        rowCount={3}
        showHeader={false}
        showToolbar={false}
        data-testid="alerts-skeleton"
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
          id: "label.testCatalog.alerts.loadError",
        })}
      />
    );
  }

  return (
    <Stack gap={6} data-testid="alerts-section">
      {stale && (
        <StaleSaveNotice
          testId="alerts-stale-save"
          onRefresh={() => {
            setStale(false);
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
          onClick={() => {
            setEditing(null);
            setModalOpen(true);
          }}
          data-testid="add-rule-button"
        >
          {intl.formatMessage({ id: "label.testCatalog.alerts.addRule" })}
        </Button>
      </div>

      {rules.length === 0 ? (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({ id: "label.testCatalog.alerts.empty" })}
        />
      ) : (
        <DataTable rows={rows} headers={headers} isSortable>
          {({ rows: dtRows, headers: hdrs, getHeaderProps, getTableProps }) => (
            <TableContainer>
              <Table
                {...getTableProps()}
                aria-label={intl.formatMessage({
                  id: "label.testCatalog.section.alerts",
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
                    const rule = byId[row.id];
                    if (!rule) {
                      return null;
                    }
                    return (
                      <TableRow
                        key={row.id}
                        data-testid={`alert-row-${row.id}`}
                      >
                        <TableCell>{rule.name}</TableCell>
                        <TableCell>
                          <Tag type="purple">
                            {intl.formatMessage({
                              id: `label.testCatalog.alerts.trigger.${rule.triggerType}`,
                            }) +
                              (rule.triggerType === "SPECIFIC_VALUE" &&
                              rule.triggerValue
                                ? `: ${rule.triggerValue}`
                                : "")}
                          </Tag>
                        </TableCell>
                        <TableCell>{scopeText(rule)}</TableCell>
                        <TableCell>{channelsText(rule)}</TableCell>
                        <TableCell>
                          {rule.acknowledgmentRequired ? (
                            <Tag type="teal">
                              {intl.formatMessage({ id: "label.yes" })}
                            </Tag>
                          ) : (
                            <Tag type="gray">
                              {intl.formatMessage({ id: "label.no" })}
                            </Tag>
                          )}
                        </TableCell>
                        <TableCell>
                          <Toggle
                            id={`enabled-${row.id}`}
                            size="sm"
                            hideLabel
                            aria-label={intl.formatMessage({
                              id: "label.testCatalog.alerts.col.enabled",
                            })}
                            labelA=""
                            labelB=""
                            toggled={!!rule.enabled}
                            onToggle={(checked) => toggleEnabled(rule, checked)}
                          />
                        </TableCell>
                        <TableCell>
                          <Button
                            kind="ghost"
                            size="sm"
                            hasIconOnly
                            renderIcon={Edit}
                            iconDescription={intl.formatMessage({
                              id: "label.testCatalog.alerts.edit.action",
                            })}
                            onClick={() => {
                              setEditing(rule);
                              setModalOpen(true);
                            }}
                            data-testid={`edit-alert-${row.id}`}
                          />
                          <Button
                            kind="ghost"
                            size="sm"
                            hasIconOnly
                            renderIcon={TrashCan}
                            iconDescription={intl.formatMessage({
                              id: "label.testCatalog.alerts.delete.action",
                            })}
                            onClick={() => setDeleteTarget(rule)}
                            data-testid={`delete-alert-${row.id}`}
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

      <AlertRuleModal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        testId={testId}
        rule={editing}
        onSaved={() => {
          setNotification({
            kind: "success",
            text: intl.formatMessage({ id: "label.testCatalog.alerts.saved" }),
          });
          load();
        }}
      />

      <Modal
        open={!!deleteTarget}
        danger
        modalHeading={intl.formatMessage({
          id: "label.testCatalog.alerts.delete.title",
        })}
        primaryButtonText={intl.formatMessage({
          id: "label.testCatalog.alerts.delete.confirm",
        })}
        secondaryButtonText={intl.formatMessage({ id: "button.cancel" })}
        onRequestClose={() => setDeleteTarget(null)}
        onRequestSubmit={confirmDelete}
      >
        {deleteTarget &&
          intl.formatMessage(
            { id: "label.testCatalog.alerts.delete.body" },
            { name: deleteTarget.name },
          )}
      </Modal>
    </Stack>
  );
};

export default AlertsSection;
