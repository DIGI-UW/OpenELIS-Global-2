import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Button,
  InlineNotification,
  Loading,
  NumberInput,
  Stack,
  Table,
  TableHead,
  TableRow,
  TableHeader,
  TableBody,
  TableCell,
  Tag,
} from "@carbon/react";
import { ArrowUp, ArrowDown, Draggable } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServer,
} from "../../../utils/Utils";

/**
 * Display Order section (OGC-189): positions lab units in the system-wide
 * lab unit menus (the real sortOrder). Supports drag-and-drop (matching the
 * Test Catalog DisplayOrderSection pattern), accessible Up/Down move buttons,
 * and direct numeric position entry — the backend renumbers the whole sequence
 * densely.
 */
function DisplayOrderSection({ labUnitId }) {
  const intl = useIntl();
  const [labUnits, setLabUnits] = useState([]);
  const [position, setPosition] = useState(1);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState(null);
  const dragIndex = useRef(null);
  const moveButtons = useRef({});
  const pendingFocus = useRef(null);

  const load = useCallback(() => {
    setLoading(true);
    getFromOpenElisServer("/rest/lab-units-management", (response) => {
      const list =
        response && response.success && Array.isArray(response.data)
          ? response.data
          : [];
      setLabUnits(list);
      const index = list.findIndex(
        (item) => String(item.id) === String(labUnitId),
      );
      setPosition(index >= 0 ? index + 1 : 1);
      setLoading(false);
    });
  }, [labUnitId]);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => {
    const target = pendingFocus.current;
    if (saving || !target) {
      return;
    }
    pendingFocus.current = null;
    const same = moveButtons.current[`${target.id}:${target.direction}`];
    const other = moveButtons.current[`${target.id}:${-target.direction}`];
    const next = same && !same.disabled ? same : other;
    if (next && !next.disabled) {
      next.focus();
    }
  }, [saving, labUnits]);

  const persistPosition = useCallback(
    (targetLabUnitId, targetPosition) => {
      setSaving(true);
      setSaved(false);
      setError(null);
      putToOpenElisServer(
        `/rest/lab-units-management/${targetLabUnitId}/display-order`,
        JSON.stringify({ position: targetPosition }),
        (status) => {
          setSaving(false);
          if (status === 200) {
            // Keep the optimistic order on success so the table stays mounted
            // and keyboard focus is preserved across consecutive moves.
            setSaved(true);
          } else {
            setError(
              intl.formatMessage({
                id: "label.labUnit.displayOrder.saveError",
              }),
            );
            load();
          }
        },
      );
    },
    [load, intl],
  );

  const applyReorder = useCallback(
    (fromIndex, toIndex) => {
      if (
        saving ||
        fromIndex === null ||
        fromIndex === toIndex ||
        fromIndex < 0 ||
        toIndex < 0 ||
        fromIndex >= labUnits.length ||
        toIndex >= labUnits.length
      ) {
        return;
      }
      const next = [...labUnits];
      const [moved] = next.splice(fromIndex, 1);
      next.splice(toIndex, 0, moved);
      setLabUnits(next);

      const currentIdx = next.findIndex(
        (item) => String(item.id) === String(labUnitId),
      );
      if (currentIdx >= 0) {
        setPosition(currentIdx + 1);
      }

      persistPosition(moved.id, toIndex + 1);
    },
    [saving, labUnits, labUnitId, persistPosition],
  );

  const save = useCallback(() => {
    const fromIndex = labUnits.findIndex(
      (item) => String(item.id) === String(labUnitId),
    );
    const toIndex = Math.max(
      0,
      Math.min(Number(position) - 1, Math.max(labUnits.length - 1, 0)),
    );
    if (fromIndex >= 0 && fromIndex !== toIndex) {
      applyReorder(fromIndex, toIndex);
      return;
    }
    persistPosition(labUnitId, position);
  }, [labUnitId, position, labUnits, applyReorder, persistPosition]);

  const move = useCallback(
    (index, direction) => {
      pendingFocus.current = { id: labUnits[index].id, direction };
      applyReorder(index, index + direction);
    },
    [applyReorder, labUnits],
  );

  const onDrop = useCallback(
    (dropIndex) => (e) => {
      e.preventDefault();
      const from = dragIndex.current;
      dragIndex.current = null;
      applyReorder(from, dropIndex);
    },
    [applyReorder],
  );

  if (loading) {
    return (
      <div
        style={{
          display: "flex",
          alignItems: "center",
          gap: "var(--cds-spacing-03)",
        }}
      >
        <Loading small withOverlay={false} />
        <FormattedMessage id="label.labUnit.displayOrder.loading" />
      </div>
    );
  }

  return (
    <Stack gap={6} data-testid="labUnit-displayOrder-section">
      <p style={{ fontSize: "14px", color: "var(--cds-text-secondary)" }}>
        <FormattedMessage id="label.labUnit.displayOrder.intro" />
      </p>

      {saved && (
        <InlineNotification
          kind="success"
          title={intl.formatMessage({
            id: "label.labUnit.displayOrder.saved",
          })}
          lowContrast
          hideCloseButton={false}
          onCloseButtonClick={() => setSaved(false)}
        />
      )}
      {error && (
        <InlineNotification
          kind="error"
          title={error}
          lowContrast
          hideCloseButton={false}
          onCloseButtonClick={() => setError(null)}
        />
      )}

      <div
        style={{
          display: "flex",
          alignItems: "flex-end",
          gap: "var(--cds-spacing-05)",
          flexWrap: "wrap",
        }}
      >
        <NumberInput
          id="lu-display-order-position"
          label={intl.formatMessage({ id: "label.labUnit.displayOrder" })}
          min={1}
          max={Math.max(labUnits.length, 1)}
          value={position}
          onChange={(_e, { value }) => {
            const parsed = Number(value);
            if (!Number.isNaN(parsed)) {
              setPosition(Math.max(1, Math.min(parsed, labUnits.length || 1)));
            }
          }}
          style={{ maxWidth: "16rem" }}
        />
        <Button
          id="lu-display-order-save"
          kind="primary"
          size="md"
          onClick={save}
          disabled={saving}
        >
          {saving ? (
            <FormattedMessage id="button.saving" defaultMessage="Saving..." />
          ) : (
            <FormattedMessage id="button.save" defaultMessage="Save Changes" />
          )}
        </Button>
      </div>

      <Table
        size="lg"
        aria-label={intl.formatMessage({
          id: "label.labUnit.section.display-order",
        })}
      >
        <TableHead>
          <TableRow>
            <TableHeader>#</TableHeader>
            <TableHeader>
              <FormattedMessage id="label.labUnit.name" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.labUnit.status" />
            </TableHeader>
            <TableHeader>
              <FormattedMessage id="label.labUnit.actions" />
            </TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          {labUnits.map((labUnit, index) => {
            const isCurrent = String(labUnit.id) === String(labUnitId);
            return (
              <TableRow
                key={labUnit.id}
                data-testid={
                  isCurrent
                    ? "display-order-current-row"
                    : `display-order-row-${labUnit.id}`
                }
                draggable={!saving}
                onDragStart={() => {
                  dragIndex.current = index;
                }}
                onDragOver={(e) => e.preventDefault()}
                onDrop={onDrop(index)}
                onDragEnd={() => {
                  dragIndex.current = null;
                }}
                style={
                  isCurrent
                    ? { background: "var(--cds-layer-selected, #e0e0e0)" }
                    : undefined
                }
              >
                <TableCell>{index + 1}</TableCell>
                <TableCell>
                  <span style={{ fontWeight: isCurrent ? 600 : 400 }}>
                    {labUnit.name}
                  </span>
                  {isCurrent && (
                    <Tag
                      type="blue"
                      size="sm"
                      style={{ marginLeft: "var(--cds-spacing-03)" }}
                    >
                      <FormattedMessage id="label.labUnit.displayOrder.current" />
                    </Tag>
                  )}
                </TableCell>
                <TableCell>
                  {labUnit.isActive ? (
                    <FormattedMessage id="label.active" />
                  ) : (
                    <FormattedMessage id="label.inactive" />
                  )}
                </TableCell>
                <TableCell>
                  <Draggable
                    aria-label={intl.formatMessage({
                      id: "label.labUnit.displayOrder.dragHandle",
                    })}
                    size={16}
                    style={{
                      cursor: saving ? "default" : "grab",
                      verticalAlign: "middle",
                      marginRight: "var(--cds-spacing-02)",
                    }}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    ref={(el) => {
                      moveButtons.current[`${labUnit.id}:-1`] = el;
                    }}
                    disabled={saving || index === 0}
                    renderIcon={ArrowUp}
                    iconDescription={`${intl.formatMessage({
                      id: "label.labUnit.displayOrder.moveUp",
                    })} ${labUnit.name}`}
                    onClick={() => move(index, -1)}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    hasIconOnly
                    ref={(el) => {
                      moveButtons.current[`${labUnit.id}:1`] = el;
                    }}
                    disabled={saving || index === labUnits.length - 1}
                    renderIcon={ArrowDown}
                    iconDescription={`${intl.formatMessage({
                      id: "label.labUnit.displayOrder.moveDown",
                    })} ${labUnit.name}`}
                    onClick={() => move(index, 1)}
                  />
                </TableCell>
              </TableRow>
            );
          })}
        </TableBody>
      </Table>
    </Stack>
  );
}

export default DisplayOrderSection;
