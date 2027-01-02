import React, { useEffect, useMemo, useState } from "react";
import {
  Button,
  Checkbox,
  InlineNotification,
  Select,
  SelectItem,
  TextArea,
  TextInput,
  Tag,
} from "@carbon/react";
import { useIntl } from "react-intl";
import { formatMicrobiologyEnum } from "./MicrobiologyLabels";
import MicrobiologyService from "./MicrobiologyService";
import { useLabTimestamp } from "./MicrobiologyTime";
import { useOnline } from "./OfflineNotice";

const TARGET_TYPES = ["CASE", "ISOLATE", "SAMPLE_ITEM", "RESULT"];
const METHOD_OPTIONS = ["PHONE", "SMS", "IN_PERSON", "EMAIL"];
const OUTCOME_OPTIONS = ["CONFIRMED", "REACHED_NO_READBACK", "UNABLE_TO_REACH"];

const statusTagType = (status) => {
  if (status === "CLOSED") {
    return "green";
  }
  return status === "ACKNOWLEDGED" ? "blue" : "red";
};

const CriticalCommunicationPanel = ({
  caseId,
  isReadOnly = false,
  sampleItemId,
  specimens = [],
  isolates = [],
  projectedResults = [],
  entryTargetType = "",
  entryTargetId = "",
  service = MicrobiologyService,
  onCaseUpdated,
  onEntryComplete,
}) => {
  const intl = useIntl();
  const labTimestamp = useLabTimestamp();
  const online = useOnline();
  // i18n-keys: microbiology.critical.outcomes.*
  const outcomeLabel = (value) =>
    intl.formatMessage({ id: `microbiology.critical.outcomes.${value}` });
  const [communications, setCommunications] = useState([]);
  const [targetType, setTargetType] = useState("CASE");
  const [targetId, setTargetId] = useState(caseId);
  const [recipient, setRecipient] = useState("");
  const [recipientContact, setRecipientContact] = useState("");
  const [communicationMethod, setCommunicationMethod] = useState("PHONE");
  const [outcome, setOutcome] = useState("");
  const [message, setMessage] = useState("");
  const [followUpNeeded, setFollowUpNeeded] = useState(true);
  const [closingId, setClosingId] = useState("");
  const [resolutionNote, setResolutionNote] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [loadFailed, setLoadFailed] = useState(false);
  const targetLocked = Boolean(entryTargetType && entryTargetId);

  const effectiveTargetType = targetLocked ? entryTargetType : targetType;
  const targetOptions = useMemo(() => {
    if (effectiveTargetType === "ISOLATE") {
      return isolates.map((isolate) => ({
        id: isolate.id,
        label: isolate.isolateLabel,
      }));
    }
    if (effectiveTargetType === "RESULT") {
      return projectedResults;
    }
    if (effectiveTargetType === "SAMPLE_ITEM" && specimens.length > 1) {
      return specimens;
    }
    return [];
  }, [effectiveTargetType, isolates, projectedResults, specimens]);
  const targetLabel = (communication) =>
    specimens.length > 1
      ? { SAMPLE_ITEM: specimens, RESULT: projectedResults }[
          communication.targetType
        ]?.find((option) => option.id === communication.targetId)?.label
      : undefined;
  const defaultTargetId =
    effectiveTargetType === "CASE"
      ? caseId
      : effectiveTargetType === "SAMPLE_ITEM"
        ? sampleItemId || ""
        : targetOptions[0]?.id || "";
  const effectiveTargetId = targetLocked
    ? entryTargetId
    : targetId || defaultTargetId;

  const loadCommunications = () => {
    service
      .getCriticalCommunications(caseId)
      .then((rows) => {
        setLoadFailed(false);
        setCommunications(Array.isArray(rows) ? rows : []);
      })
      .catch(() => {
        setLoadFailed(true);
        setError(intl.formatMessage({ id: "microbiology.case.loadError" }));
      });
  };

  useEffect(() => {
    loadCommunications();
  }, [caseId]);

  const refresh = () => {
    loadCommunications();
    if (onCaseUpdated) {
      onCaseUpdated();
    }
  };

  const logCommunication = () => {
    if (
      !recipient.trim() ||
      !message.trim() ||
      !effectiveTargetId ||
      !outcome
    ) {
      setError(
        intl.formatMessage({ id: "microbiology.critical.outcomeRequired" }),
      );
      return;
    }
    setSaving(true);
    setError("");
    service
      .logCriticalCommunication(caseId, {
        targetType: effectiveTargetType,
        targetId: effectiveTargetId,
        recipient,
        recipientContact,
        communicationMethod,
        outcome,
        message,
        followUpNeeded,
      })
      .then(() => {
        setRecipient("");
        setRecipientContact("");
        setOutcome("");
        setMessage("");
        setFollowUpNeeded(true);
        refresh();
        if (onEntryComplete) {
          onEntryComplete();
        }
      })
      .catch((saveError) => {
        setError(
          saveError?.message ||
            intl.formatMessage({ id: "microbiology.case.error" }),
        );
      })
      .finally(() => setSaving(false));
  };

  const close = (communicationId) => {
    if (!resolutionNote.trim()) {
      setError(
        intl.formatMessage({
          id: "microbiology.critical.followUpNoteRequired",
        }),
      );
      return;
    }
    setSaving(true);
    setError("");
    service
      .closeCriticalCommunication(communicationId, { resolutionNote })
      .then(() => {
        setClosingId("");
        setResolutionNote("");
        refresh();
      })
      .finally(() => setSaving(false));
  };

  return (
    <section
      className="microbiology-card"
      data-testid="microbiology-critical-card"
      aria-labelledby="microbiology-critical-heading"
    >
      <div className="microbiology-card__header">
        <div>
          <h3 id="microbiology-critical-heading">
            {intl.formatMessage({ id: "microbiology.critical.title" })}
          </h3>
          <p className="microbiology-card__hint">
            {intl.formatMessage({ id: "microbiology.critical.callHint" })}
          </p>
        </div>
        <Tag
          type={
            communications.some(
              (item) =>
                item.followUpNeeded && item.acknowledgementStatus !== "CLOSED",
            )
              ? "red"
              : "gray"
          }
        >
          {communications.length}
        </Tag>
      </div>
      <div className="microbiology-card__body">
        {error && (
          <InlineNotification
            kind="error"
            title={intl.formatMessage({ id: "microbiology.case.error" })}
            subtitle={error}
            hideCloseButton
          />
        )}

        {!isReadOnly && (
          <div className="microbiology-form-grid">
            <Select
              id="microbiology-critical-target-type"
              labelText={intl.formatMessage({
                id: "microbiology.critical.target",
              })}
              value={effectiveTargetType}
              disabled={targetLocked}
              onChange={(event) => {
                setTargetType(event.target.value);
                setTargetId("");
              }}
            >
              {TARGET_TYPES.filter(
                (type) =>
                  targetLocked ||
                  ((type !== "RESULT" || projectedResults.length > 0) &&
                    (type !== "ISOLATE" || isolates.length > 0)),
              ).map((type) => (
                <SelectItem
                  key={type}
                  value={type}
                  text={formatMicrobiologyEnum(type, intl)}
                />
              ))}
            </Select>
            {targetOptions.length > 0 ? (
              <Select
                id="microbiology-critical-target-id"
                labelText={intl.formatMessage({
                  id: "microbiology.critical.targetId",
                })}
                value={effectiveTargetId}
                disabled={targetLocked}
                onChange={(event) => setTargetId(event.target.value)}
              >
                {targetOptions.map((option) => (
                  <SelectItem
                    key={option.id}
                    value={option.id}
                    text={option.label}
                  />
                ))}
              </Select>
            ) : ["CASE", "SAMPLE_ITEM"].includes(effectiveTargetType) ? null : (
              <TextInput
                id="microbiology-critical-target-id"
                labelText={intl.formatMessage({
                  id: "microbiology.critical.targetId",
                })}
                value={effectiveTargetId}
                disabled={targetLocked}
                onChange={(event) => setTargetId(event.target.value)}
              />
            )}
            <TextInput
              id="microbiology-critical-recipient"
              labelText={intl.formatMessage({
                id: "microbiology.critical.recipient",
              })}
              value={recipient}
              onChange={(event) => setRecipient(event.target.value)}
            />
            <TextInput
              id="microbiology-critical-recipient-contact"
              labelText={intl.formatMessage({
                id: "microbiology.critical.recipientContact",
              })}
              value={recipientContact}
              onChange={(event) => setRecipientContact(event.target.value)}
            />
            <Select
              id="microbiology-critical-method"
              labelText={intl.formatMessage({
                id: "microbiology.critical.method",
              })}
              value={communicationMethod}
              onChange={(event) => setCommunicationMethod(event.target.value)}
            >
              {METHOD_OPTIONS.map((method) => (
                <SelectItem
                  key={method}
                  value={method}
                  text={formatMicrobiologyEnum(method, intl)}
                />
              ))}
            </Select>
            <Select
              id="microbiology-critical-outcome"
              labelText={intl.formatMessage({
                id: "microbiology.critical.outcome",
              })}
              value={outcome}
              onChange={(event) => {
                setOutcome(event.target.value);
                setFollowUpNeeded(event.target.value !== "CONFIRMED");
              }}
            >
              <SelectItem value="" text="" />
              {OUTCOME_OPTIONS.map((value) => (
                <SelectItem
                  key={value}
                  value={value}
                  text={outcomeLabel(value)}
                />
              ))}
            </Select>
            <div className="microbiology-form-grid__wide">
              <TextArea
                id="microbiology-critical-message"
                labelText={intl.formatMessage({
                  id: "microbiology.critical.message",
                })}
                value={message}
                onChange={(event) => setMessage(event.target.value)}
              />
            </div>
            <Checkbox
              id="microbiology-critical-followup"
              labelText={intl.formatMessage({
                id: "microbiology.critical.followUp",
              })}
              checked={followUpNeeded}
              onChange={(_, state) => setFollowUpNeeded(state.checked)}
            />
            <div>
              <Button
                onClick={logCommunication}
                disabled={saving || isReadOnly || !online}
              >
                {intl.formatMessage({ id: "microbiology.critical.log" })}
              </Button>
            </div>
          </div>
        )}
        <div className="microbiology-critical-list">
          {communications.length === 0
            ? !loadFailed && (
                <p>
                  {intl.formatMessage({ id: "microbiology.critical.none" })}
                </p>
              )
            : communications.map((communication) => (
                <div
                  className="microbiology-critical-row"
                  key={communication.id}
                >
                  <div>
                    <p>
                      <strong>{communication.recipient}</strong>:{" "}
                      {communication.message}
                    </p>
                    <p className="microbiology-list__meta">
                      {formatMicrobiologyEnum(communication.targetType, intl)} ·{" "}
                      {targetLabel(communication)?.concat(" · ")}
                      {formatMicrobiologyEnum(
                        communication.communicationMethod,
                        intl,
                      )}
                      {communication.outcome &&
                        ` · ${outcomeLabel(communication.outcome)}`}
                      {communication.communicatedAt &&
                        ` · ${labTimestamp(communication.communicatedAt)}`}
                    </p>
                    {communication.followUpNeeded && (
                      <Tag
                        type={statusTagType(
                          communication.acknowledgementStatus,
                        )}
                        data-testid="microbiology-critical-status"
                      >
                        {formatMicrobiologyEnum(
                          communication.acknowledgementStatus,
                          intl,
                        )}
                      </Tag>
                    )}
                    {communication.resolutionNote && (
                      <p>{communication.resolutionNote}</p>
                    )}
                    {communication.closedAt && (
                      <p className="microbiology-list__meta">
                        {intl.formatMessage(
                          { id: "microbiology.critical.closedBy" },
                          {
                            user: communication.closedByDisplay,
                            at: labTimestamp(communication.closedAt),
                          },
                        )}
                      </p>
                    )}
                  </div>
                  <div className="microbiology-critical-row__actions">
                    {communication.followUpNeeded &&
                      communication.acknowledgementStatus !== "CLOSED" &&
                      closingId !== communication.id && (
                        <Button
                          kind="secondary"
                          size="sm"
                          onClick={() => setClosingId(communication.id)}
                          disabled={saving || isReadOnly}
                        >
                          {intl.formatMessage({
                            id: "microbiology.critical.resolveFollowUp",
                          })}
                        </Button>
                      )}
                  </div>
                  {closingId === communication.id && (
                    <div className="microbiology-form-grid__wide">
                      <TextArea
                        id={`microbiology-critical-resolution-${communication.id}`}
                        labelText={intl.formatMessage({
                          id: "microbiology.critical.resolution",
                        })}
                        value={resolutionNote}
                        onChange={(event) =>
                          setResolutionNote(event.target.value)
                        }
                      />
                      <Button
                        onClick={() => close(communication.id)}
                        disabled={
                          saving ||
                          isReadOnly ||
                          !online ||
                          !resolutionNote.trim()
                        }
                      >
                        {intl.formatMessage({
                          id: "microbiology.critical.resolveFollowUp",
                        })}
                      </Button>
                    </div>
                  )}
                </div>
              ))}
        </div>
      </div>
    </section>
  );
};

export default CriticalCommunicationPanel;
