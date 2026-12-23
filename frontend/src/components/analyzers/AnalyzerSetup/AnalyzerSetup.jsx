import React, { useCallback, useEffect, useMemo, useState } from "react";
import {
  Button,
  ComboBox,
  DismissibleTag,
  FilterableMultiSelect,
  InlineNotification,
  Link as CarbonLink,
  Loading,
  ProgressIndicator,
  ProgressStep,
  Select,
  SelectItem,
  TextInput,
} from "@carbon/react";
import { ArrowRight, Close } from "@carbon/icons-react";
import { useIntl } from "react-intl";
import {
  Link as RouterLink,
  Redirect,
  useHistory,
  useLocation,
} from "react-router-dom";

import {
  createAnalyzer,
  activateAnalyzer,
  getAnalyzer,
  getAnalyzerLabUnits,
  applyAnalyzerMapping,
  getAnalyzerTypeCatalog,
  getRemoteBridges,
  getAnalyzerTypeRevision,
  updateAnalyzer,
} from "../../../services/analyzerService";
import { analyzerErrorText } from "../analyzerErrors";
import { includesComboBoxText } from "../comboBoxSearch";
import AnalyzerPageHeader from "../AnalyzerPageHeader";
import AnalyzerTypeMappingEditor from "../AnalyzerTypeMapping/AnalyzerTypeMappingEditor";
import AnalyzerAssaysSetup from "./AnalyzerAssaysSetup";
import AnalyzerConnectionSetup from "./AnalyzerConnectionSetup";

import "./AnalyzerSetup.scss";

const SETUP_STEPS = ["instrument", "connect", "assays", "verify"];

/**
 * The analyzer setup as its own page: the four steps as a progress indicator
 * on the left, the current step's form on the right. The URL carries the
 * step and the analyzer (`?setup=<step>&analyzerId=…&profile=…&revision=…`),
 * so every step can be bookmarked and the browser's Back works.
 */
const AnalyzerSetup = ({ currentStep = "instrument", onClose }) => {
  const intl = useIntl();
  const history = useHistory();
  const location = useLocation();
  const currentIndex = Math.max(SETUP_STEPS.indexOf(currentStep), 0);
  const [analyzerName, setAnalyzerName] = useState(
    () => new URLSearchParams(location.search).get("name") || "",
  );
  const [profileCatalog, setProfileCatalog] = useState(null);
  const [labUnits, setLabUnits] = useState([]);
  const [selectedLabUnitIds, setSelectedLabUnitIds] = useState(() =>
    (new URLSearchParams(location.search).get("labUnits") || "")
      .split(",")
      .filter(Boolean),
  );
  const [candidate, setCandidate] = useState(null);
  // What the mapping editor embedded in Verify last reported.
  const [verifyState, setVerifyState] = useState({
    mapping: null,
    dirty: false,
  });
  const reportVerifyMapping = useCallback(
    (mapping, dirty) => setVerifyState({ mapping, dirty }),
    [],
  );
  const [submitAttempted, setSubmitAttempted] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [saveError, setSaveError] = useState(false);
  const [bindingSelectionError, setBindingSelectionError] = useState(false);
  const [selectingBinding, setSelectingBinding] = useState(false);

  const analyzerId = new URLSearchParams(location.search).get("analyzerId");

  const [bridges, setBridges] = useState([]);
  const bridgeId = analyzerId
    ? candidate?.bridgeId || ""
    : new URLSearchParams(location.search).get("bridgeId") || "";
  const waitingForAnalyzer = analyzerId && String(candidate?.id) !== analyzerId;
  useEffect(() => {
    setProfileCatalog(null);
    setPinnedType(null);
    if (waitingForAnalyzer) return;
    const controller = new AbortController();
    getAnalyzerTypeCatalog(
      (data) => {
        if (!controller.signal.aborted) setProfileCatalog(data);
      },
      controller.signal,
      bridgeId,
    );
    return () => controller.abort();
  }, [bridgeId, waitingForAnalyzer]);

  useEffect(() => {
    const controller = new AbortController();
    getRemoteBridges(
      (rows) => setBridges(Array.isArray(rows) ? rows : []),
      controller.signal,
    );
    getAnalyzerLabUnits(
      (units) => setLabUnits(Array.isArray(units) ? units : []),
      controller.signal,
    );
    return () => controller.abort();
  }, []);

  useEffect(() => {
    if (!analyzerId) {
      return undefined;
    }

    const controller = new AbortController();
    getAnalyzer(
      analyzerId,
      (response) => {
        const analyzer = response?.analyzers?.[0] || response;
        if (!analyzer?.id) {
          setSaveError(true);
          return;
        }

        setCandidate(analyzer);
        setAnalyzerName(analyzer.name || "");
        setSelectedLabUnitIds(
          (analyzer.testUnitIds || []).map((id) => String(id)),
        );
      },
      controller.signal,
    );
    return () => controller.abort();
  }, [analyzerId, history, location.pathname]);

  const activeTypes = useMemo(
    () =>
      (profileCatalog?.types || [])
        .filter((type) => type.status === "ACTIVE")
        .sort((left, right) =>
          left.displayName.localeCompare(right.displayName),
        ),
    [profileCatalog],
  );

  const [pinnedType, setPinnedType] = useState(null);

  const selectedType = useMemo(() => {
    const params = new URLSearchParams(location.search);
    const profileId = candidate?.profileId || params.get("profile");
    const revision = Number(
      candidate?.profileRevision || params.get("revision"),
    );
    const listed = (profileCatalog?.types || []).find(
      (type) => type.profileId === profileId && type.revision === revision,
    );
    if (listed) {
      return listed;
    }
    return pinnedType?.profileId === profileId &&
      Number(pinnedType.revision) === revision
      ? pinnedType
      : null;
  }, [candidate, location.search, pinnedType, profileCatalog]);

  const newerRevision = useMemo(() => {
    if (!selectedType || selectedType !== pinnedType) {
      return null;
    }
    return (profileCatalog?.types || [])
      .filter(
        (type) =>
          type.profileId === selectedType.profileId &&
          type.status === "ACTIVE" &&
          type.revision > selectedType.revision,
      )
      .reduce(
        (latest, type) =>
          !latest || type.revision > latest.revision ? type : latest,
        null,
      );
  }, [pinnedType, profileCatalog, selectedType]);

  const selectedLabUnits = useMemo(
    () =>
      selectedLabUnitIds
        .map((id) => labUnits.find((unit) => String(unit.id) === id))
        .filter(Boolean),
    [labUnits, selectedLabUnitIds],
  );

  const candidateProfileValid =
    Boolean(candidate?.profileId) &&
    Number.isInteger(Number(candidate?.profileRevision)) &&
    Number(candidate?.profileRevision) >= 1;

  useEffect(() => {
    if (!profileCatalog || !candidateProfileValid) {
      return undefined;
    }
    const profileId = candidate.profileId;
    const revision = Number(candidate.profileRevision);
    const revisions = (profileCatalog.types || []).filter(
      (type) => type.profileId === profileId,
    );
    if (
      revisions.length === 0 ||
      revisions.some((type) => type.revision === revision)
    ) {
      return undefined;
    }
    let current = true;
    getAnalyzerTypeRevision(
      profileId,
      revision,
      (type) => {
        if (
          current &&
          type?.profileId === profileId &&
          Number(type.revision) === revision
        ) {
          setPinnedType(type);
        }
      },
      bridgeId,
    );
    return () => {
      current = false;
    };
  }, [
    candidate?.profileId,
    candidate?.profileRevision,
    candidateProfileValid,
    bridgeId,
    profileCatalog,
  ]);

  useEffect(() => {
    if (!candidateProfileValid) {
      return;
    }

    const params = new URLSearchParams(location.search);
    const revision = String(candidate.profileRevision);
    if (
      params.get("profile") === candidate.profileId &&
      params.get("revision") === revision
    ) {
      return;
    }

    params.set("profile", candidate.profileId);
    params.set("revision", revision);
    history.replace({
      pathname: location.pathname,
      search: params.toString(),
    });
  }, [
    candidate?.profileId,
    candidate?.profileRevision,
    candidateProfileValid,
    history,
    location.pathname,
    location.search,
  ]);

  const mapping = verifyState.mapping;

  // Continue needs every record of the assays this instrument runs mapped, the
  // mapping saved and confirmed. Assays that are off are not mapped here.
  const verification = useMemo(() => {
    if (!mapping) {
      return { assaysOn: 0, unresolved: 0, confirmed: false, complete: false };
    }
    const enabledCodes = new Set(
      mapping.tests
        .filter((test) => !test.subIdentity && test.enabled !== false)
        .map((test) => test.sourceRowKey),
    );
    const rows = mapping.tests.filter((test) =>
      enabledCodes.has(test.sourceRowKey),
    );
    const unresolved =
      rows.filter((test) => test.mappingState === "UNRESOLVED").length +
      rows
        .flatMap((test) => test.results || [])
        .filter((result) => result.mappingState === "UNRESOLVED").length;
    const confirmed =
      !verifyState.dirty && mapping.confirmation?.state === "CURRENT";
    return {
      assaysOn: enabledCodes.size,
      unresolved,
      confirmed,
      complete: enabledCodes.size > 0 && unresolved === 0 && confirmed,
    };
  }, [mapping, verifyState.dirty]);

  const typeLabel = (type) =>
    type
      ? intl.formatMessage(
          { id: "analyzer.setup.instrument.typeOption" },
          {
            name: type.displayName,
            manufacturer: type.manufacturer || "-",
            protocol: type.protocol,
            revision: type.revision,
          },
        )
      : "";

  // The name on its own line, what tells two types apart beneath it.
  const typeOption = (type) =>
    type ? (
      <span className="analyzer-setup__type-option">
        <span className="analyzer-setup__type-option-name">
          {type.displayName}
        </span>
        <span className="cds--visually-hidden"> · </span>
        <span className="analyzer-setup__type-option-detail">
          {intl.formatMessage(
            { id: "analyzer.setup.instrument.typeOption.detail" },
            {
              manufacturer: type.manufacturer || "-",
              protocol: type.protocol,
              revision: type.revision,
            },
          )}
        </span>
      </span>
    ) : null;

  const selectType = (type) => {
    const params = new URLSearchParams(location.search);
    if (type) {
      params.set("profile", type.profileId);
      params.set("revision", String(type.revision));
    } else {
      params.delete("profile");
      params.delete("revision");
    }
    history.push({ pathname: location.pathname, search: params.toString() });
  };

  const submitInstrument = () => {
    setSubmitAttempted(true);
    setSaveError(false);
    if (
      !selectedType ||
      !analyzerName.trim() ||
      selectedLabUnitIds.length === 0
    ) {
      return;
    }

    setSubmitting(true);
    const payload = {
      name: analyzerName.trim(),
      ...(bridgeId ? { bridgeId } : {}),
      profileId: selectedType.profileId,
      profileRevision: selectedType.revision,
      testUnitIds: selectedLabUnitIds,
    };
    const handleSaved = (response) => {
      setSubmitting(false);
      if (
        !response?.id ||
        response.error ||
        Number(response.statusCode) >= 400
      ) {
        setSaveError(response || true);
        return;
      }

      setCandidate(response);
      const instrumentParams = new URLSearchParams(location.search);
      instrumentParams.set("setup", "instrument");
      instrumentParams.set("analyzerId", String(response.id));
      instrumentParams.set("profile", selectedType.profileId);
      instrumentParams.set("revision", String(selectedType.revision));
      history.replace({
        pathname: location.pathname,
        search: instrumentParams.toString(),
      });

      const connectParams = new URLSearchParams(instrumentParams);
      connectParams.set("setup", "connect");
      history.push({
        pathname: location.pathname,
        search: connectParams.toString(),
      });
    };

    if (candidate?.id) {
      updateAnalyzer(candidate.id, payload, handleSaved);
    } else {
      createAnalyzer(payload, handleSaved);
    }
  };

  const returnParams = new URLSearchParams(location.search);
  returnParams.delete("profile");
  returnParams.delete("revision");
  if (!candidate?.id) {
    returnParams.delete("name");
    returnParams.delete("labUnits");
    if (analyzerName.trim()) {
      returnParams.set("name", analyzerName.trim());
    }
    if (selectedLabUnitIds.length > 0) {
      returnParams.set("labUnits", selectedLabUnitIds.join(","));
    }
  }
  const returnTo = `${location.pathname}?${returnParams.toString()}`;
  const createTypeTarget = `/analyzers/types?${new URLSearchParams({
    action: "create",
    ...(bridgeId ? { bridgeId } : {}),
    returnTo,
  }).toString()}`;

  const finishSetup = () => {
    if (!verification.complete || selectingBinding) {
      return;
    }
    setSelectingBinding(true);
    setBindingSelectionError(false);
    applyAnalyzerMapping(
      candidate.id,
      {
        mappingId: mapping.mappingId,
        revision: mapping.mappingRevision,
        mappingFingerprint: mapping.mappingFingerprint,
      },
      (response) => {
        setSelectingBinding(false);
        if (
          !response?.id ||
          response.error ||
          Number(response.statusCode) >= 400
        ) {
          setBindingSelectionError(response || true);
          return;
        }
        setCandidate(response);
        if (
          response.status === "ACTIVE" &&
          response.connection?.actualRuntimeState === "ACTIVE"
        ) {
          onClose?.({ kind: "updated", name: response.name });
          return;
        }
        setSelectingBinding(true);
        activateAnalyzer(candidate.id, (result) => {
          setSelectingBinding(false);
          if (
            result?.activated &&
            result.status === "ACTIVE" &&
            String(result.analyzerId) === String(candidate.id)
          ) {
            onClose?.({ kind: "activated", name: response.name });
          } else {
            setBindingSelectionError(result || true);
          }
        });
      },
    );
  };

  // A reset analyzer has no analyzer type; setup starts again at the instrument step.
  const reloadAfterReset = () => {
    getAnalyzer(candidate.id, (response) => {
      const analyzer = response?.analyzers?.[0] || response;
      if (analyzer?.id) {
        setCandidate(analyzer);
      }
      editStep("instrument");
    });
  };

  const editStep = (step) => {
    const params = new URLSearchParams(location.search);
    params.set("setup", step);
    history.push({ pathname: location.pathname, search: params.toString() });
  };

  // A step after Instrument needs an analyzer; a link that skips ahead
  // without one lands on the first step instead of waiting for nothing.
  if (currentIndex > 0 && !analyzerId) {
    const params = new URLSearchParams(location.search);
    params.set("setup", "instrument");
    return (
      <Redirect
        to={{ pathname: location.pathname, search: params.toString() }}
      />
    );
  }

  const stepTitle = (step) =>
    intl.formatMessage({ id: `analyzer.setup.${step}.title` });
  const stepSecondary = (step, state) => {
    if (step === "instrument" && state === "complete" && candidate?.name) {
      return candidate.name;
    }
    return undefined;
  };
  const pageTitle = candidate?.name
    ? intl.formatMessage(
        { id: "analyzer.setup.title.named" },
        { name: candidate.name },
      )
    : intl.formatMessage({ id: "analyzer.setup.title" });

  return (
    <section
      className="analyzer-setup"
      aria-labelledby="analyzer-setup-title"
      data-testid="analyzer-setup"
    >
      <AnalyzerPageHeader
        breadcrumbs={[
          { label: "home.label", link: "/" },
          { label: "analyzer.page.hierarchy.root", link: "/analyzers" },
          { label: pageTitle, isCurrentPage: true },
        ]}
        title={pageTitle}
        titleId="analyzer-setup-title"
        subtitle={intl.formatMessage({ id: "analyzer.setup.subtitle" })}
        actions={
          <Button
            kind="ghost"
            renderIcon={Close}
            onClick={() => onClose()}
            data-testid="analyzer-setup-close"
          >
            {intl.formatMessage({ id: "analyzer.setup.close" })}
          </Button>
        }
      />

      {saveError && (
        <InlineNotification
          className="analyzer-setup__notification"
          kind="error"
          lowContrast
          hideCloseButton
          title={intl.formatMessage({
            id: "analyzer.setup.instrument.saveError",
          })}
          subtitle={analyzerErrorText(intl, saveError, null)}
        />
      )}

      <div className="analyzer-setup__body">
        <ProgressIndicator
          vertical
          currentIndex={currentIndex}
          aria-label={intl.formatMessage({ id: "analyzer.setup.steps" })}
          className="analyzer-setup__steps"
          onChange={(index) => {
            if (index < currentIndex) editStep(SETUP_STEPS[index]);
          }}
        >
          {SETUP_STEPS.map((step, index) => {
            const state =
              index < currentIndex
                ? "complete"
                : index === currentIndex
                  ? "current"
                  : "future";
            return (
              <ProgressStep
                key={step}
                label={stepTitle(step)}
                secondaryLabel={stepSecondary(step, state)}
                complete={state === "complete"}
                current={state === "current"}
                disabled={state === "future"}
                aria-label={
                  state === "complete"
                    ? intl.formatMessage(
                        { id: "analyzer.setup.step.edit" },
                        { step: stepTitle(step) },
                      )
                    : undefined
                }
                data-testid={`analyzer-setup-progress-${step}`}
              />
            );
          })}
        </ProgressIndicator>

        <div
          className="analyzer-setup__content"
          data-testid={`analyzer-setup-step-${currentStep}`}
        >
          <h2 className="analyzer-setup__step-title">
            <span className="analyzer-setup__step-count">
              {intl.formatMessage(
                { id: "analyzer.setup.step.count" },
                { number: currentIndex + 1, total: SETUP_STEPS.length },
              )}
            </span>
            {stepTitle(currentStep)}
          </h2>

          {currentStep === "instrument" && (
            <div className="analyzer-setup__instrument">
              {(bridges.length > 0 || bridgeId) && (
                <Select
                  id="analyzer-setup-bridge"
                  aria-label={intl.formatMessage({
                    id: "analyzer.bridgePairing.bridge",
                  })}
                  labelText={intl.formatMessage({
                    id: "analyzer.bridgePairing.bridge",
                  })}
                  value={bridgeId}
                  disabled={Boolean(analyzerId) || submitting}
                  onChange={(event) => {
                    const params = new URLSearchParams(location.search);
                    if (event.target.value)
                      params.set("bridgeId", event.target.value);
                    else params.delete("bridgeId");
                    params.delete("profile");
                    params.delete("revision");
                    setProfileCatalog(null);
                    history.push({
                      pathname: location.pathname,
                      search: params.toString(),
                    });
                  }}
                >
                  <SelectItem
                    value=""
                    text={intl.formatMessage({
                      id: "analyzer.bridgePairing.default",
                    })}
                  />
                  {bridgeId && !bridges.some((row) => row.id === bridgeId) && (
                    <SelectItem
                      value={bridgeId}
                      text={intl.formatMessage({
                        id: "analyzer.bridgePairing.unknown",
                      })}
                    />
                  )}
                  {bridges.map((row) => (
                    <SelectItem key={row.id} value={row.id} text={row.name} />
                  ))}
                </Select>
              )}
              <ComboBox
                key={bridgeId}
                id="analyzer-setup-type"
                titleText={intl.formatMessage({
                  id: "analyzer.setup.instrument.type",
                })}
                placeholder={intl.formatMessage({
                  id: "analyzer.setup.instrument.type.placeholder",
                })}
                helperText={intl.formatMessage({
                  id: candidate?.profileId
                    ? "analyzer.setup.instrument.type.helper.existing"
                    : "analyzer.setup.instrument.type.helper",
                })}
                items={activeTypes}
                selectedItem={selectedType}
                itemToString={typeLabel}
                itemToElement={typeOption}
                shouldFilterItem={includesComboBoxText}
                onChange={({ selectedItem }) => selectType(selectedItem)}
                readOnly={Boolean(candidate?.profileId)}
                invalid={submitAttempted && !selectedType}
                invalidText={intl.formatMessage({
                  id: "analyzer.setup.instrument.type.required",
                })}
              />
              {submitAttempted && !selectedType && candidate?.profileId && (
                <InlineNotification
                  kind="error"
                  lowContrast
                  hideCloseButton
                  title={intl.formatMessage({
                    id: "analyzer.setup.instrument.type.unavailable",
                  })}
                />
              )}
              {newerRevision && (
                <InlineNotification
                  kind="info"
                  lowContrast
                  hideCloseButton
                  title={intl.formatMessage(
                    { id: "analyzer.setup.instrument.olderRevision" },
                    {
                      name: selectedType.displayName,
                      revision: selectedType.revision,
                      latest: newerRevision.revision,
                    },
                  )}
                />
              )}
              <TextInput
                id="analyzer-setup-name"
                labelText={intl.formatMessage({
                  id: "analyzer.setup.instrument.name",
                })}
                value={analyzerName}
                onChange={(event) => setAnalyzerName(event.target.value)}
                invalid={submitAttempted && !analyzerName.trim()}
                invalidText={intl.formatMessage({
                  id: "analyzer.setup.instrument.name.required",
                })}
              />
              <FilterableMultiSelect
                id="analyzer-setup-lab-units"
                titleText={intl.formatMessage({
                  id: "analyzer.setup.instrument.labUnits",
                })}
                label={intl.formatMessage({
                  id: "analyzer.setup.instrument.labUnits.placeholder",
                })}
                items={labUnits}
                selectedItems={selectedLabUnits}
                itemToString={(unit) => unit?.name || ""}
                onChange={({ selectedItems }) =>
                  setSelectedLabUnitIds(
                    (selectedItems || []).map((unit) => String(unit.id)),
                  )
                }
                invalid={submitAttempted && selectedLabUnitIds.length === 0}
                invalidText={intl.formatMessage({
                  id: "analyzer.setup.instrument.labUnits.required",
                })}
              />
              {selectedLabUnits.length > 0 && (
                <div
                  className="analyzer-setup__lab-unit-tags"
                  data-testid="analyzer-setup-lab-unit-tags"
                >
                  {selectedLabUnits.map((unit) => {
                    const remove = intl.formatMessage(
                      { id: "analyzer.setup.instrument.labUnits.remove" },
                      { name: unit.name },
                    );
                    return (
                      <DismissibleTag
                        key={unit.id}
                        type="gray"
                        size="sm"
                        text={unit.name}
                        title={remove}
                        dismissTooltipLabel={remove}
                        onClose={() =>
                          setSelectedLabUnitIds((ids) =>
                            ids.filter((id) => id !== String(unit.id)),
                          )
                        }
                      />
                    );
                  })}
                </div>
              )}
              <div className="analyzer-setup__instrument-actions">
                {!candidate?.profileId && (
                  <CarbonLink as={RouterLink} to={createTypeTarget}>
                    {intl.formatMessage({
                      id: "analyzer.setup.instrument.notListed",
                    })}
                  </CarbonLink>
                )}
                <Button
                  type="button"
                  renderIcon={ArrowRight}
                  disabled={submitting}
                  onClick={submitInstrument}
                >
                  {intl.formatMessage({
                    id: submitting
                      ? "analyzer.setup.instrument.saving"
                      : "analyzer.setup.instrument.continueToConnect",
                  })}
                </Button>
              </div>
            </div>
          )}

          {currentStep === "assays" &&
            (candidate ? (
              <AnalyzerAssaysSetup
                analyzerId={String(candidate.id)}
                onContinue={() => editStep("verify")}
              />
            ) : (
              <Loading
                small
                withOverlay={false}
                description={intl.formatMessage({
                  id: "analyzer.setup.assays.loading",
                })}
              />
            ))}

          {currentStep === "verify" && (
            <div className="analyzer-setup__verify">
              {candidate ? (
                <>
                  <AnalyzerTypeMappingEditor
                    analyzerId={String(candidate.id)}
                    bridgeId={bridgeId || undefined}
                    embedded
                    onMappingChange={reportVerifyMapping}
                    statusText={
                      mapping && !verification.complete
                        ? intl.formatMessage(
                            {
                              id:
                                verification.assaysOn === 0
                                  ? "analyzer.setup.verify.noAssays"
                                  : verification.unresolved > 0
                                    ? "analyzer.setup.verify.unresolved"
                                    : "analyzer.setup.verify.confirm",
                            },
                            { count: verification.unresolved },
                          )
                        : null
                    }
                    nextAction={{
                      label: intl.formatMessage({
                        id: selectingBinding
                          ? "analyzer.setup.verify.finishingActivation"
                          : "analyzer.setup.verify.finishAndActivate",
                      }),
                      icon: ArrowRight,
                      disabled: !verification.complete || selectingBinding,
                      onClick: finishSetup,
                    }}
                  />
                  {bindingSelectionError && (
                    <InlineNotification
                      kind="error"
                      lowContrast
                      hideCloseButton
                      title={intl.formatMessage({
                        id: "analyzer.setup.verify.selectionError",
                      })}
                      subtitle={analyzerErrorText(
                        intl,
                        bindingSelectionError,
                        null,
                      )}
                    />
                  )}
                </>
              ) : (
                <Loading
                  small
                  withOverlay={false}
                  description={intl.formatMessage({
                    id: "analyzer.setup.verify.loading",
                  })}
                />
              )}
            </div>
          )}

          {currentStep === "connect" &&
            (candidate ? (
              <AnalyzerConnectionSetup
                protocol={selectedType?.protocol}
                key={`${candidate.id}:${candidate.profileId}:${candidate.profileRevision}`}
                candidate={candidate}
                onCandidateChange={setCandidate}
                onClose={onClose}
                onVerifyMappings={() => editStep("verify")}
                onProfileReset={reloadAfterReset}
                onContinue={
                  candidate.status === "ACTIVE"
                    ? undefined
                    : (saved) => {
                        setCandidate(saved);
                        editStep("assays");
                      }
                }
              />
            ) : (
              <Loading
                small
                withOverlay={false}
                description={intl.formatMessage({
                  id: "analyzer.setup.connect.loading",
                })}
              />
            ))}
        </div>
      </div>
    </section>
  );
};

export default AnalyzerSetup;
