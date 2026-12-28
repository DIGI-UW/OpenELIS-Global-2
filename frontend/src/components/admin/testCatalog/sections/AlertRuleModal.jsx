import React, { useEffect, useState } from "react";
import {
  Modal,
  Stack,
  TextInput,
  Dropdown,
  RadioButtonGroup,
  RadioButton,
  Checkbox,
  Toggle,
  InlineNotification,
  FilterableMultiSelect,
  TextArea,
} from "@carbon/react";
import { useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import StaleSaveNotice, {
  isStaleConflict,
} from "../../../common/StaleSaveNotice";

const TRIGGER_TYPES = [
  "ALL",
  "ABNORMAL",
  "CRITICAL",
  "SPECIFIC_VALUE",
  "COMPLIANCE_BREACH",
];

/** Scope value standing for "every component" / "every specimen". */
const ANY = "";

const blankRule = () => ({
  name: "",
  componentId: ANY,
  sampleTypeId: ANY,
  triggerType: "ALL",
  triggerValue: "",
  notifySms: false,
  notifyEmail: false,
  notifyOrderingPhysician: false,
  notifyPatient: false,
  notifyReferringFacility: false,
  notifyCustomPhone: "",
  notifyCustomEmail: "",
  notifyRoleId: "",
  acknowledgmentRequired: false,
  enabled: true,
  distributionListIds: [],
  patientInstruction: "",
});

/**
 * OGC-1506 FR-E2: whether the rule, once saved, sends the patient a message:
 * it is on, names the patient and ticks a channel. The patient is sent the
 * rule's instruction, so such a rule needs one.
 */
export const messagesThePatient = (rule) =>
  rule.enabled !== false &&
  !!rule.notifyPatient &&
  (!!rule.notifySms || !!rule.notifyEmail);

/** Whether the rule would message the patient without an instruction. */
const lacksInstruction = (rule) =>
  messagesThePatient(rule) &&
  !(rule.patientInstruction && rule.patientInstruction.trim());

/**
 * Carbon's Modal closes on any Escape, caught on the document before an open
 * menu inside the modal sees the key, so Escape pressed to close the list or
 * role menu threw the whole rule form away. An Escape from an open menu does
 * not close the modal; the menu closes on Tab or a click elsewhere.
 */
const isEscapeFromOpenMenu = (event) =>
  event?.type === "keydown" &&
  event.target instanceof Element &&
  !!event.target.closest('[role="combobox"][aria-expanded="true"]');

/**
 * OGC-949 / OGC-994..997 (epic OGC-763) — Add/Edit Alert Rule modal.
 *
 * Authors a rule's trigger condition (5 types incl. COMPLIANCE_BREACH for
 * ENV/VECTOR, with an adaptive Specific Value field — OGC-995), notification
 * channels + recipients (OGC-996), and the per-rule acknowledgment-required
 * toggle (OGC-997). Persists via POST/PUT to the OGC-763 alert endpoints.
 */
const AlertRuleModal = ({ open, onClose, testId, rule, onSaved }) => {
  const intl = useIntl();
  const isEdit = !!(rule && rule.id);

  const [form, setForm] = useState(blankRule());
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(null);
  const [instructionMissing, setInstructionMissing] = useState(false);
  const [stale, setStale] = useState(false);
  const [roles, setRoles] = useState([]);
  // A rule names a measurement, and on a multi-component test the test name
  // does not: Ct Value and the coded PCR Result beside it are different things
  // to alert on.
  const [components, setComponents] = useState([]);
  const [sampleTypes, setSampleTypes] = useState([]);
  const [sampleTypesLoaded, setSampleTypesLoaded] = useState(false);
  const [distributionLists, setDistributionLists] = useState([]);
  const [distributionListsLoaded, setDistributionListsLoaded] = useState(false);

  useEffect(() => {
    if (!open) {
      return;
    }
    setError(null);
    setInstructionMissing(false);
    setStale(false);
    setSampleTypesLoaded(false);
    setDistributionListsLoaded(false);
    setForm(rule && rule.id ? { ...blankRule(), ...rule } : blankRule());
    getFromOpenElisServer(`/rest/test-catalog/${testId}/alerts/roles`, (data) =>
      setRoles(Array.isArray(data) ? data : []),
    );
    getFromOpenElisServer(
      `/rest/test-catalog/${testId}/alerts/components`,
      (data) => setComponents(Array.isArray(data) ? data : []),
    );
    getFromOpenElisServer(
      `/rest/test-catalog/${testId}/alerts/distribution-lists`,
      (data) => {
        setDistributionLists(Array.isArray(data) ? data : []);
        setDistributionListsLoaded(Array.isArray(data));
      },
    );
    getFromOpenElisServer(
      `/rest/test-catalog/${testId}/alerts/sample-types`,
      (data) => {
        setSampleTypes(Array.isArray(data) ? data : []);
        setSampleTypesLoaded(Array.isArray(data));
      },
    );
  }, [open, rule, testId]);

  // A test with one component has nothing to disambiguate, so the picker stays
  // out of the way; the rule is unscoped and means what it always meant.
  const multiComponent = components.length > 1;
  const goneSpecimenId =
    isEdit &&
    sampleTypesLoaded &&
    rule.sampleTypeId &&
    !sampleTypes.some((t) => t.id === rule.sampleTypeId)
      ? rule.sampleTypeId
      : null;
  const specimenItems = [
    { id: ANY, value: ANY },
    ...sampleTypes.map((t) => ({ id: t.id, value: t.value })),
    ...(goneSpecimenId
      ? [
          {
            id: goneSpecimenId,
            value: intl.formatMessage({
              id: "label.testCatalog.alerts.scope.sampleTypeGone",
            }),
          },
        ]
      : []),
  ];
  const multiSpecimen = sampleTypes.length > 1 || !!goneSpecimenId;

  // A list the rule already alerts stays offered after it was deactivated, so
  // the rule can be saved without silently dropping it; new picks are active.
  const storedListIds = (isEdit && rule.distributionListIds) || [];
  const listItems = distributionLists
    .filter((list) => list.active || storedListIds.includes(list.id))
    .map((list) => ({
      id: list.id,
      text: list.active
        ? list.name
        : intl.formatMessage(
            { id: "label.testCatalog.alerts.recipient.lists.inactive" },
            { name: list.name },
          ),
    }));
  const selectedListIds = form.distributionListIds || [];

  const instructionRequired = intl.formatMessage({
    id: "label.testCatalog.alerts.instructionRequired",
  });

  /**
   * Changes one field. A refused save's instruction error goes once the
   * change leaves the rule needing no instruction: the patient or both
   * channels unticked, or the instruction typed. Another error shown since
   * stays.
   */
  const set = (field, value) => {
    setForm((prev) => ({ ...prev, [field]: value }));
    if (instructionMissing && !lacksInstruction({ ...form, [field]: value })) {
      setInstructionMissing(false);
      setError((current) => (current === instructionRequired ? null : current));
    }
  };

  const handleSubmit = () => {
    if (!form.name || !form.name.trim()) {
      setError(
        intl.formatMessage({ id: "label.testCatalog.alerts.nameRequired" }),
      );
      return;
    }
    if (
      form.triggerType === "SPECIFIC_VALUE" &&
      (!form.triggerValue || !form.triggerValue.trim())
    ) {
      setError(
        intl.formatMessage({ id: "label.testCatalog.alerts.valueRequired" }),
      );
      return;
    }
    if (lacksInstruction(form)) {
      setInstructionMissing(true);
      setError(instructionRequired);
      return;
    }
    setInstructionMissing(false);
    setSaving(true);
    setError(null);
    const cb = (status) => {
      setSaving(false);
      if (status >= 200 && status < 300) {
        onSaved();
        onClose();
      } else {
        setError(
          intl.formatMessage({
            id:
              status === 400
                ? "label.testCatalog.alerts.saveRefused"
                : "label.testCatalog.alerts.saveError",
          }),
        );
      }
    };
    // explicit whitelist — the form state may carry server-managed fields
    // (id, testId, lastupdated) from the GET representation on edit
    const payload = JSON.stringify({
      name: form.name,
      componentId: form.componentId || null,
      sampleTypeId: form.sampleTypeId || null,
      triggerType: form.triggerType,
      triggerValue: form.triggerValue,
      notifySms: form.notifySms,
      notifyEmail: form.notifyEmail,
      notifyOrderingPhysician: form.notifyOrderingPhysician,
      notifyPatient: form.notifyPatient,
      notifyReferringFacility: form.notifyReferringFacility,
      notifyCustomPhone: form.notifyCustomPhone,
      notifyCustomEmail: form.notifyCustomEmail,
      notifyRoleId: form.notifyRoleId,
      acknowledgmentRequired: form.acknowledgmentRequired,
      enabled: form.enabled,
      distributionListIds: form.distributionListIds || [],
      patientInstruction: form.patientInstruction || "",
      ...(isEdit ? { version: form.version } : {}),
    });
    if (isEdit) {
      putToOpenElisServerFullResponse(
        `/rest/test-catalog/${testId}/alerts/${rule.id}`,
        payload,
        async (response) => {
          const status = response ? response.status : 0;
          if (status === 409) {
            const body = await response.json().catch(() => null);
            if (isStaleConflict(status, body)) {
              setSaving(false);
              setStale(true);
              return;
            }
          }
          cb(status);
        },
      );
    } else {
      postToOpenElisServer(`/rest/test-catalog/${testId}/alerts`, payload, cb);
    }
  };

  return (
    <Modal
      open={open}
      onRequestClose={(event) => {
        if (!isEscapeFromOpenMenu(event)) onClose();
      }}
      onRequestSubmit={handleSubmit}
      modalHeading={intl.formatMessage({
        id: isEdit
          ? "label.testCatalog.alerts.modal.editTitle"
          : "label.testCatalog.alerts.modal.addTitle",
      })}
      primaryButtonText={intl.formatMessage({ id: "button.save" })}
      secondaryButtonText={intl.formatMessage({ id: "button.cancel" })}
      primaryButtonDisabled={saving || stale}
      size="md"
    >
      <Stack gap={5}>
        <TextInput
          id="alert-name"
          labelText={intl.formatMessage({
            id: "label.testCatalog.alerts.field.name",
          })}
          value={form.name}
          maxLength={100}
          onChange={(e) => set("name", e.target.value)}
          invalid={!!error && !form.name.trim()}
        />

        {multiComponent && (
          <Dropdown
            id="alert-component"
            titleText={intl.formatMessage({
              id: "label.testCatalog.alerts.field.component",
            })}
            helperText={intl.formatMessage({
              id: "label.testCatalog.alerts.field.componentHelp",
            })}
            label={intl.formatMessage({
              id: "label.testCatalog.alerts.scope.anyComponent",
            })}
            items={[
              { id: ANY, value: ANY },
              ...components.map((c) => ({ id: c.id, value: c.value })),
            ]}
            itemToString={(item) =>
              item && item.id
                ? item.value
                : intl.formatMessage({
                    id: "label.testCatalog.alerts.scope.anyComponent",
                  })
            }
            selectedItem={
              [
                { id: ANY, value: ANY },
                ...components.map((c) => ({ id: c.id, value: c.value })),
              ].find((i) => i.id === (form.componentId || ANY)) || null
            }
            onChange={({ selectedItem }) =>
              set("componentId", selectedItem ? selectedItem.id : ANY)
            }
          />
        )}

        {multiSpecimen && (
          <Dropdown
            id="alert-sample-type"
            titleText={intl.formatMessage({
              id: "label.testCatalog.alerts.field.sampleType",
            })}
            helperText={intl.formatMessage({
              id: "label.testCatalog.alerts.field.sampleTypeHelp",
            })}
            label={intl.formatMessage({
              id: "label.testCatalog.alerts.scope.anySampleType",
            })}
            items={specimenItems}
            itemToString={(item) =>
              item && item.id
                ? item.value
                : intl.formatMessage({
                    id: "label.testCatalog.alerts.scope.anySampleType",
                  })
            }
            selectedItem={
              specimenItems.find((i) => i.id === (form.sampleTypeId || ANY)) ||
              null
            }
            onChange={({ selectedItem }) =>
              set("sampleTypeId", selectedItem ? selectedItem.id : ANY)
            }
          />
        )}

        <RadioButtonGroup
          legendText={intl.formatMessage({
            id: "label.testCatalog.alerts.field.trigger",
          })}
          name="alert-trigger"
          orientation="vertical"
          valueSelected={form.triggerType}
          onChange={(value) => set("triggerType", value)}
        >
          {TRIGGER_TYPES.map((t) => (
            <RadioButton
              key={t}
              id={`trigger-${t}`}
              value={t}
              labelText={intl.formatMessage({
                id: `label.testCatalog.alerts.trigger.${t}`,
              })}
            />
          ))}
        </RadioButtonGroup>

        {form.triggerType === "SPECIFIC_VALUE" && (
          <TextInput
            id="alert-trigger-value"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.field.specificValue",
            })}
            value={form.triggerValue || ""}
            maxLength={100}
            onChange={(e) => set("triggerValue", e.target.value)}
            invalid={!!error && !form.triggerValue}
          />
        )}

        <fieldset className="cds--fieldset">
          <legend className="cds--label">
            {intl.formatMessage({
              id: "label.testCatalog.alerts.field.channels",
            })}
          </legend>
          <Checkbox
            id="channel-sms"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.channel.sms",
            })}
            checked={!!form.notifySms}
            onChange={(_e, { checked }) => set("notifySms", checked)}
          />
          <Checkbox
            id="channel-email"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.channel.email",
            })}
            checked={!!form.notifyEmail}
            onChange={(_e, { checked }) => set("notifyEmail", checked)}
          />
        </fieldset>

        <fieldset className="cds--fieldset">
          <legend className="cds--label">
            {intl.formatMessage({
              id: "label.testCatalog.alerts.field.recipients",
            })}
          </legend>
          {!distributionListsLoaded ? null : listItems.length > 0 ? (
            <FilterableMultiSelect
              id="recipient-lists"
              titleText={intl.formatMessage({
                id: "label.testCatalog.alerts.recipient.lists",
              })}
              placeholder={intl.formatMessage({
                id: "label.testCatalog.alerts.recipient.lists.search",
              })}
              helperText={intl.formatMessage({
                id: "label.testCatalog.alerts.recipient.lists.helper",
              })}
              items={listItems}
              itemToString={(item) => (item ? item.text : "")}
              selectedItems={listItems.filter((item) =>
                selectedListIds.includes(item.id),
              )}
              onChange={({ selectedItems }) =>
                set(
                  "distributionListIds",
                  selectedItems.map((item) => item.id),
                )
              }
            />
          ) : (
            <p
              className="cds--form__helper-text"
              data-testid="recipient-lists-none"
            >
              {intl.formatMessage({
                id: "label.testCatalog.alerts.recipient.lists.none",
              })}
            </p>
          )}
          <Checkbox
            id="recipient-physician"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.physician",
            })}
            checked={!!form.notifyOrderingPhysician}
            onChange={(_e, { checked }) =>
              set("notifyOrderingPhysician", checked)
            }
          />
          <Checkbox
            id="recipient-patient"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.patient",
            })}
            checked={!!form.notifyPatient}
            onChange={(_e, { checked }) => set("notifyPatient", checked)}
          />
          {form.notifyPatient && (
            <TextArea
              id="alert-patient-instruction"
              labelText={intl.formatMessage({
                id: "label.testCatalog.alerts.field.instruction",
              })}
              helperText={intl.formatMessage({
                id: "label.testCatalog.alerts.field.instruction.helper",
              })}
              value={form.patientInstruction || ""}
              rows={3}
              enableCounter
              maxCount={500}
              invalid={instructionMissing}
              invalidText={instructionRequired}
              onChange={(e) => set("patientInstruction", e.target.value)}
            />
          )}
          <Checkbox
            id="recipient-facility"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.facility",
            })}
            helperText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.facility.helper",
            })}
            checked={!!form.notifyReferringFacility}
            onChange={(_e, { checked }) =>
              set("notifyReferringFacility", checked)
            }
          />
          <TextInput
            id="recipient-custom-phone"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.customPhone",
            })}
            value={form.notifyCustomPhone || ""}
            maxLength={20}
            onChange={(e) => set("notifyCustomPhone", e.target.value)}
          />
          <TextInput
            id="recipient-custom-email"
            labelText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.customEmail",
            })}
            value={form.notifyCustomEmail || ""}
            maxLength={100}
            onChange={(e) => set("notifyCustomEmail", e.target.value)}
          />
          <Dropdown
            id="recipient-role"
            titleText={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.roleId",
            })}
            label={intl.formatMessage({
              id: "label.testCatalog.alerts.recipient.rolePlaceholder",
            })}
            items={roles}
            itemToString={(item) => (item ? item.value : "")}
            selectedItem={
              roles.find((r) => String(r.id) === String(form.notifyRoleId)) ||
              null
            }
            onChange={({ selectedItem }) =>
              set("notifyRoleId", selectedItem ? selectedItem.id : "")
            }
          />
        </fieldset>

        <Toggle
          id="alert-ack-required"
          labelText={intl.formatMessage({
            id: "label.testCatalog.alerts.field.ackRequired",
          })}
          labelA={intl.formatMessage({ id: "label.no" })}
          labelB={intl.formatMessage({ id: "label.yes" })}
          toggled={!!form.acknowledgmentRequired}
          onToggle={(checked) => set("acknowledgmentRequired", checked)}
        />

        {stale && (
          <StaleSaveNotice
            testId="alert-rule-stale-save"
            onRefresh={() => {
              onSaved();
              onClose();
            }}
          />
        )}
        {error && (
          <InlineNotification
            kind="error"
            lowContrast
            onCloseButtonClick={() => setError(null)}
            title={intl.formatMessage({ id: "error.title" })}
            subtitle={error}
          />
        )}
      </Stack>
    </Modal>
  );
};

export default AlertRuleModal;
