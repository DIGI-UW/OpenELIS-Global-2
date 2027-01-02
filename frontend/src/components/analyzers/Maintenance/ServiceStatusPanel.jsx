import React, { useCallback, useEffect, useRef, useState } from "react";
import { useIntl } from "react-intl";
import {
  Button,
  DatePickerInput,
  InlineLoading,
  InlineNotification,
  Modal,
  NumberInput,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextArea,
  Tile,
  Toggle,
  Tooltip,
} from "@carbon/react";
import { DatePicker } from "../../common/DatePicker";
import { Add } from "@carbon/icons-react";
import {
  addRequiredCheck,
  deactivateRequiredCheck,
  getServiceStatus,
  returnToService,
  takeOutOfService,
  updateRequiredCheck,
} from "../../../services/instrumentServiceStatusService";
import ServiceStatusTag, { reasonSentence } from "../ServiceStatusTag";
import { isIsoDay, refusalText, toIsoDate } from "./maintenanceText";

const REASON_TAG = {
  certExpired: ["analyzer.service.reasonTag.certificate", "red"],
  checkOverdue: ["analyzer.service.reasonTag.overdue", "red"],
  neverDone: ["analyzer.service.reasonTag.neverDone", "red"],
  checkInProgress: ["analyzer.service.reasonTag.inProgress", "red"],
  checkFailed: ["analyzer.service.reasonTag.failed", "red"],
  manual: ["analyzer.service.reasonTag.manual", "red"],
};

const CHECK_STATE_TAG = {
  CURRENT: ["analyzer.check.state.current", "green"],
  DUE_SOON: ["analyzer.check.state.dueSoon", "warm-gray"],
  OVERDUE: ["analyzer.check.state.overdue", "red"],
  NEVER_DONE: ["analyzer.check.state.neverDone", "red"],
  AWAITING_VERIFICATION: [
    "analyzer.check.state.awaitingVerification",
    "warm-gray",
  ],
  IN_PROGRESS: ["analyzer.check.state.inProgress", "warm-gray"],
  FAILED: ["analyzer.check.state.failed", "red"],
};

const succeeded = (response) =>
  !!response && Array.isArray(response.checks) && !response.statusCode;

const emptyCheck = {
  eventTypeId: "",
  dueBy: "INTERVAL",
  intervalValue: 1,
  intervalUnit: "MONTHS",
  outOfServiceWhenOverdue: false,
  verificationRequired: false,
  firstDueDate: "",
};

/**
 * A button the user may lack the rights for: disabled, with a tooltip that says
 * what is needed, so the panel reads the same for everyone (FRS Access).
 */
const GatedButton = ({ allowed, needs, children, ...props }) => {
  if (allowed) {
    return <Button {...props}>{children}</Button>;
  }
  return (
    <Tooltip label={needs} align="bottom">
      <span className="maintenance-status__gated" tabIndex={0}>
        <Button {...props} disabled>
          {children}
        </Button>
      </span>
    </Tooltip>
  );
};

/**
 * The inline row that adds or edits a required check (OGC-1015 FR-C1).
 *
 * The First due date follows the maintenance event form: the field's text is
 * the value saved and checked, so text the picker refuses (2027-13-45) stays
 * and keeps Save blocked, and the picker is given only the last date it
 * picked, because text still being typed, passed back to it, cleared the
 * field on every key.
 */
const RequiredCheckForm = ({ initial, types, busy, onSave, onCancel }) => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const [check, setCheck] = useState(initial);
  const [tried, setTried] = useState(false);
  const [pickedFirstDue, setPickedFirstDue] = useState(
    initial.firstDueDate || "",
  );
  const typedFirstDue = useRef(initial.firstDueDate || "");
  const set = (field) => (value) =>
    setCheck((current) => ({ ...current, [field]: value }));
  const pickFirstDue = (dates) => {
    const picked = dates && dates[0] ? toIsoDate(dates[0]) : "";
    setPickedFirstDue(picked);
    set("firstDueDate")(picked || typedFirstDue.current);
  };
  const typeFirstDue = (text) => {
    typedFirstDue.current = text.trim();
    set("firstDueDate")(text.trim());
  };
  const typeMissing = !check.eventTypeId;
  const intervalInvalid =
    check.dueBy === "INTERVAL" &&
    !(
      Number.isInteger(Number(check.intervalValue)) &&
      Number(check.intervalValue) >= 1
    );
  const firstDueInvalid = !!check.firstDueDate && !isIsoDay(check.firstDueDate);
  const save = () => {
    setTried(true);
    if (typeMissing || intervalInvalid || firstDueInvalid) {
      return;
    }
    onSave({
      ...check,
      intervalValue:
        check.dueBy === "INTERVAL" ? Number(check.intervalValue) : null,
      intervalUnit: check.dueBy === "INTERVAL" ? check.intervalUnit : null,
      firstDueDate: check.firstDueDate || null,
    });
  };
  return (
    <div className="maintenance-check-form" data-testid="required-check-form">
      <Select
        id="required-check-type"
        data-testid="required-check-type"
        size="sm"
        labelText={`${t("analyzer.check.eventType")} *`}
        value={check.eventTypeId}
        invalid={tried && typeMissing}
        invalidText={t("analyzer.check.typeRequired")}
        onChange={(event) => set("eventTypeId")(event.target.value)}
      >
        <SelectItem value="" text={t("analyzer.check.chooseType")} />
        {types
          .filter((type) => type.active || type.id === initial.eventTypeId)
          .map((type) => (
            <SelectItem key={type.id} value={type.id} text={type.label} />
          ))}
      </Select>
      <RadioButtonGroup
        legendText={t("analyzer.check.dueBy")}
        name="required-check-due-by"
        valueSelected={check.dueBy}
        onChange={(value) => set("dueBy")(value)}
      >
        <RadioButton
          id="required-check-due-interval"
          data-testid="required-check-due-interval"
          value="INTERVAL"
          labelText={t("analyzer.check.interval")}
        />
        <RadioButton
          id="required-check-due-certificate"
          data-testid="required-check-due-certificate"
          value="CERTIFICATE"
          labelText={t("analyzer.check.certificateValidity")}
        />
      </RadioButtonGroup>
      {check.dueBy === "INTERVAL" && (
        <>
          <NumberInput
            id="required-check-interval"
            data-testid="required-check-interval"
            size="sm"
            min={1}
            max={3650}
            step={1}
            label={`${t("analyzer.check.everyN")} *`}
            value={check.intervalValue}
            invalid={tried && intervalInvalid}
            invalidText={t("analyzer.check.intervalRequired")}
            onChange={(event, { value }) => set("intervalValue")(value)}
          />
          <Select
            id="required-check-unit"
            data-testid="required-check-unit"
            size="sm"
            labelText={t("analyzer.check.unit")}
            value={check.intervalUnit}
            onChange={(event) => set("intervalUnit")(event.target.value)}
          >
            <SelectItem value="MONTHS" text={t("analyzer.check.months")} />
            <SelectItem value="DAYS" text={t("analyzer.check.days")} />
          </Select>
        </>
      )}
      <Toggle
        id="required-check-oos"
        data-testid="required-check-oos"
        size="sm"
        labelText={t("analyzer.check.outOfServiceWhenOverdue")}
        labelA={t("label.no")}
        labelB={t("label.yes")}
        toggled={check.outOfServiceWhenOverdue}
        onToggle={(value) => set("outOfServiceWhenOverdue")(value)}
      />
      <Toggle
        id="required-check-verification"
        data-testid="required-check-verification"
        size="sm"
        labelText={t("analyzer.check.verificationRequired")}
        labelA={t("label.no")}
        labelB={t("label.yes")}
        toggled={check.verificationRequired}
        onToggle={(value) => set("verificationRequired")(value)}
      />
      <DatePicker
        datePickerType="single"
        dateFormat="Y-m-d"
        value={pickedFirstDue}
        invalid={tried && firstDueInvalid}
        onChange={pickFirstDue}
      >
        <DatePickerInput
          id="required-check-first-due"
          data-testid="required-check-first-due"
          size="sm"
          labelText={t("analyzer.check.firstDue")}
          helperText={t("analyzer.check.firstDueHelp")}
          placeholder="yyyy-mm-dd"
          invalid={tried && firstDueInvalid}
          invalidText={t("analyzer.check.error.dateInvalid")}
          onChange={(event) => typeFirstDue(event.target.value)}
        />
      </DatePicker>
      <div className="maintenance-check-form__actions">
        <Button
          size="sm"
          kind="primary"
          disabled={busy}
          onClick={save}
          data-testid="required-check-save"
        >
          {t("label.button.save")}
        </Button>
        <Button
          size="sm"
          kind="ghost"
          disabled={busy}
          onClick={onCancel}
          data-testid="required-check-cancel"
        >
          {t("label.button.cancel")}
        </Button>
      </div>
    </div>
  );
};

/**
 * The status panel of one instrument (OGC-1015 FR-D4): its service status with
 * every reason that stands, Take out of service and Return to service, and its
 * required checks with their states. Everything shown comes from the server's
 * one evaluator; nothing is derived here.
 *
 * Props: analyzerId, types (event types), canSetStatus, canManage,
 * reloadToken (changes when the log changed), onChanged (after a change here),
 * onOpenEvent(eventId).
 */
const ServiceStatusPanel = ({
  analyzerId,
  types,
  canSetStatus,
  canManage,
  reloadToken,
  onChanged,
  onOpenEvent,
}) => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const [view, setView] = useState(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState(null);
  const [askNote, setAskNote] = useState(false);
  const [note, setNote] = useState("");
  const [noteTried, setNoteTried] = useState(false);
  const [checkForm, setCheckForm] = useState(null);
  const [confirmDeactivate, setConfirmDeactivate] = useState(null);
  const [justReturned, setJustReturned] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    getServiceStatus(
      analyzerId,
      (response) => {
        setLoadFailed(response === null);
        setView(response);
      },
      controller.signal,
    );
    return () => controller.abort();
  }, [analyzerId, reloadToken]);

  const answer = useCallback(
    (success) => (response) => {
      setBusy(false);
      if (!succeeded(response)) {
        setNotice({ kind: "error", text: refusalText(intl, response) });
        if (onChanged) {
          onChanged();
        }
        return false;
      }
      setView(response);
      const text = success ? success(response) : null;
      setNotice(text ? { kind: "success", text } : null);
      if (onChanged) {
        onChanged();
      }
      return true;
    },
    [intl, onChanged],
  );

  if (loadFailed) {
    return (
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title={t("analyzer.service.loadFailed")}
        data-testid="service-status-load-failed"
      />
    );
  }
  if (!view) {
    return <InlineLoading description={t("analyzer.service.loading")} />;
  }

  const needsSetStatus = t("analyzer.service.needsSetStatus");
  const needsManage = t("analyzer.check.needsManage");
  const manual = view.manualRemoval;

  const takeOut = () => {
    setNoteTried(true);
    if (!note.trim()) {
      return;
    }
    setBusy(true);
    setJustReturned(false);
    takeOutOfService(analyzerId, note.trim(), (response) => {
      if (
        answer(() => t("analyzer.service.takenOut", { name: view.name }))(
          response,
        )
      ) {
        setAskNote(false);
        setNote("");
        setNoteTried(false);
      }
    });
  };

  const bringBack = () => {
    setBusy(true);
    returnToService(analyzerId, (response) => {
      const done = answer((result) =>
        result.status === "IN_SERVICE"
          ? t("analyzer.service.returned", { name: view.name })
          : null,
      )(response);
      setJustReturned(done && response.status !== "IN_SERVICE");
    });
  };

  const saveCheck = (payload) => {
    setBusy(true);
    const done = (response) => {
      if (answer(null)(response)) {
        setCheckForm(null);
      }
    };
    if (checkForm.mode === "edit") {
      updateRequiredCheck(analyzerId, checkForm.check.id, payload, done);
    } else {
      addRequiredCheck(analyzerId, payload, done);
    }
  };

  const deactivate = () => {
    const check = confirmDeactivate;
    setConfirmDeactivate(null);
    setBusy(true);
    deactivateRequiredCheck(analyzerId, check.id, answer(null));
  };

  const dueByText = (check) => {
    if (check.dueBy === "CERTIFICATE") {
      return t("analyzer.check.certificateValidity");
    }
    return check.intervalUnit === "DAYS"
      ? t("analyzer.check.everyDays", { count: check.intervalValue })
      : t("analyzer.check.everyMonths", { count: check.intervalValue });
  };

  return (
    <div className="maintenance-status" data-testid="service-status-panel">
      <Tile className="maintenance-status__head">
        <div className="maintenance-status__title">
          <h4 data-testid="service-status-name">{view.name}</h4>
          <ServiceStatusTag status={view.status} testId="service-status-tag" />
        </div>
        {notice && (
          <InlineNotification
            kind={notice.kind}
            lowContrast
            title={notice.text}
            onCloseButtonClick={() => setNotice(null)}
            data-testid="service-status-notice"
          />
        )}
        {view.reasons.length === 0 && (
          <p
            className="maintenance-status__none"
            data-testid="service-status-no-reason"
          >
            {t("analyzer.service.noReason")}
          </p>
        )}
        {view.reasons.length > 0 && (
          <ul
            className="maintenance-status__reasons"
            data-testid="service-status-reasons"
          >
            {view.reasons.map((reason, index) => {
              const [labelId, type] = REASON_TAG[reason.code] || [
                "analyzer.service.reasonTag.manual",
                "red",
              ];
              return (
                <li
                  key={`${reason.code}-${reason.checkId || reason.eventId || index}`}
                  data-testid={`service-status-reason-${reason.code}`}
                >
                  <Tag size="sm" type={type}>
                    {t(labelId)}
                  </Tag>
                  <span>{reasonSentence(intl, reason)}</span>
                  {reason.eventId && onOpenEvent && (
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() => onOpenEvent(reason.eventId)}
                      data-testid={`service-status-open-event-${reason.eventId}`}
                    >
                      {t("analyzer.service.openEvent")}
                    </Button>
                  )}
                </li>
              );
            })}
          </ul>
        )}
        {justReturned && view.reasons.length > 0 && (
          <InlineNotification
            kind="warning"
            lowContrast
            hideCloseButton
            title={t("analyzer.service.stillOut", {
              reason: reasonSentence(intl, view.reasons[0]),
            })}
            data-testid="service-status-still-out"
          />
        )}
        <div className="maintenance-status__actions">
          {!manual && !askNote && (
            <GatedButton
              allowed={canSetStatus}
              needs={needsSetStatus}
              size="sm"
              kind="danger--tertiary"
              disabled={busy}
              onClick={() => {
                setAskNote(true);
                setJustReturned(false);
              }}
              data-testid="service-status-take-out"
            >
              {t("analyzer.service.takeOut")}
            </GatedButton>
          )}
          {manual && (
            <GatedButton
              allowed={canSetStatus}
              needs={needsSetStatus}
              size="sm"
              kind="tertiary"
              disabled={busy}
              onClick={bringBack}
              data-testid="service-status-return"
            >
              {t("analyzer.service.return")}
            </GatedButton>
          )}
        </div>
        {askNote && (
          <div className="maintenance-status__note">
            <TextArea
              id="service-status-note"
              data-testid="service-status-note"
              rows={2}
              maxCount={1000}
              enableCounter
              labelText={t("analyzer.service.takeOutNote")}
              helperText={t("analyzer.service.takeOutHelp")}
              value={note}
              invalid={noteTried && !note.trim()}
              invalidText={t("analyzer.service.noteRequired")}
              onChange={(event) => setNote(event.target.value)}
            />
            <div className="maintenance-status__actions">
              <Button
                size="sm"
                kind="danger"
                disabled={busy}
                onClick={takeOut}
                data-testid="service-status-take-out-confirm"
              >
                {t("analyzer.service.takeOut")}
              </Button>
              <Button
                size="sm"
                kind="ghost"
                disabled={busy}
                onClick={() => {
                  setAskNote(false);
                  setNote("");
                  setNoteTried(false);
                }}
                data-testid="service-status-take-out-cancel"
              >
                {t("label.button.cancel")}
              </Button>
            </div>
          </div>
        )}
      </Tile>
      <Tile className="maintenance-status__checks">
        <div className="maintenance-status__title">
          <h5>{t("analyzer.check.title")}</h5>
          <span className="maintenance-status__help">
            {t("analyzer.check.help")}
          </span>
          <GatedButton
            allowed={canManage}
            needs={needsManage}
            size="sm"
            kind="ghost"
            renderIcon={Add}
            disabled={busy || !!checkForm}
            onClick={() => setCheckForm({ mode: "new", check: emptyCheck })}
            data-testid="required-check-add"
          >
            {t("analyzer.check.add")}
          </GatedButton>
        </div>
        <Table size="sm" data-testid="required-checks-table">
          <TableHead>
            <TableRow>
              <TableHeader>{t("analyzer.check.eventType")}</TableHeader>
              <TableHeader>{t("analyzer.check.dueBy")}</TableHeader>
              <TableHeader>
                {t("analyzer.check.outOfServiceWhenOverdue")}
              </TableHeader>
              <TableHeader>
                {t("analyzer.check.verificationRequired")}
              </TableHeader>
              <TableHeader>{t("analyzer.check.nextDue")}</TableHeader>
              <TableHeader>{t("analyzer.check.state")}</TableHeader>
              <TableHeader>
                <span className="cds--visually-hidden">
                  {t("analyzer.check.actions")}
                </span>
              </TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {checkForm && checkForm.mode === "new" && (
              <TableRow>
                <TableCell colSpan={7}>
                  <RequiredCheckForm
                    initial={checkForm.check}
                    types={types}
                    busy={busy}
                    onSave={saveCheck}
                    onCancel={() => setCheckForm(null)}
                  />
                </TableCell>
              </TableRow>
            )}
            {view.checks.length === 0 && !checkForm && (
              <TableRow>
                <TableCell colSpan={7} data-testid="required-checks-empty">
                  {t("analyzer.check.empty")}
                </TableCell>
              </TableRow>
            )}
            {view.checks.map((check) => {
              const [stateId, stateType] = CHECK_STATE_TAG[check.state] || [
                "analyzer.check.state.current",
                "gray",
              ];
              if (
                checkForm &&
                checkForm.mode === "edit" &&
                checkForm.check.id === check.id
              ) {
                return (
                  <TableRow key={check.id}>
                    <TableCell colSpan={7}>
                      <RequiredCheckForm
                        initial={{
                          eventTypeId: check.eventTypeId,
                          dueBy: check.dueBy,
                          intervalValue: check.intervalValue || 1,
                          intervalUnit: check.intervalUnit || "MONTHS",
                          outOfServiceWhenOverdue:
                            check.outOfServiceWhenOverdue,
                          verificationRequired: check.verificationRequired,
                          firstDueDate: check.firstDueDate || "",
                        }}
                        types={types}
                        busy={busy}
                        onSave={saveCheck}
                        onCancel={() => setCheckForm(null)}
                      />
                    </TableCell>
                  </TableRow>
                );
              }
              return (
                <TableRow
                  key={check.id}
                  data-testid={`required-check-${check.id}`}
                >
                  <TableCell>{check.eventTypeLabel}</TableCell>
                  <TableCell>{dueByText(check)}</TableCell>
                  <TableCell>
                    {check.outOfServiceWhenOverdue
                      ? t("label.yes")
                      : t("label.no")}
                  </TableCell>
                  <TableCell>
                    {check.verificationRequired
                      ? t("label.yes")
                      : t("label.no")}
                  </TableCell>
                  <TableCell
                    data-testid={`required-check-next-due-${check.id}`}
                  >
                    {check.nextDueDate || "-"}
                  </TableCell>
                  <TableCell>
                    <Tag
                      size="sm"
                      type={stateType}
                      data-testid={`required-check-state-${check.id}`}
                    >
                      {t(stateId)}
                    </Tag>
                  </TableCell>
                  <TableCell className="maintenance-status__row-actions">
                    <GatedButton
                      allowed={canManage}
                      needs={needsManage}
                      size="sm"
                      kind="ghost"
                      disabled={busy || !!checkForm}
                      onClick={() => setCheckForm({ mode: "edit", check })}
                      data-testid={`required-check-edit-${check.id}`}
                    >
                      {t("label.button.edit")}
                    </GatedButton>
                    <GatedButton
                      allowed={canManage}
                      needs={needsManage}
                      size="sm"
                      kind="ghost"
                      disabled={busy || !!checkForm}
                      onClick={() => setConfirmDeactivate(check)}
                      data-testid={`required-check-deactivate-${check.id}`}
                    >
                      {t("analyzer.check.deactivate")}
                    </GatedButton>
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </Tile>
      <Modal
        open={!!confirmDeactivate}
        danger
        size="sm"
        modalHeading={t("analyzer.check.deactivateTitle")}
        primaryButtonText={t("analyzer.check.deactivate")}
        secondaryButtonText={t("label.button.cancel")}
        onRequestClose={() => setConfirmDeactivate(null)}
        onRequestSubmit={deactivate}
        data-testid="required-check-deactivate-modal"
      >
        <p>
          {confirmDeactivate &&
            t("analyzer.check.deactivateBody", {
              type: confirmDeactivate.eventTypeLabel,
            })}
        </p>
      </Modal>
    </div>
  );
};

export default ServiceStatusPanel;
