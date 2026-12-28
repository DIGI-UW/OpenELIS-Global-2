import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Stack,
  Button,
  Toggle,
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
import { Add, Edit } from "@carbon/icons-react";
import { useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import PatientMessagesSetting from "./PatientMessagesSetting";
import AlertRuleModal, { messagesThePatient } from "./AlertRuleModal";
import StaleSaveNotice, {
  isStaleConflict,
} from "../../../common/StaleSaveNotice";

/**
 * OGC-949 / OGC-994 (epic OGC-763) — Alerts section: per-test alert rules.
 *
 * Lists the rules (GET /rest/test-catalog/{testId}/alerts) with trigger,
 * channels, acknowledgment flag and an inline enable/disable toggle; add/edit
 * via {@link AlertRuleModal} (OGC-995/996/997). OGC-1506 FR-E9: rules are
 * turned off, never deleted; a rule that is off stays hidden until
 * "Show inactive rules" is on.
 */
const AlertsSection = ({ testId }) => {
  const intl = useIntl();

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [rules, setRules] = useState([]);
  // Resolved so the list can name what a rule watches rather than print ids.
  const [components, setComponents] = useState([]);
  const [sampleTypes, setSampleTypes] = useState([]);
  const [sampleTypesLoaded, setSampleTypesLoaded] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState(null);
  const [showInactive, setShowInactive] = useState(false);
  const [notification, setNotification] = useState(null);
  const notificationRef = useRef(null);

  useEffect(() => {
    if (notification) {
      notificationRef.current?.scrollIntoView({ block: "center" });
    }
  }, [notification]);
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
      (data) => {
        setSampleTypes(Array.isArray(data) ? data : []);
        setSampleTypesLoaded(Array.isArray(data));
      },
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
      if (specimen) {
        parts.push(specimen.value);
      } else if (sampleTypesLoaded) {
        parts.push(
          intl.formatMessage({
            id: "label.testCatalog.alerts.scope.sampleTypeGone",
          }),
        );
      } else {
        parts.push(r.sampleTypeId);
      }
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
    if (
      messagesThePatient({ ...rule, enabled: checked }) &&
      !(rule.patientInstruction && rule.patientInstruction.trim())
    ) {
      setNotification({
        kind: "error",
        text: intl.formatMessage(
          { id: "label.testCatalog.alerts.instructionNeededToTurnOn" },
          { name: rule.name },
        ),
      });
      return;
    }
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
        patientInstruction: rule.patientInstruction ?? null,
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
          setNotification(
            checked
              ? null
              : {
                  kind: "success",
                  text: intl.formatMessage(
                    { id: "label.testCatalog.alerts.turnedOff" },
                    { name: rule.name },
                  ),
                },
          );
        } else if (isStaleConflict(status, body)) {
          setStale(true);
        } else {
          setNotification({
            kind: "error",
            text: intl.formatMessage({
              id:
                status === 400
                  ? "label.testCatalog.alerts.saveRefused"
                  : "label.testCatalog.alerts.saveError",
            }),
          });
          load();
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

  const shownRules = showInactive ? rules : rules.filter((r) => r.enabled);

  const rows = shownRules.map((r) => ({
    id: r.id,
    name: r.name,
    trigger: r.triggerType,
    channels: channelsText(r),
    ack: r.acknowledgmentRequired ? "1" : "0",
    enabled: r.enabled ? "1" : "0",
    actions: "",
  }));

  const withPatientMessages = (body) => (
    <Stack gap={6}>
      <PatientMessagesSetting key={testId} testId={testId} />
      {body}
    </Stack>
  );

  if (loading) {
    return withPatientMessages(
      <DataTableSkeleton
        columnCount={headers.length}
        rowCount={3}
        showHeader={false}
        showToolbar={false}
        data-testid="alerts-skeleton"
      />,
    );
  }

  if (error) {
    return withPatientMessages(
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title={intl.formatMessage({ id: "error.title" })}
        subtitle={intl.formatMessage({
          id: "label.testCatalog.alerts.loadError",
        })}
      />,
    );
  }

  return withPatientMessages(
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
      <div ref={notificationRef}>
        {notification && (
          <InlineNotification
            kind={notification.kind}
            lowContrast
            title={notification.text}
            onCloseButtonClick={() => setNotification(null)}
          />
        )}
      </div>

      <div
        style={{
          display: "flex",
          justifyContent: "flex-end",
          alignItems: "center",
          gap: "1rem",
        }}
      >
        <Toggle
          id="alerts-show-inactive"
          size="sm"
          labelText={intl.formatMessage({
            id: "label.testCatalog.alerts.showInactive",
          })}
          hideLabel
          labelA={intl.formatMessage({
            id: "label.testCatalog.alerts.showInactive",
          })}
          labelB={intl.formatMessage({
            id: "label.testCatalog.alerts.showInactive",
          })}
          toggled={showInactive}
          onToggle={setShowInactive}
        />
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

      {shownRules.length === 0 ? (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id:
              rules.length === 0
                ? "label.testCatalog.alerts.empty"
                : "label.testCatalog.alerts.allInactive",
          })}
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
                          <div
                            style={{
                              display: "flex",
                              alignItems: "center",
                              whiteSpace: "nowrap",
                            }}
                          >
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
                              onClick={() => toggleEnabled(rule, !rule.enabled)}
                              data-testid={`${
                                rule.enabled ? "turn-off" : "turn-on"
                              }-alert-${row.id}`}
                            >
                              {intl.formatMessage({
                                id: rule.enabled
                                  ? "label.testCatalog.alerts.turnOff"
                                  : "label.testCatalog.alerts.turnOn",
                              })}
                            </Button>
                          </div>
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
    </Stack>,
  );
};

export default AlertsSection;
