import {
  labDateTimeInput as localTime,
  labInputInstant,
  useLabTimestamp,
  labTimeZone,
} from "./MicrobiologyTime";
import ContainerLabelButton from "./ContainerLabelButton";
import OrganismPicker, { OrganismName } from "./OrganismPicker";
import { RequiredMarker, requiredProps } from "../common/RequiredMarker";
import React, { useEffect, useRef, useState } from "react";
import { useIntl } from "react-intl";
import {
  Accordion,
  AccordionItem,
  Button,
  ComboBox,
  Grid,
  Column,
  InlineLoading,
  InlineNotification,
  Link,
  Modal,
  Select,
  SelectItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextArea,
  TextInput,
  Tile,
} from "@carbon/react";
import ReferralStatusTag from "../order/steps/referOut/referralStatusTag";
import OrderReferOutForm from "../order/steps/referOut/OrderReferOutForm";
import { MODAL_FIRST_FIELD, useReturnFocus } from "./returnFocus";
import OfflineNotice, { useOnline } from "./OfflineNotice";
import { nceLink } from "./nceLink";
import { serverUnreachable } from "../utils/requestOutcome";
import PerformingLabFields, { performingLab } from "./PerformingLabFields";

const REFERRING_METHODS = ["DISK", "MIC"];
const REFERRING_INTERPRETATIONS = [
  "SUSCEPTIBLE",
  "SUSCEPTIBLE_DOSE_DEPENDENT",
  "INTERMEDIATE",
  "RESISTANT",
];
const emptyReferringRow = {
  antibioticId: "",
  method: "",
  rawValue: "",
  interpretation: "",
  standard: "",
};

const labels = {
  referred: "label.results.history.event.REFERRAL",
  reportNce: "nce.button.reportNce",
  "comparison.site": "reporting.field.referringLab",
  "comparison.cphl": "label.locations.thisLab.title",
  "comparison.notTested": "microbiology.m6.notTested",
  unreachable: "microbiology.case.serverUnreachable",

  title: "microbiology.case.isolates",
  gramStain: "microbiology.isolate.gramStain",
  colonyMorphology: "microbiology.isolate.colonyMorphology",
  organismId: "microbiology.isolate.organism",
  identificationMethod: "microbiology.isolate.identificationMethod",
  confidence: "microbiology.isolate.identificationConfidence",
  reason: "microbiology.isolate.reason",
  reidentificationReason: "microbiology.isolate.identificationReason",
  identify: "microbiology.isolate.identify",
  reidentify: "microbiology.isolate.reidentify",
  history: "microbiology.isolate.identificationHistory",
  save: "label.button.save",
  cancel: "label.button.cancel",
  loading: "common.loading",
  empty: "microbiology.case.isolates.empty",
  notAvailable: "not.available",
  SIGNIFICANT: "microbiology.isolate.significant",
  CONTAMINANT: "microbiology.isolate.contaminant",
  NORMAL_FLORA: "microbiology.isolate.normalFlora",
  UNKNOWN: "microbiology.isolate.unknown",
  PRELIMINARY: "microbiology.enum.PRELIMINARY",
  FINAL: "microbiology.enum.FINAL",
  PENDING: "microbiology.isolate.pending",
};

function IsolateAction({
  action,
  options,
  cultures,
  saving,
  error,
  amendmentOpen,
  referringOrganizationId,
  referring,
  onSave,
  onClose,
}) {
  const intl = useIntl();
  const online = useOnline();
  useReturnFocus();
  const t = (key, values) =>
    intl.formatMessage(
      { id: labels[key] || `microbiology.isolateWorkspace.${key}` },
      values,
    );
  const isolate = action.isolate;
  const methods =
    isolate?.method && !options.methods.some((m) => m.value === isolate.method)
      ? [...options.methods, { id: isolate.method, value: isolate.method }]
      : options.methods;
  const [draft, setDraft] = useState(() => ({
    cultureId: action.cultureId || "",
    gramStain: "",
    colonyMorphology: "",
    significance: isolate?.significance || "UNKNOWN",
    organismId: isolate?.organismId || "",
    identificationStatus: isolate?.status === "FINAL" ? "FINAL" : "PRELIMINARY",
    identificationMethod:
      methods.find((m) => m.value === isolate?.method)?.id || "",
    confidence: isolate?.confidence ?? "",
    identifiedAt: localTime(),
    reason: "",
    version: isolate?.version || "",
    purpose: "LABEL",
    sampleTypeId:
      options.sampleTypes.length === 1 ? options.sampleTypes[0].id : "",
    originalSpecimenTypeId: isolate?.originalSpecimenTypeId || "",
    sendingOrganizationId:
      isolate?.sendingOrganizationId || referringOrganizationId || "",
    reportedOrganismId: isolate?.reportedOrganismId || "",
    reportedOrganismText: isolate?.reportedOrganismText || "",
    reportedIdentificationMethod: referring?.identificationMethod || "",
    reportedPerformer: referring?.performer || "",
    referringAst: (referring?.agents || []).map((agent) => ({
      antibioticId: agent.antibioticId,
      method: agent.method || "",
      rawValue: agent.rawValue ?? "",
      interpretation: agent.interpretation,
      standard: agent.standard || "",
    })),
    sampleItemId: "",
    testId: "",
    ...performingLab(isolate?.performingLab),
  }));
  const set = (key, value) => setDraft((old) => ({ ...old, [key]: value }));
  const setRow = (index, key, value) =>
    setDraft((old) => ({
      ...old,
      referringAst: old.referringAst.map((row, at) =>
        at === index ? { ...row, [key]: value } : row,
      ),
    }));
  const referringRows = draft.referringAst;
  const referringValid =
    referringRows.length > 0 &&
    referringRows.every(
      (row) =>
        row.antibioticId &&
        row.interpretation &&
        (row.rawValue === "" ||
          (Number.isFinite(Number(row.rawValue)) && Number(row.rawValue) >= 0)),
    ) &&
    new Set(referringRows.map((row) => row.antibioticId)).size ===
      referringRows.length;
  const input = (key, type = "text") => (
    <TextInput
      id={`isolate-${key}`}
      key={key}
      labelText={t(key)}
      type={type}
      value={draft[key]}
      maxLength={255}
      onChange={(e) => set(key, e.target.value)}
    />
  );
  const select = (key, choices) => (
    <Select
      id={`isolate-${key}`}
      key={key}
      labelText={t(key)}
      value={draft[key]}
      onChange={(e) => {
        const value = e.target.value;
        setDraft((old) => ({
          ...old,
          [key]: value,
          ...(key === "sampleTypeId" || key === "sampleItemId"
            ? { testId: "" }
            : {}),
        }));
      }}
    >
      <SelectItem value="" text={t("choose")} />
      {choices.map((choice) => (
        <SelectItem key={choice.id} value={choice.id} text={choice.value} />
      ))}
    </Select>
  );
  const combo = (key, choices) => (
    <ComboBox
      id={`isolate-${key}`}
      key={key}
      titleText={t(key)}
      items={choices}
      itemToString={(item) => item?.value || ""}
      selectedItem={choices.find((choice) => choice.id === draft[key]) || null}
      shouldFilterItem={({ item, inputValue }) =>
        item.value.toLowerCase().includes((inputValue || "").toLowerCase())
      }
      onChange={({ selectedItem }) => set(key, selectedItem?.id || "")}
    />
  );
  const organism = (key) => (
    <OrganismPicker
      id={`isolate-${key}`}
      key={key}
      titleText={t(key)}
      value={draft[key]}
      onChange={(id) => set(key, id)}
    />
  );
  const needsSample =
    isolate &&
    !isolate.sampleItemId &&
    ["sample-item", "test", "referral"].includes(action.kind);
  const specimenType = isolate?.sampleItemId
    ? options.sources.find((s) => s.id === isolate.sampleItemId)?.sampleTypeId
    : action.kind === "specimen-referral"
      ? options.sources.find((s) => s.id === draft.sampleItemId)?.sampleTypeId
      : draft.sampleTypeId;
  const tests = options.tests
    .filter((test) => test.sampleTypeIds.includes(specimenType))
    .map((test) => ({ id: test.id, value: test.name }));
  const isIdentification = ["identify", "reidentify"].includes(action.kind);
  const reasonRequired =
    ["reidentify", "acknowledge"].includes(action.kind) ||
    (action.kind === "identify" && !!amendmentOpen);
  const valid =
    action.kind === "pick"
      ? !!draft.cultureId
      : isIdentification
        ? !!draft.organismId &&
          !!draft.identificationMethod &&
          !!draft.identifiedAt &&
          (draft.confidence === "" ||
            (Number.isFinite(Number(draft.confidence)) &&
              Number(draft.confidence) >= 0 &&
              Number(draft.confidence) <= 100)) &&
          (!reasonRequired || !!draft.reason.trim())
        : action.kind === "referring-ast"
          ? referringValid
          : action.kind === "received-origin"
            ? !!draft.originalSpecimenTypeId &&
              !!draft.sendingOrganizationId &&
              (!!draft.reportedOrganismId ||
                !!draft.reportedOrganismText.trim())
            : action.kind === "acknowledge"
              ? !!draft.reason.trim()
              : action.kind === "sample-item"
                ? !needsSample || !!draft.sampleTypeId
                : action.kind === "test"
                  ? !!draft.testId && (!needsSample || !!draft.sampleTypeId)
                  : !!draft.testId &&
                    (action.kind !== "specimen-referral" ||
                      !!draft.sampleItemId) &&
                    (!needsSample || !!draft.sampleTypeId);
  const submit = () =>
    onSave(
      action.kind === "referring-ast"
        ? {
            referringAst: referringRows.map((row) => ({
              antibioticId: row.antibioticId,
              method: row.method || null,
              rawValue: row.rawValue === "" ? null : Number(row.rawValue),
              interpretation: row.interpretation,
              standard: row.standard.trim() || null,
            })),
          }
        : {
            ...draft,
            confidence:
              draft.confidence === "" ? null : Number(draft.confidence),
            identifiedAt: isIdentification
              ? labInputInstant(draft.identifiedAt)
              : null,
          },
    );
  const referral = ["referral", "specimen-referral"].includes(action.kind);
  return (
    <Modal
      open
      modalHeading={t(action.kind)}
      closeButtonLabel={intl.formatMessage({ id: "label.button.close" })}
      passiveModal={referral}
      primaryButtonText={t("save")}
      secondaryButtonText={t("cancel")}
      primaryButtonDisabled={!valid || saving || !online}
      selectorPrimaryFocus={MODAL_FIRST_FIELD}
      onRequestSubmit={submit}
      onRequestClose={() => {
        if (!saving) onClose();
      }}
      preventCloseOnClickOutside
    >
      <Stack gap={5}>
        <OfflineNotice />
        {error && (
          <InlineNotification kind="error" title={t(error)} hideCloseButton />
        )}
        {action.kind === "pick" && (
          <>
            {select(
              "cultureId",
              cultures
                .filter(
                  (c) =>
                    !c.receivedIsolate &&
                    c.outcome === "GROWTH" &&
                    c.sourceSampleItemId,
                )
                .map((c) => ({ id: c.id, value: c.containerIdentifier })),
            )}
            {input("gramStain")}
            {input("colonyMorphology")}
            {select(
              "significance",
              [
                "SIGNIFICANT",
                "CONTAMINANT",
                "COLONIZER",
                "NORMAL_FLORA",
                "UNKNOWN",
              ].map((id) => ({ id, value: t(id) })),
            )}
          </>
        )}
        {isIdentification && (
          <>
            {organism("organismId")}
            {select("identificationMethod", methods)}
            {select(
              "identificationStatus",
              ["PRELIMINARY", "FINAL"].map((id) => ({ id, value: t(id) })),
            )}
            {input("identifiedAt", "datetime-local")}
            {input("confidence", "number")}
            {select(
              "significance",
              [
                "SIGNIFICANT",
                "CONTAMINANT",
                "COLONIZER",
                "NORMAL_FLORA",
                "UNKNOWN",
              ].map((id) => ({ id, value: t(id) })),
            )}
            <PerformingLabFields
              id="isolate"
              labs={options.referralOrganizations}
              value={draft}
              onChange={(lab) => setDraft((old) => ({ ...old, ...lab }))}
            />
          </>
        )}
        {["identify", "reidentify", "acknowledge"].includes(action.kind) && (
          <TextArea
            id="isolate-reason"
            labelText={
              <>
                {t(
                  action.kind === "reidentify"
                    ? "reidentificationReason"
                    : "reason",
                )}
                <RequiredMarker required={reasonRequired} />
              </>
            }
            {...requiredProps(reasonRequired)}
            maxLength={2000}
            value={draft.reason}
            onChange={(e) => set("reason", e.target.value)}
          />
        )}
        {action.kind === "received-origin" && (
          <>
            {combo(
              "originalSpecimenTypeId",
              options.originalSpecimenTypes || [],
            )}
            {combo("sendingOrganizationId", options.organizations)}
            {organism("reportedOrganismId")}
            {input("reportedOrganismText")}
            {input("reportedIdentificationMethod")}
            {input("reportedPerformer")}
          </>
        )}
        {action.kind === "referring-ast" && (
          <>
            {referringRows.map((row, index) => {
              const agents = options.antibiotics || [];
              const agent = agents.find((a) => a.id === row.antibioticId);
              return (
                <Stack gap={3} key={index}>
                  <ComboBox
                    id={`referring-agent-${index}`}
                    titleText={t("referringAgent")}
                    items={agents}
                    itemToString={(item) => item?.value || ""}
                    selectedItem={agent || null}
                    onChange={({ selectedItem }) =>
                      setRow(index, "antibioticId", selectedItem?.id || "")
                    }
                  />
                  <Select
                    id={`referring-method-${index}`}
                    labelText={t("referringMethod")}
                    value={row.method}
                    onChange={(e) => setRow(index, "method", e.target.value)}
                  >
                    <SelectItem value="" text={t("choose")} />
                    {REFERRING_METHODS.map((method) => (
                      <SelectItem
                        key={method}
                        value={method}
                        text={t(`referringMethod.${method}`)}
                      />
                    ))}
                  </Select>
                  <TextInput
                    id={`referring-value-${index}`}
                    labelText={t("referringValue")}
                    type="number"
                    min="0"
                    value={row.rawValue}
                    onChange={(e) => setRow(index, "rawValue", e.target.value)}
                  />
                  <Select
                    id={`referring-interpretation-${index}`}
                    labelText={t("referringInterpretation")}
                    value={row.interpretation}
                    onChange={(e) =>
                      setRow(index, "interpretation", e.target.value)
                    }
                  >
                    <SelectItem value="" text={t("choose")} />
                    {REFERRING_INTERPRETATIONS.map((value) => (
                      <SelectItem
                        key={value}
                        value={value}
                        text={intl.formatMessage({
                          id: `microbiology.m6.interpretation.${value}`,
                        })}
                      />
                    ))}
                  </Select>
                  <TextInput
                    id={`referring-standard-${index}`}
                    labelText={t("referringStandard")}
                    maxLength={100}
                    value={row.standard}
                    onChange={(e) => setRow(index, "standard", e.target.value)}
                  />
                  <Button
                    kind="ghost"
                    size="sm"
                    onClick={() =>
                      set(
                        "referringAst",
                        referringRows.filter((_, at) => at !== index),
                      )
                    }
                  >
                    {t("removeReferringAgent", {
                      agent: agent?.value || index + 1,
                    })}
                  </Button>
                </Stack>
              );
            })}
            <Button
              kind="tertiary"
              size="sm"
              onClick={() =>
                set("referringAst", [
                  ...referringRows,
                  { ...emptyReferringRow },
                ])
              }
            >
              {t("addReferringAgent")}
            </Button>
          </>
        )}
        {needsSample && select("sampleTypeId", options.sampleTypes)}
        {action.kind === "sample-item" &&
          select(
            "purpose",
            ["LABEL", "REFERRAL", "TESTING"].map((id) => ({
              id,
              value: t(`purpose.${id}`),
            })),
          )}
        {action.kind === "specimen-referral" &&
          select("sampleItemId", options.sources)}
        {["test", "referral", "specimen-referral"].includes(action.kind) &&
          select("testId", tests)}
        {referral && (
          <OrderReferOutForm
            referralOrganizations={options.referralOrganizations}
            referralReasons={options.reasons}
            isSaving={saving || !valid}
            onCancel={onClose}
            onSave={(values) => onSave({ ...draft, referral: values })}
          />
        )}
      </Stack>
    </Modal>
  );
}

export default function CaseIsolateWorkspace({
  detail,
  service,
  initialCultureId = "",
  renderNotes,
  onChanged,
  onClosePick,
  onLogCritical,
}) {
  const intl = useIntl();
  const date = useLabTimestamp();
  const t = (key, values) =>
    intl.formatMessage(
      { id: labels[key] || `microbiology.isolateWorkspace.${key}` },
      values,
    );
  const interpretation = (value) =>
    intl.formatMessage({ id: `microbiology.enum.${value}` });
  const reading = (value, method) =>
    !value
      ? t("comparison.notTested")
      : method
        ? t("comparison.reading", {
            value: interpretation(value),
            method: t(`referringMethod.${method === "ZONE" ? "DISK" : method}`),
          })
        : interpretation(value);
  const [data, setData] = useState(null);
  const [options, setOptions] = useState(null);
  const [cultures, setCultures] = useState([]);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const [action, setAction] = useState(
    initialCultureId ? { kind: "pick", cultureId: initialCultureId } : null,
  );
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    let alive = true;
    setData(null);
    setError("");
    Promise.all([
      service.getIsolates(detail.id),
      service.getIsolateOptions(detail.id),
      service.getCultures(detail.id),
    ])
      .then(([workspace, choices, rows]) => {
        if (alive) {
          setData(workspace);
          setOptions(choices);
          setCultures(rows);
        }
      })
      .catch(() => {
        if (alive) setError("loadError");
      });
    return () => {
      alive = false;
      mounted.current = false;
    };
  }, [detail.id, detail.labUnitId, service]);
  const close = () => {
    setAction(null);
    onClosePick?.();
  };
  const referringFor = (isolate) => data?.referringResults?.[isolate.id];
  const open = (kind, isolate) => {
    setError("");
    setAction({ kind, isolate });
  };
  const save = async (body) => {
    if (saving) return;
    setSaving(true);
    setError("");
    try {
      const updated =
        action.kind === "pick"
          ? await service.pickIsolate(detail.id, body)
          : action.kind === "specimen-referral"
            ? await service.referSpecimen(detail.id, body)
            : await service.isolateAction(
                detail.id,
                action.isolate.id,
                action.kind,
                body,
              );
      if (!mounted.current) return;
      setData(updated);
      close();
      onChanged?.();
      try {
        const choices = await service.getIsolateOptions(detail.id);
        if (mounted.current) setOptions(choices);
      } catch {
        if (mounted.current) setError("loadError");
      }
    } catch (failure) {
      if (!mounted.current) return;
      const code = failure.response?.message;
      setError(
        intl.messages[`microbiology.isolateWorkspace.${code}`]
          ? code
          : failure.response?.status === 409
            ? "conflict"
            : serverUnreachable(failure.response)
              ? "unreachable"
              : "saveError",
      );
    } finally {
      if (mounted.current) setSaving(false);
    }
  };
  return (
    <Stack
      gap={5}
      data-testid="microbiology-isolates-card"
      style={{ gridTemplateColumns: "minmax(0, 1fr)" }}
    >
      <h2>{t("title")}</h2>
      {error && (!action || !data || !options) && (
        <InlineNotification kind="error" title={t(error)} hideCloseButton />
      )}
      {error && action && (!data || !options) && (
        <Button kind="ghost" onClick={close}>
          {t("cancel")}
        </Button>
      )}
      {!data && !error && <InlineLoading description={t("loading")} />}
      {data && options && (
        <>
          {data.referred && <Tag type="purple">{t("referred")}</Tag>}
          {detail.canWrite && (
            <Stack gap={3}>
              <Button
                style={{ maxInlineSize: "100%" }}
                disabled={
                  !cultures.some(
                    (row) =>
                      !row.receivedIsolate &&
                      row.outcome === "GROWTH" &&
                      row.sourceSampleItemId,
                  )
                }
                onClick={() => open("pick")}
              >
                {t("pick")}
              </Button>
              <Button
                style={{ maxInlineSize: "100%" }}
                kind="tertiary"
                disabled={!options.sources.length}
                onClick={() => open("specimen-referral")}
              >
                {t("specimen-referral")}
              </Button>
            </Stack>
          )}
          {!data.isolates.length && <p>{t("empty")}</p>}
          {data.isolates.map((isolate) => (
            <Tile key={isolate.id} data-testid={`isolate-${isolate.id}`}>
              <ContainerLabelButton
                detail={detail}
                kind="ISO"
                rowId={isolate.id}
                service={service}
              />
              <Stack gap={4} style={{ gridTemplateColumns: "minmax(0, 1fr)" }}>
                {renderNotes?.("ISOLATE", isolate.id)}
                <h3>
                  {isolate.label} —{" "}
                  {isolate.organismName ||
                    intl.formatMessage({
                      id: "microbiology.isolate.unidentified",
                    })}
                </h3>
                <Stack gap={3}>
                  <Tag type={isolate.status === "FINAL" ? "green" : "blue"}>
                    {t(isolate.status)}
                  </Tag>
                  <Tag type="gray">{t(isolate.significance)}</Tag>
                </Stack>
                <dl>
                  <dt>{t("cultureId")}</dt>
                  <dd>{isolate.cultureLabel || t("notAvailable")}</dd>
                  <dt>{t("gramStain")}</dt>
                  <dd>{isolate.gramStain || t("notAvailable")}</dd>
                  <dt>{t("colonyMorphology")}</dt>
                  <dd>{isolate.colonyMorphology || t("notAvailable")}</dd>
                  <dt>{t("sampleItemId")}</dt>
                  <dd>{isolate.sampleItemLabel || t("notCreated")}</dd>
                  <dt>{t("identificationMethod")}</dt>
                  <dd>{isolate.method || t("notAvailable")}</dd>
                  <dt>{t("identifiedAt")}</dt>
                  <dd>{date(isolate.identifiedAt)}</dd>
                  {isolate.organismId &&
                    isolate.performingLab?.performingLabId && (
                      <>
                        <dt>
                          {intl.formatMessage({
                            id: "order.tests.testedElsewhere.lab",
                          })}
                        </dt>
                        <dd>
                          {[
                            options.referralOrganizations.find(
                              (lab) =>
                                lab.id ===
                                isolate.performingLab.performingLabId,
                            )?.value || isolate.performingLab.performingLabId,
                            isolate.performingLab.referenceLabNumber,
                          ]
                            .filter(Boolean)
                            .join(" · ")}
                        </dd>
                      </>
                    )}
                  <dt>{t("confidence")}</dt>
                  <dd>
                    {isolate.confidence == null
                      ? t("notAvailable")
                      : intl.formatNumber(isolate.confidence)}
                  </dd>
                </dl>
                {isolate.received && (
                  <>
                    <Tag type="teal">{t("receivedGrowth")}</Tag>
                    <dl>
                      <dt>{t("originalSpecimenTypeId")}</dt>
                      <dd>
                        {(options.originalSpecimenTypes || []).find(
                          (o) => o.id === isolate.originalSpecimenTypeId,
                        )?.value || t("notAvailable")}
                      </dd>
                      <dt>{t("sendingOrganizationId")}</dt>
                      <dd>
                        {isolate.sendingOrganizationName || t("notAvailable")}
                      </dd>
                      <dt>{t("reportedOrganismText")}</dt>
                      <dd>
                        <OrganismName
                          id={isolate.reportedOrganismId}
                          fallback={
                            isolate.reportedOrganismText || t("notAvailable")
                          }
                        />
                      </dd>
                      {referringFor(isolate) && (
                        <>
                          <dt>{t("reportedIdentificationMethod")}</dt>
                          <dd>
                            {referringFor(isolate).identificationMethod ||
                              t("notAvailable")}
                          </dd>
                          <dt>{t("reportedPerformer")}</dt>
                          <dd>
                            {referringFor(isolate).performer ||
                              t("notAvailable")}
                          </dd>
                        </>
                      )}
                    </dl>
                    {referringFor(isolate)?.agents?.length > 0 && (
                      <TableContainer>
                        <Table size="sm" aria-label={t("referringAst")}>
                          <TableHead>
                            <TableRow>
                              {[
                                "referringAgent",
                                "referringValue",
                                "referringInterpretation",
                                "referringStandard",
                              ].map((key) => (
                                <TableHeader key={key}>{t(key)}</TableHeader>
                              ))}
                            </TableRow>
                          </TableHead>
                          <TableBody>
                            {referringFor(isolate).agents.map((agent) => (
                              <TableRow key={agent.antibioticId}>
                                <TableCell>{agent.antibioticName}</TableCell>
                                <TableCell>
                                  {[
                                    agent.method &&
                                      t(`referringMethod.${agent.method}`),
                                    agent.rawValue,
                                  ]
                                    .filter(
                                      (part) => part != null && part !== "",
                                    )
                                    .join(" ")}
                                </TableCell>
                                <TableCell>
                                  {intl.formatMessage({
                                    id: `microbiology.m6.interpretation.${agent.interpretation}`,
                                  })}
                                </TableCell>
                                <TableCell>{agent.standard}</TableCell>
                              </TableRow>
                            ))}
                          </TableBody>
                        </Table>
                      </TableContainer>
                    )}
                    {detail.canWrite && referringFor(isolate) && (
                      <Button
                        kind="tertiary"
                        size="sm"
                        onClick={() => open("referring-ast", isolate)}
                      >
                        {t("referring-ast")}
                      </Button>
                    )}
                  </>
                )}
                {isolate.mismatch && (
                  <InlineNotification
                    kind={isolate.mismatchAcknowledgedAt ? "info" : "warning"}
                    title={t("mismatch")}
                    subtitle={
                      isolate.mismatchAcknowledgedAt
                        ? t("acknowledged", {
                            by: isolate.mismatchAcknowledgedBy,
                            at: date(isolate.mismatchAcknowledgedAt),
                          })
                        : t("acknowledgmentRequired")
                    }
                    hideCloseButton
                  />
                )}
                {isolate.mismatch && isolate.organismDiscrepancy && (
                  <p>
                    {`${t(`discrepancy.${isolate.organismDiscrepancy}`)} `}
                    <Link
                      href={nceLink({
                        labNumber: detail.accessionNumber,
                        category: "nce.category.analysis",
                        title: t("nce.title", { label: isolate.label }),
                        description: t("nce.description", {
                          label: isolate.label,
                          lab: isolate.sendingOrganizationName,
                          site: isolate.reportedOrganismName,
                          cphl: isolate.organismName,
                          level: isolate.organismDiscrepancy,
                        }),
                      })}
                      aria-label={t("nce.link", { label: isolate.label })}
                    >
                      {t("reportNce")}
                    </Link>
                  </p>
                )}
                {isolate.referralAgents?.length > 0 && (
                  <TableContainer>
                    <Table size="sm" aria-label={t("comparison.title")}>
                      <TableHead>
                        <TableRow>
                          {["agent", "site", "cphl", "grade"].map((key) => (
                            <TableHeader key={key}>
                              {t(`comparison.${key}`)}
                            </TableHeader>
                          ))}
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {isolate.referralAgents.map((row) => (
                          <TableRow key={row.agent}>
                            <TableCell>{row.agent}</TableCell>
                            <TableCell>
                              {reading(row.site, row.siteMethod)}
                            </TableCell>
                            <TableCell>
                              {reading(row.cphl, row.cphlMethod)}
                            </TableCell>
                            <TableCell>
                              {row.grade && (
                                <>
                                  {t(`grade.${row.grade}`)}{" "}
                                  <Link
                                    href={nceLink({
                                      labNumber: detail.accessionNumber,
                                      category: "nce.category.analysis",
                                      title: t("nce.agentTitle", {
                                        label: isolate.label,
                                        agent: row.agent,
                                      }),
                                      description: t("nce.agentDescription", {
                                        label: isolate.label,
                                        lab: isolate.sendingOrganizationName,
                                        agent: row.agent,
                                        site: interpretation(row.site),
                                        cphl: interpretation(row.cphl),
                                        grade: row.grade,
                                      }),
                                    })}
                                    aria-label={t("nce.agentLink", {
                                      label: isolate.label,
                                      agent: row.agent,
                                    })}
                                  >
                                    {t("reportNce")}
                                  </Link>
                                </>
                              )}
                            </TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  </TableContainer>
                )}
                <Grid condensed>
                  {isolate.canIdentify && (
                    <Column sm={4} md={8} lg={16}>
                      <Button
                        style={{ maxInlineSize: "100%" }}
                        kind="tertiary"
                        onClick={() => open("identify", isolate)}
                      >
                        {t("identify")}
                      </Button>
                    </Column>
                  )}
                  {isolate.canReidentify && (
                    <Column sm={4} md={8} lg={16}>
                      <Button
                        style={{ maxInlineSize: "100%" }}
                        kind="tertiary"
                        onClick={() => open("reidentify", isolate)}
                      >
                        {t("reidentify")}
                      </Button>
                    </Column>
                  )}
                  {isolate.canAcknowledge &&
                    !isolate.mismatchAcknowledgedAt && (
                      <Column sm={4} md={8} lg={16}>
                        <Button
                          style={{ maxInlineSize: "100%" }}
                          kind="tertiary"
                          onClick={() => open("acknowledge", isolate)}
                        >
                          {t("acknowledge")}
                        </Button>
                      </Column>
                    )}
                  {onLogCritical && (
                    <Column sm={4} md={8} lg={16}>
                      <Button
                        style={{ maxInlineSize: "100%" }}
                        kind="ghost"
                        onClick={() => onLogCritical(isolate)}
                      >
                        {intl.formatMessage(
                          { id: "microbiology.critical.logForIsolate" },
                          { isolate: isolate.label },
                        )}
                      </Button>
                    </Column>
                  )}
                  {detail.canWrite && (
                    <>
                      {isolate.received && !isolate.organismId && (
                        <Column sm={4} md={8} lg={16}>
                          <Button
                            style={{ maxInlineSize: "100%" }}
                            kind="tertiary"
                            onClick={() => open("received-origin", isolate)}
                          >
                            {t("received-origin")}
                          </Button>
                        </Column>
                      )}
                      {!isolate.sampleItemId && (
                        <Column sm={4} md={8} lg={16}>
                          <Button
                            style={{ maxInlineSize: "100%" }}
                            kind="tertiary"
                            onClick={() => open("sample-item", isolate)}
                          >
                            {t("sample-item")}
                          </Button>
                        </Column>
                      )}
                      <Column sm={4} md={8} lg={16}>
                        <Button
                          style={{ maxInlineSize: "100%" }}
                          kind="tertiary"
                          onClick={() => open("test", isolate)}
                        >
                          {t("test")}
                        </Button>
                      </Column>
                      <Column sm={4} md={8} lg={16}>
                        <Button
                          style={{ maxInlineSize: "100%" }}
                          kind="tertiary"
                          onClick={() => open("referral", isolate)}
                        >
                          {t("referral")}
                        </Button>
                      </Column>
                    </>
                  )}
                </Grid>
                <Accordion>
                  <AccordionItem title={t("history")}>
                    <TableContainer>
                      <Table aria-label={t("history")}>
                        <TableHead>
                          <TableRow>
                            {[
                              "organismId",
                              "identificationStatus",
                              "identificationMethod",
                              "confidence",
                              "identifiedAt",
                              "by",
                              "recordedAt",
                              "reason",
                            ].map((key) => (
                              <TableHeader key={key}>{t(key)}</TableHeader>
                            ))}
                          </TableRow>
                        </TableHead>
                        <TableBody>
                          {isolate.history.map((event) => (
                            <TableRow key={event.id}>
                              <TableCell>{event.organismName}</TableCell>
                              <TableCell>{t(event.status)}</TableCell>
                              <TableCell>{event.method}</TableCell>
                              <TableCell>
                                {event.confidence == null
                                  ? t("notAvailable")
                                  : intl.formatNumber(event.confidence)}
                              </TableCell>
                              <TableCell>{date(event.identifiedAt)}</TableCell>
                              <TableCell>
                                {event.byDisplay || event.by}
                              </TableCell>
                              <TableCell>{date(event.at)}</TableCell>
                              <TableCell>{event.reason}</TableCell>
                            </TableRow>
                          ))}
                        </TableBody>
                      </Table>
                    </TableContainer>
                  </AccordionItem>
                </Accordion>
              </Stack>
            </Tile>
          ))}
          <TableContainer title={t("referrals")}>
            <Table tabIndex={0} aria-label={t("referrals")}>
              <TableHead>
                <TableRow>
                  {[
                    "sampleItemId",
                    "testId",
                    "receivingLab",
                    "referralStatus",
                    "sentAt",
                    "transportDetails",
                  ].map((key) => (
                    <TableHeader key={key}>{t(key)}</TableHeader>
                  ))}
                </TableRow>
              </TableHead>
              <TableBody>
                {data.referrals.map((referral) => (
                  <TableRow key={referral.id}>
                    <TableCell>
                      {options.sources.find(
                        (s) => s.id === referral.sampleItemId,
                      )?.value || referral.sampleItemId}
                    </TableCell>
                    <TableCell>{referral.testName}</TableCell>
                    <TableCell>{referral.organizationName}</TableCell>
                    <TableCell>
                      <ReferralStatusTag status={referral.status} />
                    </TableCell>
                    <TableCell>{date(referral.sentAt)}</TableCell>
                    <TableCell>{referral.transportDetails}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
          {action && (
            <IsolateAction
              key={`${action.kind}-${action.isolate?.id || "new"}`}
              action={action}
              options={options}
              cultures={cultures}
              saving={saving}
              error={error}
              amendmentOpen={detail.amendmentOpen}
              referringOrganizationId={data.referringOrganizationId}
              referring={data.referringResults?.[action.isolate?.id]}
              onSave={save}
              onClose={close}
            />
          )}
        </>
      )}
    </Stack>
  );
}
