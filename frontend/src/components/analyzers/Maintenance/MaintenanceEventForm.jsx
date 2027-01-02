import React, { useEffect, useMemo, useRef, useState } from "react";
import { useIntl } from "react-intl";
import {
  Button,
  ComboBox,
  DatePickerInput,
  FileUploader,
  InlineNotification,
  NumberInput,
  Select,
  SelectItem,
  TextArea,
  TextInput,
} from "@carbon/react";
import { DatePicker } from "../../common/DatePicker";
import { labNow } from "../../utils/labClock";
import {
  attachMaintenanceCertificate,
  createMaintenanceEvent,
  isRefusal,
  searchMaintenanceUsers,
  updateMaintenanceEvent,
} from "../../../services/analyzerMaintenanceService";
import {
  isIsoDay,
  MAINTENANCE_OUTCOMES,
  refusalText,
  toIsoDate,
} from "./maintenanceText";

const MAX_CERTIFICATE_BYTES = 10 * 1024 * 1024;

/** The largest downtime and cost the server stores: numeric(8,2) and numeric(12,2). */
const MAX_DOWNTIME_HOURS = 999999.99;

const MAX_COST = 9999999999.99;

const userName = (user) =>
  user
    ? user.displayName?.trim() ||
      [user.firstName, user.lastName].filter(Boolean).join(" ") ||
      user.loginName ||
      ""
    : "";

const blankToNull = (value) => {
  if (value === null || value === undefined) {
    return null;
  }
  const text = String(value).trim();
  return text === "" ? null : text;
};

const amountOrNull = (value) => {
  const text = blankToNull(value);
  return text === null || Number.isNaN(Number(text)) ? null : Number(text);
};

/**
 * The inline row that logs a maintenance event, edits one that is not yet
 * verified, or logs the correction of a verified one (OGC-1015 FR-B3, FR-B4,
 * FR-B8). The certificate fields are optional until a required check of the
 * instrument is due by certificate validity for the event type: then a
 * Completed event needs a certificate number and a Valid until date (FR-C2).
 * The PDF uploads after the event saves. A
 * correction starts from the verified event's fields, except its notes and its
 * PDF, so only what was wrong needs changing.
 *
 * Props: instruments, types, initial (event or prefill), mode ("new", "edit"
 * or "correction"), onSaved(event, { keepOpen, updated }) where updated says
 * the save changed an event that already existed, onCancel(), and onStale()
 * when the server refuses a save because someone changed the event after it
 * was opened. A save sends the version it started from, so it never silently
 * overwrites another person's change. A certificate refused because the event
 * changed while it uploaded (another certificate attached first) sends the
 * user back to the event rather than to Save, which that change would refuse.
 */
const MaintenanceEventForm = ({
  instruments = [],
  types = [],
  initial = null,
  mode = "new",
  onSaved,
  onCancel,
  onStale,
}) => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const editing = mode === "edit";
  const copied = editing || mode === "correction";
  const [values, setValues] = useState(() => ({
    analyzerId: initial?.analyzerId || "",
    eventTypeId: initial?.eventTypeId || "",
    performedDate: copied ? initial?.performedDate || "" : "",
    performedByUserId: copied ? initial?.performedByUserId || "" : "",
    performedByName: copied ? initial?.performedByName || "" : "",
    vendor: copied ? initial?.vendor || "" : "",
    outcome: copied ? initial?.outcome || "COMPLETED" : "COMPLETED",
    downtimeHours: copied ? (initial?.downtimeHours ?? "") : "",
    cost: copied ? (initial?.cost ?? "") : "",
    partsReplaced: copied ? initial?.partsReplaced || "" : "",
    notes: editing ? initial?.notes || "" : "",
    nextDueDate: copied ? initial?.nextDueDate || "" : "",
    certificateNumber: copied ? initial?.certificateNumber || "" : "",
    certificateIssuer: copied ? initial?.certificateIssuer || "" : "",
  }));
  const [pickedDates, setPickedDates] = useState(() => ({
    performedDate: copied ? initial?.performedDate || "" : "",
    nextDueDate: copied ? initial?.nextDueDate || "" : "",
  }));
  const typedDates = useRef({});
  const [issuerTouched, setIssuerTouched] = useState(
    copied && !!initial?.certificateIssuer,
  );
  const [file, setFile] = useState(null);
  const [fileError, setFileError] = useState("");
  const [showErrors, setShowErrors] = useState(false);
  const [saving, setSaving] = useState(false);
  const [refusal, setRefusal] = useState(null);
  const [savedId, setSavedId] = useState(null);
  const [version, setVersion] = useState(
    editing ? initial?.version || null : null,
  );
  const [userSearch, setUserSearch] = useState("");
  const [users, setUsers] = useState([]);

  useEffect(() => {
    let active = true;
    const timer = setTimeout(() => {
      searchMaintenanceUsers(userSearch, (found) => {
        if (active) setUsers(found);
      });
    }, 250);
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [userSearch]);

  const set = (field, value) =>
    setValues((current) => {
      const next = { ...current, [field]: value };
      if (field === "vendor" && !issuerTouched) {
        next.certificateIssuer = value;
      }
      return next;
    });

  const instrumentItems = useMemo(
    () =>
      instruments
        .filter(
          (instrument) =>
            !instrument.retired ||
            (editing && instrument.id === initial?.analyzerId),
        )
        .map((instrument) => ({
          id: instrument.id,
          text: instrument.kindLabel
            ? `${instrument.name} (${instrument.kindLabel})`
            : instrument.name,
        })),
    [instruments, initial, editing],
  );
  const selectedInstrument =
    instrumentItems.find((item) => item.id === values.analyzerId) || null;
  const userItems = useMemo(() => {
    const items = users.map((user) => ({
      id: String(user.id),
      text: userName(user),
    }));
    if (
      values.performedByUserId &&
      !items.some((item) => item.id === values.performedByUserId)
    ) {
      items.unshift({
        id: values.performedByUserId,
        text: values.performedByName || values.performedByUserId,
      });
    }
    return items;
  }, [users, values.performedByUserId, values.performedByName]);
  const selectedUser =
    userItems.find((item) => item.id === values.performedByUserId) || null;

  const certificateRequired =
    values.outcome === "COMPLETED" &&
    !!values.eventTypeId &&
    (
      instruments.find((instrument) => instrument.id === values.analyzerId)
        ?.certificateTypeIds || []
    ).includes(values.eventTypeId);
  const missing = {
    analyzerId: !values.analyzerId,
    eventTypeId: !values.eventTypeId,
    performedDate: !values.performedDate,
    outcome: !values.outcome,
    certificateNumber: certificateRequired && !values.certificateNumber.trim(),
    nextDueDate: certificateRequired && !values.nextDueDate,
  };
  const today = toIsoDate(labNow());
  const malformed = (field) => !!values[field] && !isIsoDay(values[field]);
  const futureDate =
    !malformed("performedDate") &&
    !!values.performedDate &&
    values.performedDate > today;
  const negativeDowntime =
    blankToNull(values.downtimeHours) !== null &&
    Number(values.downtimeHours) < 0;
  const negativeCost =
    blankToNull(values.cost) !== null && Number(values.cost) < 0;
  const tooMuchDowntime =
    blankToNull(values.downtimeHours) !== null &&
    Number(values.downtimeHours) > MAX_DOWNTIME_HOURS;
  const tooMuchCost =
    blankToNull(values.cost) !== null && Number(values.cost) > MAX_COST;
  const dueBeforePerformed =
    !!values.nextDueDate &&
    !!values.performedDate &&
    values.nextDueDate < values.performedDate;
  const blocked =
    Object.values(missing).some(Boolean) ||
    malformed("performedDate") ||
    malformed("nextDueDate") ||
    futureDate ||
    negativeDowntime ||
    negativeCost ||
    tooMuchDowntime ||
    tooMuchCost ||
    !!fileError;

  const chooseFile = (event) => {
    const chosen = event?.target?.files?.[0] || null;
    if (!chosen) {
      setFile(null);
      setFileError("");
      return;
    }
    const isPdf =
      chosen.type === "application/pdf" ||
      chosen.name.toLowerCase().endsWith(".pdf");
    if (!isPdf) {
      setFileError(t("analyzer.maintenance.error.certificateNotPdf"));
    } else if (chosen.size > MAX_CERTIFICATE_BYTES) {
      setFileError(t("analyzer.maintenance.error.certificateTooLarge"));
    } else {
      setFileError("");
    }
    setFile(chosen);
  };

  const payload = () => ({
    analyzerId: values.analyzerId,
    eventTypeId: values.eventTypeId,
    performedDate: values.performedDate,
    performedByUserId: blankToNull(values.performedByUserId),
    vendor: blankToNull(values.vendor),
    outcome: values.outcome,
    downtimeHours: amountOrNull(values.downtimeHours),
    cost: amountOrNull(values.cost),
    partsReplaced: blankToNull(values.partsReplaced),
    notes: blankToNull(values.notes),
    nextDueDate: blankToNull(values.nextDueDate),
    certificateNumber: blankToNull(values.certificateNumber),
    certificateIssuer: blankToNull(values.certificateIssuer),
    correctsEventId: initial?.correctsEventId || null,
    version,
  });

  const finish = (event, updated) => {
    setVersion(event.version || null);
    if (!file || fileError) {
      setSaving(false);
      onSaved?.(event, { updated });
      return;
    }
    attachMaintenanceCertificate(event.id, file, (attached) => {
      setSaving(false);
      if (isRefusal(attached)) {
        const changed =
          attached?.messageKey ===
          "analyzer.maintenance.error.changedBeforeSave";
        setSavedId(event.id);
        setRefusal({
          title: t("analyzer.maintenance.certificate.notAttached"),
          text: changed
            ? t("analyzer.maintenance.certificate.changedWhileAttaching")
            : `${refusalText(intl, attached)} ${t("analyzer.maintenance.certificate.retry")}`,
        });
        onSaved?.(event, { keepOpen: true, updated });
        return;
      }
      onSaved?.(attached, { updated });
    });
  };

  const save = () => {
    setShowErrors(true);
    setRefusal(null);
    if (blocked || saving) {
      return;
    }
    setSaving(true);
    const targetId = savedId || (editing ? initial.id : null);
    const answer = (response) => {
      if (isRefusal(response)) {
        setSaving(false);
        setRefusal({
          title: t("analyzer.maintenance.error.notSaved"),
          text: refusalText(intl, response),
        });
        if (
          response?.messageKey ===
          "analyzer.maintenance.error.changedBeforeSave"
        ) {
          onStale?.();
        }
        return;
      }
      finish(response, Boolean(targetId));
    };
    if (targetId) {
      updateMaintenanceEvent(targetId, payload(), answer);
    } else {
      createMaintenanceEvent(payload(), answer);
    }
  };

  /**
   * A date field. The field's text is the value saved and checked, so text the
   * picker refuses (2027-13-04) stays and keeps Save blocked. When the picker
   * holds no date the value is the text last typed: the picker clears its date
   * for refused text, and a date it parsed from that text on the way (2028-01-04)
   * is not kept. The picker is given the last date it picked, not the text
   * being typed: an unfinished date passed to it cleared the field under the
   * user's typing.
   */
  const pick = (field, dates) => {
    const picked = dates && dates[0] ? toIsoDate(dates[0]) : "";
    setPickedDates((current) =>
      current[field] === picked ? current : { ...current, [field]: picked },
    );
    set(field, picked || typedDates.current[field] || "");
  };

  const type = (field, text) => {
    typedDates.current[field] = text;
    set(field, text);
  };

  const dateInput = (field, labelId, extra = {}) => (
    <DatePicker
      datePickerType="single"
      dateFormat="Y-m-d"
      value={pickedDates[field]}
      maxDate={extra.maxDate}
      invalid={extra.invalid}
      warn={extra.warn}
      onChange={(dates) => pick(field, dates)}
    >
      <DatePickerInput
        id={`maintenance-${field}`}
        data-testid={`maintenance-${field}`}
        labelText={extra.required ? `${t(labelId)} *` : t(labelId)}
        placeholder="yyyy-mm-dd"
        size="sm"
        invalidText={extra.invalidText}
        warnText={extra.warnText}
        onChange={(event) => type(field, event.target.value)}
      />
    </DatePicker>
  );

  return (
    <div className="maintenance-form" data-testid="maintenance-event-form">
      {mode === "correction" && (
        <p className="maintenance-form__note">
          {t("analyzer.maintenance.correction.note", {
            date: initial?.correctsDate || "",
          })}
        </p>
      )}
      <div className="maintenance-form__row">
        <ComboBox
          id="maintenance-instrument"
          data-testid="maintenance-instrument"
          size="sm"
          titleText={t("label.analyzer.maintenance.form.analyzer")}
          placeholder={t("analyzer.maintenance.form.instrumentPlaceholder")}
          items={instrumentItems}
          itemToString={(item) => (item ? item.text : "")}
          selectedItem={selectedInstrument}
          disabled={mode === "correction"}
          invalid={showErrors && missing.analyzerId}
          invalidText={t("analyzer.maintenance.error.instrumentRequired")}
          onChange={({ selectedItem }) =>
            set("analyzerId", selectedItem ? selectedItem.id : "")
          }
          shouldFilterItem={({ item, inputValue }) =>
            !inputValue ||
            item.text.toLowerCase().includes(inputValue.toLowerCase())
          }
        />
        <Select
          id="maintenance-type"
          data-testid="maintenance-type"
          size="sm"
          labelText={t("label.analyzer.maintenance.form.eventType")}
          value={values.eventTypeId}
          invalid={showErrors && missing.eventTypeId}
          invalidText={t("analyzer.maintenance.error.typeRequired")}
          onChange={(event) => set("eventTypeId", event.target.value)}
        >
          <SelectItem value="" text={t("analyzer.maintenance.form.choose")} />
          {types
            .filter((type) => type.active || type.id === initial?.eventTypeId)
            .map((type) => (
              <SelectItem key={type.id} value={type.id} text={type.label} />
            ))}
        </Select>
        {dateInput(
          "performedDate",
          "label.analyzer.maintenance.form.performedDate",
          {
            maxDate: today,
            invalid:
              (showErrors && missing.performedDate) ||
              malformed("performedDate") ||
              futureDate,
            invalidText: malformed("performedDate")
              ? t("analyzer.maintenance.error.dateInvalid")
              : futureDate
                ? t("analyzer.maintenance.error.dateFuture")
                : t("analyzer.maintenance.error.dateRequired"),
          },
        )}
        <Select
          id="maintenance-outcome"
          data-testid="maintenance-outcome"
          size="sm"
          labelText={t("label.analyzer.maintenance.form.outcome")}
          value={values.outcome}
          onChange={(event) => set("outcome", event.target.value)}
        >
          {MAINTENANCE_OUTCOMES.map((outcome) => (
            <SelectItem
              key={outcome}
              value={outcome}
              text={t(`analyzer.maintenance.outcome.${outcome}`)}
            />
          ))}
        </Select>
        {dateInput("nextDueDate", "analyzer.maintenance.validUntilOrNextDue", {
          required: certificateRequired,
          invalid:
            malformed("nextDueDate") || (showErrors && missing.nextDueDate),
          invalidText: malformed("nextDueDate")
            ? t("analyzer.maintenance.error.dateInvalid")
            : t("analyzer.maintenance.error.validUntilRequired"),
          warn: dueBeforePerformed,
          warnText: t(
            "validation.analyzer.maintenance.validUntilBeforePerformed",
          ),
        })}
      </div>
      <div className="maintenance-form__row">
        <ComboBox
          id="maintenance-performer"
          data-testid="maintenance-performer"
          size="sm"
          titleText={t("label.analyzer.maintenance.form.performedBy")}
          placeholder={t("analyzer.maintenance.form.userPlaceholder")}
          items={userItems}
          itemToString={(item) => (item ? item.text : "")}
          selectedItem={selectedUser}
          onInputChange={(text) => setUserSearch(text || "")}
          onChange={({ selectedItem }) =>
            setValues((current) => ({
              ...current,
              performedByUserId: selectedItem ? selectedItem.id : "",
              performedByName: selectedItem ? selectedItem.text : "",
            }))
          }
        />
        <TextInput
          id="maintenance-vendor"
          data-testid="maintenance-vendor"
          size="sm"
          labelText={t("label.analyzer.maintenance.form.vendor")}
          value={values.vendor}
          maxLength={255}
          onChange={(event) => set("vendor", event.target.value)}
        />
        <NumberInput
          id="maintenance-downtime"
          data-testid="maintenance-downtime"
          size="sm"
          allowEmpty
          min={0}
          step={0.5}
          label={t("label.analyzer.maintenance.form.downtime")}
          value={values.downtimeHours}
          invalid={negativeDowntime || tooMuchDowntime}
          invalidText={t(
            tooMuchDowntime
              ? "validation.analyzer.maintenance.amountTooLarge"
              : "validation.analyzer.maintenance.negativeAmount",
          )}
          onChange={(event, state) =>
            set(
              "downtimeHours",
              state && state.value !== undefined
                ? state.value
                : event.target.value,
            )
          }
        />
        <NumberInput
          id="maintenance-cost"
          data-testid="maintenance-cost"
          size="sm"
          allowEmpty
          min={0}
          step={0.01}
          label={t("label.analyzer.maintenance.form.cost")}
          value={values.cost}
          invalid={negativeCost || tooMuchCost}
          invalidText={t(
            tooMuchCost
              ? "validation.analyzer.maintenance.amountTooLarge"
              : "validation.analyzer.maintenance.negativeAmount",
          )}
          onChange={(event, state) =>
            set(
              "cost",
              state && state.value !== undefined
                ? state.value
                : event.target.value,
            )
          }
        />
        <TextInput
          id="maintenance-parts"
          data-testid="maintenance-parts"
          size="sm"
          labelText={t("label.analyzer.maintenance.form.partsReplaced")}
          value={values.partsReplaced}
          maxLength={500}
          onChange={(event) => set("partsReplaced", event.target.value)}
        />
      </div>
      <TextArea
        id="maintenance-notes"
        data-testid="maintenance-notes"
        labelText={t("label.analyzer.maintenance.form.notes")}
        value={values.notes}
        maxCount={2000}
        rows={2}
        onChange={(event) => set("notes", event.target.value)}
      />
      <fieldset className="maintenance-form__certificate">
        <legend data-testid="maintenance-certificate-legend">
          {certificateRequired
            ? t("analyzer.maintenance.certificate.required")
            : t("analyzer.maintenance.certificate.optional")}
        </legend>
        <div className="maintenance-form__row">
          <TextInput
            id="maintenance-certificate-number"
            data-testid="maintenance-certificate-number"
            size="sm"
            labelText={
              certificateRequired
                ? `${t("analyzer.maintenance.certificateNumber")} *`
                : t("analyzer.maintenance.certificateNumber")
            }
            value={values.certificateNumber}
            invalid={showErrors && missing.certificateNumber}
            invalidText={t(
              "analyzer.maintenance.error.certificateNumberRequired",
            )}
            maxLength={100}
            onChange={(event) => set("certificateNumber", event.target.value)}
          />
          <TextInput
            id="maintenance-certificate-issuer"
            data-testid="maintenance-certificate-issuer"
            size="sm"
            labelText={t("analyzer.maintenance.issuedBy")}
            value={values.certificateIssuer}
            maxLength={255}
            onChange={(event) => {
              setIssuerTouched(true);
              set("certificateIssuer", event.target.value);
            }}
          />
          <div data-testid="maintenance-certificate-file">
            <FileUploader
              labelTitle={t("analyzer.maintenance.certificateFile")}
              labelDescription={
                editing && initial?.certificateFileName
                  ? t("analyzer.maintenance.certificateFile.current", {
                      name: initial.certificateFileName,
                    })
                  : t("analyzer.maintenance.certificateFileHelp")
              }
              buttonLabel={t("analyzer.maintenance.addFile")}
              buttonKind="tertiary"
              size="sm"
              filenameStatus="edit"
              iconDescription={t("analyzer.maintenance.removeFile")}
              accept={[".pdf", "application/pdf"]}
              multiple={false}
              onChange={chooseFile}
              onDelete={() => {
                setFile(null);
                setFileError("");
              }}
            />
            {fileError && (
              <p
                className="maintenance-form__file-error"
                data-testid="maintenance-certificate-file-error"
              >
                {fileError}
              </p>
            )}
          </div>
        </div>
      </fieldset>
      {refusal && (
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          title={refusal.title}
          subtitle={refusal.text}
          data-testid="maintenance-form-refusal"
        />
      )}
      <div className="maintenance-form__actions">
        <Button
          size="sm"
          kind="primary"
          disabled={saving}
          onClick={save}
          data-testid="maintenance-save"
        >
          {t("label.analyzer.maintenance.form.save")}
        </Button>
        <Button
          size="sm"
          kind="ghost"
          disabled={saving}
          onClick={onCancel}
          data-testid="maintenance-cancel"
        >
          {t("label.analyzer.maintenance.form.cancel")}
        </Button>
      </div>
    </div>
  );
};

export default MaintenanceEventForm;
