import React, { useEffect, useRef, useState } from "react";
import {
  Button,
  Checkbox,
  FilterableMultiSelect,
  InlineLoading,
  InlineNotification,
  Modal,
  NumberInput,
  Select,
  SelectItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextInput,
  Toggle,
} from "@carbon/react";
import { Add, TrashCan } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  postToOpenElisServerFullResponse,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import {
  useInvalidateServerData,
  useServerData,
} from "../../../utils/useServerData";
import { RequiredMarker, requiredProps } from "../../../common/RequiredMarker";
import "./QcLayouts.scss";

export const QC_LAYOUTS_API = "/rest/qc-layouts";
const LAB_UNITS_API = "/rest/displayList/TEST_SECTION_ACTIVE";
export const MAX_CAPACITY = 384;
const KINDS = ["BLANK", "CONTROL", "DUPLICATE"];
const LEVELS = ["LOW", "NORMAL", "HIGH"];

const asNumber = (value) => {
  const number = Number(value);
  return value === "" || value === null || Number.isNaN(number) ? null : number;
};

/** What the editor holds for a layout, a new one or one being edited. */
export const toDraft = (layout) => ({
  name: layout ? layout.name : "",
  testSectionId: layout ? layout.testSectionId : "",
  capacity: layout ? layout.capacity : 12,
  slots: layout
    ? layout.slots.map((slot) => ({
        slot: slot.slot,
        kind: slot.kind,
        controlLevel: slot.controlLevel || "",
        duplicateOfSlot: slot.duplicateOfSlot ?? "",
      }))
    : [],
  tests: layout
    ? layout.tests.map((test) => ({
        testId: test.testId,
        testName: test.testName,
        isDefault: Boolean(test.isDefault),
      }))
    : [],
});

/** The draft as the server saves it. */
export const draftPayload = (draft) => ({
  name: draft.name.trim(),
  testSectionId: draft.testSectionId || null,
  capacity: asNumber(draft.capacity),
  slots: draft.slots.map((slot) => ({
    slot: asNumber(slot.slot),
    kind: slot.kind,
    controlLevel: slot.kind === "CONTROL" ? slot.controlLevel || null : null,
    duplicateOfSlot:
      slot.kind === "DUPLICATE" ? asNumber(slot.duplicateOfSlot) : null,
  })),
  tests: draft.tests.map((test) => ({
    testId: test.testId,
    isDefault: test.isDefault,
  })),
});

/**
 * The first thing the draft still needs, as a message key, or null. The server
 * checks the same and more; this keeps Save off until the form is whole.
 */
export const draftError = (draft) => {
  const capacity = asNumber(draft.capacity);
  if (!draft.name.trim()) return "name";
  if (!draft.testSectionId) return "labUnit";
  if (capacity === null || capacity < 1 || capacity > MAX_CAPACITY)
    return "capacity";
  if (draft.tests.length === 0) return "tests";
  if (
    draft.slots.some(
      (slot) =>
        asNumber(slot.slot) === null ||
        (slot.kind === "CONTROL" && !slot.controlLevel),
    )
  )
    return "slots";
  if (draft.slots.length >= capacity) return "noSample";
  return null;
};

const nextFreeSlot = (draft) => {
  const taken = new Set(draft.slots.map((slot) => asNumber(slot.slot)));
  for (let place = 1; place <= (asNumber(draft.capacity) || 1); place++) {
    if (!taken.has(place)) return place;
  }
  return "";
};

function LayoutModal({ editing, labUnits, onClose, onSaved }) {
  const intl = useIntl();
  const message = (code, values) =>
    intl.formatMessage({ id: `admin.qcLayouts.${code}` }, values);
  const [draft, setDraft] = useState(() => toDraft(editing));
  const [saving, setSaving] = useState(false);
  const [refusal, setRefusal] = useState(null);
  const refusalRef = useRef(null);

  useEffect(() => {
    if (refusal) {
      refusalRef.current?.scrollIntoView({ block: "center" });
    }
  }, [refusal]);
  const { data: unitTests } = useServerData(
    draft.testSectionId
      ? `${QC_LAYOUTS_API}/tests?testSectionId=${encodeURIComponent(
          draft.testSectionId,
        )}`
      : null,
  );
  const testItems = (Array.isArray(unitTests) ? unitTests : []).map((test) => ({
    id: test.id,
    name: test.value,
  }));
  const selectedTests = draft.tests.map((test) => ({
    id: test.testId,
    name:
      (testItems.find((item) => item.id === test.testId) || {}).name ||
      test.testName ||
      test.testId,
  }));

  const change = (next) => {
    setDraft((current) => ({ ...current, ...next }));
    setRefusal(null);
  };
  const changeSlot = (index, next) =>
    change({
      slots: draft.slots.map((slot, at) =>
        at === index ? { ...slot, ...next } : slot,
      ),
    });

  const error = draftError(draft);
  const capacity = asNumber(draft.capacity);
  const samplePlaces =
    capacity === null ? 0 : Math.max(0, capacity - draft.slots.length);

  const submit = () => {
    if (error) return;
    setSaving(true);
    setRefusal(null);
    const done = async (response) => {
      setSaving(false);
      if (response && response.ok) {
        onSaved(await response.json());
        return;
      }
      let text = null;
      try {
        text = response ? (await response.json()).message : null;
      } catch (ignored) {
        text = null;
      }
      setRefusal(text || message("refused.generic"));
    };
    const body = JSON.stringify(draftPayload(draft));
    if (editing) {
      putToOpenElisServerFullResponse(
        `${QC_LAYOUTS_API}/${editing.id}`,
        body,
        done,
      );
    } else {
      postToOpenElisServerFullResponse(QC_LAYOUTS_API, body, done);
    }
  };

  return (
    <Modal
      open
      size="lg"
      id="qc-layout-modal"
      modalHeading={
        editing
          ? message("modal.editTitle", { name: editing.name })
          : message("modal.addTitle")
      }
      primaryButtonText={message("modal.save")}
      secondaryButtonText={message("modal.cancel")}
      primaryButtonDisabled={saving || Boolean(error)}
      onRequestSubmit={submit}
      onRequestClose={onClose}
      preventCloseOnClickOutside
    >
      <Stack gap={5}>
        <TextInput
          id="qc-layout-name"
          labelText={
            <>
              {message("field.name")}
              <RequiredMarker />
            </>
          }
          {...requiredProps()}
          maxLength={100}
          value={draft.name}
          onChange={(event) => change({ name: event.target.value })}
        />
        <div className="qcLayoutFieldRow">
          <Select
            id="qc-layout-lab-unit"
            labelText={
              <>
                {message("field.labUnit")}
                <RequiredMarker />
              </>
            }
            {...requiredProps()}
            value={draft.testSectionId}
            disabled={Boolean(editing)}
            helperText={editing ? message("field.labUnit.fixed") : undefined}
            onChange={(event) =>
              change({ testSectionId: event.target.value, tests: [] })
            }
          >
            <SelectItem value="" text={message("field.labUnit.placeholder")} />
            {labUnits.map((unit) => (
              <SelectItem key={unit.id} value={unit.id} text={unit.value} />
            ))}
          </Select>
          <NumberInput
            id="qc-layout-capacity"
            label={
              <>
                {message("field.capacity")}
                <RequiredMarker />
              </>
            }
            min={1}
            max={MAX_CAPACITY}
            value={draft.capacity}
            helperText={message("field.capacity.helper")}
            invalidText={message("field.capacity.invalid", {
              max: MAX_CAPACITY,
            })}
            onChange={(event, { value }) => change({ capacity: value })}
          />
        </div>
        <FilterableMultiSelect
          key={draft.testSectionId || "none"}
          id="qc-layout-tests"
          titleText={
            <>
              {message("field.tests")}
              <RequiredMarker />
            </>
          }
          placeholder={message(
            draft.testSectionId
              ? "field.tests.placeholder"
              : "field.tests.needUnit",
          )}
          disabled={!draft.testSectionId}
          items={testItems}
          initialSelectedItems={selectedTests}
          itemToString={(item) => (item ? item.name : "")}
          onChange={({ selectedItems }) =>
            change({
              tests: (selectedItems || []).map((item) => ({
                testId: item.id,
                testName: item.name,
                isDefault: Boolean(
                  (draft.tests.find((test) => test.testId === item.id) || {})
                    .isDefault,
                ),
              })),
            })
          }
        />
        {draft.tests.length > 0 && (
          <fieldset className="qcLayoutDefaults">
            <legend className="cds--label">{message("field.defaults")}</legend>
            {draft.tests.map((test) => (
              <Checkbox
                key={test.testId}
                id={`qc-layout-default-${test.testId}`}
                labelText={message("field.default", {
                  test:
                    (
                      selectedTests.find((item) => item.id === test.testId) ||
                      {}
                    ).name || test.testId,
                })}
                checked={test.isDefault}
                onChange={(event, { checked }) =>
                  change({
                    tests: draft.tests.map((other) =>
                      other.testId === test.testId
                        ? { ...other, isDefault: checked }
                        : other,
                    ),
                  })
                }
              />
            ))}
          </fieldset>
        )}
        <div>
          <h6>{message("slots.title")}</h6>
          <p className="cds--label">{message("slots.help")}</p>
        </div>
        {draft.slots.length === 0 && (
          <p data-testid="qc-layout-slots-empty">{message("slots.empty")}</p>
        )}
        {draft.slots.map((slot, index) => (
          <div
            className="qcLayoutSlotRow"
            key={index}
            data-testid={`qc-layout-slot-${index}`}
          >
            <NumberInput
              id={`qc-layout-slot-position-${index}`}
              label={message("slot.position")}
              min={1}
              max={capacity || MAX_CAPACITY}
              value={slot.slot}
              onChange={(event, { value }) =>
                changeSlot(index, { slot: value })
              }
            />
            <Select
              id={`qc-layout-slot-kind-${index}`}
              labelText={message("slot.kind")}
              value={slot.kind}
              onChange={(event) =>
                changeSlot(index, { kind: event.target.value })
              }
            >
              {KINDS.map((kind) => (
                <SelectItem
                  key={kind}
                  value={kind}
                  text={message(`kind.${kind}`)}
                />
              ))}
            </Select>
            {slot.kind === "CONTROL" && (
              <Select
                id={`qc-layout-slot-level-${index}`}
                labelText={message("slot.level")}
                value={slot.controlLevel}
                invalid={!slot.controlLevel}
                invalidText={message("slot.level.required")}
                onChange={(event) =>
                  changeSlot(index, { controlLevel: event.target.value })
                }
              >
                <SelectItem value="" text={message("slot.level.placeholder")} />
                {LEVELS.map((level) => (
                  <SelectItem
                    key={level}
                    value={level}
                    text={message(`level.${level}`)}
                  />
                ))}
              </Select>
            )}
            {slot.kind === "DUPLICATE" && (
              <NumberInput
                id={`qc-layout-slot-duplicate-${index}`}
                label={message("slot.duplicateOf")}
                helperText={message("slot.duplicateOf.helper")}
                min={1}
                max={capacity || MAX_CAPACITY}
                allowEmpty
                value={slot.duplicateOfSlot}
                onChange={(event, { value }) =>
                  changeSlot(index, { duplicateOfSlot: value })
                }
              />
            )}
            <Button
              kind="ghost"
              size="md"
              hasIconOnly
              renderIcon={TrashCan}
              iconDescription={message("slot.remove", {
                slot: slot.slot || index + 1,
              })}
              onClick={() =>
                change({ slots: draft.slots.filter((_, at) => at !== index) })
              }
            />
          </div>
        ))}
        <div>
          <Button
            id="qc-layout-add-slot"
            kind="tertiary"
            size="sm"
            renderIcon={Add}
            disabled={capacity === null || draft.slots.length >= capacity - 1}
            onClick={() =>
              change({
                slots: [
                  ...draft.slots,
                  {
                    slot: nextFreeSlot(draft),
                    kind: "BLANK",
                    controlLevel: "",
                    duplicateOfSlot: "",
                  },
                ],
              })
            }
          >
            {message("slots.add")}
          </Button>
        </div>
        <p data-testid="qc-layout-sample-places">
          {message("samplePlaces", { count: samplePlaces })}
        </p>
        {error && error !== "name" && (
          <InlineNotification
            kind="info"
            lowContrast
            hideCloseButton
            title={message(`needs.${error}`)}
          />
        )}
        {refusal && (
          <div ref={refusalRef}>
            <InlineNotification
              kind="error"
              lowContrast
              hideCloseButton
              title={refusal}
              data-testid="qc-layout-refusal"
            />
          </div>
        )}
        {saving && <InlineLoading description={message("saving")} />}
      </Stack>
    </Modal>
  );
}

const slotText = (slot, message) => {
  const kind = message(`kind.${slot.kind}`);
  if (slot.kind === "CONTROL") {
    return `${slot.slot} ${kind} ${message(`level.${slot.controlLevel}`)}`;
  }
  if (slot.kind === "DUPLICATE" && slot.duplicateOfSlot) {
    return `${slot.slot} ${message("slot.duplicateOfShort", {
      slot: slot.duplicateOfSlot,
    })}`;
  }
  return `${slot.slot} ${kind}`;
};

/**
 * OGC-1200 FR-I5: the named QC layouts on Workplan Configuration. A layout
 * fixes where each blank, control and duplicate sits in a run of one test; a
 * batch of that test can be laid out by it instead of the test's placement
 * rules.
 */
export default function QcLayoutsSection() {
  const intl = useIntl();
  const invalidate = useInvalidateServerData();
  const message = (code, values) =>
    intl.formatMessage({ id: `admin.qcLayouts.${code}` }, values);
  const { data: layouts, isError: failed } = useServerData(QC_LAYOUTS_API);
  const { data: units } = useServerData(LAB_UNITS_API);
  const [showDeactivated, setShowDeactivated] = useState(false);
  const [modal, setModal] = useState(null);
  const [notice, setNotice] = useState(null);
  const [busyId, setBusyId] = useState(null);

  const all = Array.isArray(layouts) ? layouts : null;
  const labUnits = Array.isArray(units) ? units : [];
  const shown = (all || []).filter(
    (layout) => showDeactivated || layout.active,
  );

  const saved = (layout) => {
    setModal(null);
    invalidate(QC_LAYOUTS_API);
    setNotice({
      kind: "success",
      text: message("saved", { name: layout.name }),
    });
  };

  const setActive = (layout, active) => {
    setBusyId(layout.id);
    setNotice(null);
    putToOpenElisServerFullResponse(
      `${QC_LAYOUTS_API}/${layout.id}/active?active=${active}`,
      "",
      async (response) => {
        setBusyId(null);
        if (response && response.ok) {
          invalidate(QC_LAYOUTS_API);
          setNotice({
            kind: "success",
            text: message(active ? "reactivated" : "deactivated", {
              name: layout.name,
            }),
          });
          return;
        }
        let text = null;
        try {
          text = response ? (await response.json()).message : null;
        } catch (ignored) {
          text = null;
        }
        setNotice({ kind: "error", text: text || message("refused.generic") });
      },
    );
  };

  return (
    <div data-testid="qc-layouts">
      <Stack gap={5}>
        <div className="qcLayoutsHeader">
          <div>
            <h5>
              <FormattedMessage id="admin.qcLayouts.title" />
            </h5>
            <p className="cds--label">
              <FormattedMessage id="admin.qcLayouts.help" />
            </p>
          </div>
          <div className="qcLayoutsActions">
            <Toggle
              id="qc-layouts-show-deactivated"
              size="sm"
              labelText={message("showDeactivated")}
              labelA={message("showDeactivated")}
              labelB={message("showDeactivated")}
              toggled={showDeactivated}
              onToggle={(toggled) => setShowDeactivated(toggled)}
              hideLabel
            />
            <Button
              id="qc-layouts-add"
              kind="tertiary"
              size="sm"
              renderIcon={Add}
              disabled={!all}
              onClick={() => {
                setNotice(null);
                setModal({ editing: null });
              }}
            >
              <FormattedMessage id="admin.qcLayouts.add" />
            </Button>
          </div>
        </div>
        {notice && (
          <InlineNotification
            kind={notice.kind}
            lowContrast
            title={notice.text}
            onClose={() => setNotice(null)}
            data-testid="qc-layouts-notice"
          />
        )}
        {failed && !all && (
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            title={message("loadFailed")}
          />
        )}
        {!failed && !all && <InlineLoading description={message("loading")} />}
        {all && shown.length === 0 && (
          <p data-testid="qc-layouts-empty">
            <FormattedMessage
              id={
                all.length === 0
                  ? "admin.qcLayouts.empty"
                  : "admin.qcLayouts.noneActive"
              }
            />
          </p>
        )}
        {shown.length > 0 && (
          <Table size="sm" useZebraStyles={false}>
            <TableHead>
              <TableRow>
                {[
                  "name",
                  "labUnit",
                  "tests",
                  "positions",
                  "slots",
                  "status",
                  "actions",
                ].map((column) => (
                  <TableHeader key={column}>
                    <FormattedMessage id={`admin.qcLayouts.column.${column}`} />
                  </TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {shown.map((layout) => (
                <TableRow
                  key={layout.id}
                  data-testid={`qc-layout-row-${layout.id}`}
                >
                  <TableCell>{layout.name}</TableCell>
                  <TableCell>{layout.testSectionName}</TableCell>
                  <TableCell>
                    {layout.tests.map((test) => (
                      <span key={test.testId} className="qcLayoutTest">
                        {test.testName}
                        {test.isDefault && (
                          <Tag type="green" size="sm">
                            {message("defaultTag")}
                          </Tag>
                        )}
                      </span>
                    ))}
                  </TableCell>
                  <TableCell>
                    {message("positions", {
                      capacity: layout.capacity,
                      samples: layout.samplePlaces,
                    })}
                  </TableCell>
                  <TableCell>
                    {layout.slots.length === 0
                      ? message("slots.none")
                      : layout.slots
                          .map((slot) => slotText(slot, message))
                          .join(", ")}
                  </TableCell>
                  <TableCell>
                    <Tag type={layout.active ? "blue" : "gray"} size="sm">
                      {message(
                        layout.active ? "status.active" : "status.inactive",
                      )}
                    </Tag>
                  </TableCell>
                  <TableCell>
                    {layout.active && (
                      <Button
                        kind="ghost"
                        size="sm"
                        onClick={() => {
                          setNotice(null);
                          setModal({ editing: layout });
                        }}
                      >
                        {message("edit")}
                      </Button>
                    )}
                    <Button
                      kind="ghost"
                      size="sm"
                      disabled={busyId === layout.id}
                      onClick={() => setActive(layout, !layout.active)}
                    >
                      {message(layout.active ? "deactivate" : "reactivate")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Stack>
      {modal && (
        <LayoutModal
          editing={modal.editing}
          labUnits={labUnits}
          onClose={() => setModal(null)}
          onSaved={saved}
        />
      )}
    </div>
  );
}
