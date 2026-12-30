import React, { useContext, useEffect, useState } from "react";
import {
  Stack,
  ComboBox,
  TextInput,
  Button,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  Loading,
  InlineNotification,
  Modal,
} from "@carbon/react";
import { Add, TrashCan, View, ArrowUp, ArrowDown } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import { NotificationContext } from "../../../layout/Layout";

/**
 * OGC-949 M9 / OGC-980..982 — Panels section.
 *
 * Manages which panels a test belongs to (add via typeahead, remove) and this
 * test's position within each (numeric). Persists via PUT
 * /rest/test-catalog/tests/{id}/panels. New panels are created in Master Lists →
 * Panel Management (they need sample-type + ordering-module scaffolding to be
 * orderable), so "Create new panel" points there rather than creating inline.
 */
const toInt = (v) => {
  if (v === "" || v === null || v === undefined) {
    return null;
  }
  const n = parseInt(v, 10);
  return Number.isNaN(n) ? null : n;
};

const PanelsSection = ({ testId, testDomain }) => {
  const intl = useIntl();
  const { addNotification, setNotificationVisible } =
    useContext(NotificationContext);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [saving, setSaving] = useState(false);
  const [memberships, setMemberships] = useState([]);
  const [storedPositions, setStoredPositions] = useState({});
  const [panels, setPanels] = useState([]);
  const [newPanelName, setNewPanelName] = useState("");
  const [creating, setCreating] = useState(false);
  const [comboKey, setComboKey] = useState(0);
  // FR-79: removing a panel membership is confirmed, not immediate.
  const [panelToRemove, setPanelToRemove] = useState(null);
  // FR-42: show the panel's other tests for context when repositioning.
  const [contextPanelId, setContextPanelId] = useState(null);
  const [contextTests, setContextTests] = useState([]);

  const toggleContext = (panelId) => {
    if (contextPanelId === panelId) {
      setContextPanelId(null);
      setContextTests([]);
      return;
    }
    getFromOpenElisServer(
      `/rest/test-catalog/panels/${panelId}/test-order`,
      (res) => {
        setContextTests(res && Array.isArray(res.tests) ? res.tests : []);
        setContextPanelId(panelId);
      },
    );
  };

  /**
   * Shows the memberships as the server holds them, and remembers each stored
   * position for {@link positionHint} (OGC-1798).
   */
  const showStoredMemberships = (list) => {
    setMemberships(list);
    setStoredPositions(
      Object.fromEntries(list.map((m) => [m.panelId, toInt(m.position)])),
    );
  };

  /**
   * What a blank position field means on save: a row the server holds
   * unplaced, or a new one, is "Not placed"; a placed row cleared here keeps
   * its stored place. A field holding a number gets no hint, since Carbon also
   * copies the placeholder into the input's title (OGC-1798).
   */
  const positionHint = (m) => {
    if (toInt(m.position) != null) {
      return undefined;
    }
    const stored = storedPositions[m.panelId];
    return stored == null
      ? intl.formatMessage({ id: "label.testCatalog.panels.notPlaced" })
      : intl.formatMessage(
          { id: "label.testCatalog.panels.staysAt" },
          { position: stored },
        );
  };

  /**
   * Moves a placed row one step. An unplaced row has no number to step from,
   * so it waits for a typed position instead (OGC-1798).
   */
  const nudgePosition = (panelId, delta) =>
    setMemberships((prev) =>
      prev.map((m) => {
        const current = toInt(m.position);
        if (m.panelId !== panelId || current == null) {
          return m;
        }
        return { ...m, position: Math.max(1, current + delta) };
      }),
    );

  useEffect(() => {
    if (!testId) {
      return;
    }
    setLoading(true);
    setError(false);
    getFromOpenElisServer("/rest/test-catalog/panels", (panelsRes) => {
      getFromOpenElisServer(
        `/rest/test-catalog/tests/${testId}/panels`,
        (res) => {
          setLoading(false);
          if (!res || !panelsRes) {
            setError(true);
            return;
          }
          setPanels(panelsRes);
          showStoredMemberships(res.memberships || []);
        },
      );
    });
  }, [testId]);

  const addPanel = (panel) => {
    if (!panel || memberships.some((m) => m.panelId === panel.id)) {
      return;
    }
    setMemberships((prev) => [
      ...prev,
      { panelId: panel.id, panelName: panel.name, position: null },
    ]);
    setComboKey((k) => k + 1); // reset the typeahead after a pick
  };

  const setPosition = (panelId, value) =>
    setMemberships((prev) =>
      prev.map((m) => (m.panelId === panelId ? { ...m, position: value } : m)),
    );

  const removePanel = (panelId) =>
    setMemberships((prev) => prev.filter((m) => m.panelId !== panelId));

  // Persist the given membership list; on success adopt the SERVER's response
  // as the rendered state (never the optimistic local list), so the page
  // immediately shows exactly what was saved. On failure the staged edits are
  // kept for correction and an error is shown — no fake success.
  const persistMemberships = (list, successMessage, onDone) => {
    setSaving(true);
    const payload = {
      memberships: list.map((m) => ({
        panelId: m.panelId,
        position: toInt(m.position),
      })),
    };
    putToOpenElisServerFullResponse(
      `/rest/test-catalog/tests/${testId}/panels`,
      JSON.stringify(payload),
      (response) => {
        setSaving(false);
        setNotificationVisible(true);
        if (response && response.status === 200) {
          response.json().then((saved) => {
            showStoredMemberships(saved.memberships || []);
            addNotification({
              kind: "success",
              title: intl.formatMessage({
                id: "label.testCatalog.section.panels",
              }),
              message: successMessage,
            });
            if (onDone) {
              onDone(true);
            }
          });
        } else {
          const genericFailure = () =>
            addNotification({
              kind: "error",
              title: intl.formatMessage({ id: "error.title" }),
              message: intl.formatMessage({ id: "server.error.msg" }),
            });
          // OGC-1232 — the domain guard names the panel that refused this test
          const domainLabel = (value) =>
            intl.formatMessage({
              id: `label.domain.${value}`,
              defaultMessage: value,
            });
          if (response && response.status === 422) {
            response
              .json()
              .then((body) => {
                if (body && body.refusal === "panel.activeNeedsTest") {
                  getFromOpenElisServer(
                    `/rest/test-catalog/tests/${testId}/panels`,
                    (stored) => {
                      if (stored && Array.isArray(stored.memberships)) {
                        showStoredMemberships(stored.memberships);
                      }
                    },
                  );
                  addNotification({
                    kind: "error",
                    title: intl.formatMessage({ id: "error.title" }),
                    message: intl.formatMessage(
                      { id: "error.testCatalog.panels.activeNeedsTest" },
                      {
                        count: (body.refusedPanels || []).length,
                        panels: (body.refusedPanels || [])
                          .map((p) => p.panelName)
                          .join(", "),
                      },
                    ),
                  });
                  return;
                }
                const conflict = body && body.domainConflict;
                if (!conflict) {
                  genericFailure();
                  return;
                }
                addNotification({
                  kind: "error",
                  title: intl.formatMessage({ id: "error.title" }),
                  message: intl.formatMessage(
                    { id: "error.testCatalog.panels.domainConflict" },
                    {
                      panelName: conflict.panelName,
                      panelDomain: domainLabel(conflict.domain),
                      testDomain: domainLabel(
                        (conflict.tests && conflict.tests[0]?.domain) || "",
                      ),
                    },
                  ),
                });
              })
              .catch(genericFailure);
          } else {
            genericFailure();
          }
          if (onDone) {
            onDone(false);
          }
        }
      },
    );
  };

  // FR-43: name-only inline create — create-if-not-exists on the backend,
  // assign to this test and PERSIST in the same action (previously the
  // assignment was only staged and silently lost unless the separate Save was
  // also clicked). Further panel setup lives in Panel Management.
  const createPanel = () => {
    const name = newPanelName.trim();
    if (!name) {
      return;
    }
    // a name that matches a panel already in the picker just assigns it
    const known = panels.find(
      (p) => p.name && p.name.toLowerCase() === name.toLowerCase(),
    );
    if (known && memberships.some((m) => m.panelId === known.id)) {
      setNewPanelName("");
      return;
    }
    setCreating(true);
    const assignAndPersist = (panel, activateOnceMember) => {
      setPanels((prev) =>
        prev.some((p) => p.id === panel.id) ? prev : [...prev, panel],
      );
      const next = [
        ...memberships,
        { panelId: panel.id, panelName: panel.name, position: null },
      ];
      setMemberships(next);
      setComboKey((k) => k + 1);
      persistMemberships(
        next,
        intl.formatMessage(
          { id: "notification.testCatalog.panels.created" },
          { name: panel.name },
        ),
        (ok) => {
          if (!ok || !activateOnceMember) {
            setCreating(false);
            if (ok) {
              setNewPanelName("");
            }
            return;
          }
          setNewPanelName("");
          // The create is not done until the panel is switched on: leaving the
          // page earlier used to cancel this call and leave the panel inactive.
          putToOpenElisServerFullResponse(
            `/rest/test-catalog/panels/${panel.id}/basic-info`,
            JSON.stringify({ active: true }),
            (response) => {
              setCreating(false);
              if (!response || response.status !== 200) {
                addNotification({
                  kind: "error",
                  title: intl.formatMessage({ id: "error.title" }),
                  message: intl.formatMessage(
                    { id: "error.testCatalog.panels.activateFailed" },
                    { name: panel.name },
                  ),
                });
              }
            },
          );
        },
      );
    };
    if (known) {
      assignAndPersist(known);
      return;
    }
    postToOpenElisServerFullResponse(
      "/rest/test-catalog/panels",
      // OGC-1140: the new panel inherits this test's domain. It is created
      // inactive and switched on once this test is its first member, so a failed
      // membership write never leaves an active panel with no tests (OGC-1456).
      JSON.stringify({ name, domain: testDomain || "CLINICAL", active: false }),
      async (response) => {
        if (response && (response.status === 201 || response.status === 200)) {
          response.json().then((panel) => assignAndPersist(panel, true));
          return;
        }
        setCreating(false);
        let body = null;
        if (response && response.status === 422) {
          body = await response.json().catch(() => null);
        }
        setNotificationVisible(true);
        addNotification({
          kind: "error",
          title: intl.formatMessage({ id: "error.title" }),
          message: intl.formatMessage({
            id:
              body && body.refusal === "name.tooLong"
                ? "error.panel.nameTooLong"
                : "server.error.msg",
          }),
        });
      },
    );
  };

  const handleSave = () =>
    persistMemberships(
      memberships,
      intl.formatMessage({ id: "label.testCatalog.panels.saved" }),
      null,
    );

  if (loading) {
    return (
      <Loading
        description={intl.formatMessage({ id: "label.loading" })}
        withOverlay={false}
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
          id: "label.testCatalog.panels.loadError",
        })}
      />
    );
  }

  const addable = panels.filter(
    (p) => !memberships.some((m) => m.panelId === p.id),
  );

  return (
    <Stack gap={6} data-testid="panels-section">
      <p>
        <FormattedMessage id="label.testCatalog.panels.intro" />
      </p>

      <ComboBox
        key={comboKey}
        id="panels-add"
        data-cy="panel-typeahead"
        titleText={intl.formatMessage({
          id: "label.testCatalog.panels.addToPanel",
        })}
        placeholder={intl.formatMessage({
          id: "label.testCatalog.panels.addToPanel",
        })}
        items={addable}
        itemToString={(item) => (item ? item.name : "")}
        selectedItem={null}
        onChange={({ selectedItem }) => addPanel(selectedItem)}
      />

      {memberships.length === 0 ? (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({ id: "label.testCatalog.panels.empty" })}
        />
      ) : (
        <Table
          size="lg"
          aria-label={intl.formatMessage({
            id: "label.testCatalog.section.panels",
          })}
        >
          <TableHead>
            <TableRow>
              <TableHeader>
                <FormattedMessage id="label.testCatalog.panels.col.panel" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="label.testCatalog.panels.col.position" />
              </TableHeader>
              <TableHeader>
                <FormattedMessage id="label.testCatalog.panels.col.actions" />
              </TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {memberships.map((m) => (
              <TableRow
                key={m.panelId}
                data-testid={`panel-membership-${m.panelId}`}
              >
                <TableCell>{m.panelName}</TableCell>
                <TableCell>
                  <TextInput
                    id={`panel-position-${m.panelId}`}
                    type="number"
                    labelText={intl.formatMessage(
                      { id: "label.testCatalog.panels.positionIn" },
                      { panel: m.panelName },
                    )}
                    hideLabel
                    placeholder={positionHint(m)}
                    value={m.position == null ? "" : m.position}
                    onChange={(e) => setPosition(m.panelId, e.target.value)}
                  />
                </TableCell>
                <TableCell>
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    renderIcon={ArrowUp}
                    iconDescription={intl.formatMessage({
                      id: "label.testCatalog.panels.moveUp",
                    })}
                    disabled={toInt(m.position) == null}
                    onClick={() => nudgePosition(m.panelId, -1)}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    renderIcon={ArrowDown}
                    iconDescription={intl.formatMessage({
                      id: "label.testCatalog.panels.moveDown",
                    })}
                    disabled={toInt(m.position) == null}
                    onClick={() => nudgePosition(m.panelId, 1)}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    renderIcon={View}
                    iconDescription={intl.formatMessage({
                      id: "label.testCatalog.panels.viewOrder",
                    })}
                    onClick={() => toggleContext(m.panelId)}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    renderIcon={TrashCan}
                    iconDescription={intl.formatMessage({
                      id: "label.testCatalog.panels.remove",
                    })}
                    onClick={() => setPanelToRemove(m)}
                  />
                </TableCell>
              </TableRow>
            ))}
            {contextPanelId &&
              contextTests.length > 0 &&
              memberships.some((m) => m.panelId === contextPanelId) && (
                <TableRow>
                  <TableCell colSpan={3}>
                    <strong>
                      <FormattedMessage id="label.testCatalog.panels.orderContext" />
                    </strong>
                    <ol>
                      {contextTests.map((t) => (
                        <li
                          key={t.testId}
                          style={{
                            fontWeight: t.testId === testId ? "bold" : "normal",
                          }}
                        >
                          {t.testName || t.testId}
                          {t.testId === testId && " ←"}
                        </li>
                      ))}
                    </ol>
                  </TableCell>
                </TableRow>
              )}
          </TableBody>
        </Table>
      )}

      <Stack gap={3}>
        <div style={{ display: "flex", gap: "0.5rem", alignItems: "flex-end" }}>
          <TextInput
            id="new-panel-name"
            labelText={intl.formatMessage({
              id: "label.testCatalog.panels.createPanel",
            })}
            value={newPanelName}
            maxLength={20}
            onChange={(e) => setNewPanelName(e.target.value)}
          />
          <Button
            kind="tertiary"
            renderIcon={Add}
            disabled={creating || !newPanelName.trim()}
            onClick={createPanel}
            data-testid="create-panel-button"
          >
            <FormattedMessage id="label.testCatalog.panels.createPanel" />
          </Button>
        </div>
        <p style={{ color: "var(--cds-text-secondary, #525252)" }}>
          <FormattedMessage id="label.testCatalog.panels.createPanelHint" />
        </p>
      </Stack>

      <Button kind="primary" disabled={saving} onClick={handleSave}>
        <FormattedMessage id="label.button.save" />
      </Button>

      {/* FR-79: confirm before dropping a panel membership. */}
      <Modal
        open={panelToRemove !== null}
        danger
        modalHeading={intl.formatMessage({
          id: "label.testCatalog.panels.remove.confirm.heading",
        })}
        primaryButtonText={intl.formatMessage({
          id: "label.testCatalog.panels.remove",
        })}
        secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
        onRequestClose={() => setPanelToRemove(null)}
        onSecondarySubmit={() => setPanelToRemove(null)}
        onRequestSubmit={() => {
          if (panelToRemove) {
            removePanel(panelToRemove.panelId);
          }
          setPanelToRemove(null);
        }}
      >
        <p>
          <FormattedMessage
            id="label.testCatalog.panels.remove.confirm.body"
            values={{ panel: panelToRemove?.panelName || "" }}
          />
        </p>
      </Modal>
    </Stack>
  );
};

export default PanelsSection;
