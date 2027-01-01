import React, { useContext, useEffect, useMemo, useRef, useState } from "react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  Column,
  Grid,
  InlineNotification,
  Select,
  SelectItem,
  TextInput,
  Tile,
  TimePicker,
} from "@carbon/react";
import CustomDatePicker from "../../../common/CustomDatePicker";
import { ConfigurationContext } from "../../../layout/Layout";
import { getFromOpenElisServer } from "../../../utils/Utils";
import {
  formatIsoDateForBackend,
  formatPickerDateForIso,
} from "../../dateUtils";
import {
  STORAGE_TEMPERATURE_RANGE,
  deploymentHalfKnown,
  deploymentParts,
  deploymentReversed,
  deploymentValue,
  isDeploymentValue,
  temperatureOutsideRange,
} from "./trapDetails";

const LURE_LENGTH = 200;

/**
 * The trap a vector collection used, once per order (OGC-777): its type, how
 * many traps for how many nights, the lure, when it was set and retrieved, and
 * the storage temperature of the catch. Every field is optional. A deployment
 * that ends before it starts, one with only one end known, and a temperature
 * outside the usual range are warned about, never refused.
 *
 * Trap type, traps deployed and nights deployed were asked on each organism
 * while the order keeps one value of each; the order kept the first
 * organism's and dropped the others without a word. They are asked here, once.
 */
const TrapConfigurationSection = ({
  orderData,
  setOrderData,
  samples = [],
  isReadOnly,
}) => {
  const intl = useIntl();
  const { configurationProperties } = useContext(ConfigurationContext);
  const dateLocale = configurationProperties?.DEFAULT_DATE_LOCALE || "en-US";
  const fields = orderData?.sampleOrderItems?.environmentalFields || {};
  const [trapTypesBySampleType, setTrapTypesBySampleType] = useState({});
  const requested = useRef(new Set());
  const mounted = useRef(false);

  const sampleTypeIds = useMemo(
    () =>
      [...new Set(samples.map((sample) => sample.sampleTypeId))]
        .filter(Boolean)
        .sort(),
    [samples],
  );

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    sampleTypeIds
      .filter((sampleTypeId) => !requested.current.has(sampleTypeId))
      .forEach((sampleTypeId) => {
        requested.current.add(sampleTypeId);
        getFromOpenElisServer(
          `/rest/admin/vector/trap-types?sampleTypeId=${sampleTypeId}`,
          (response) => {
            if (!mounted.current) {
              return;
            }
            if (!Array.isArray(response)) {
              requested.current.delete(sampleTypeId);
            }
            setTrapTypesBySampleType((known) => ({
              ...known,
              [sampleTypeId]: Array.isArray(response) ? response : null,
            }));
          },
        );
      });
  }, [sampleTypeIds]);

  const trapTypes = useMemo(() => {
    const byId = new Map();
    sampleTypeIds.forEach((sampleTypeId) =>
      (trapTypesBySampleType[sampleTypeId] || []).forEach((trapType) =>
        byId.set(String(trapType.id), trapType),
      ),
    );
    return [...byId.values()].sort((a, b) =>
      String(a.name).localeCompare(String(b.name)),
    );
  }, [sampleTypeIds, trapTypesBySampleType]);

  const setField = (key, value) =>
    setOrderData((previous) => ({
      ...previous,
      sampleOrderItems: {
        ...previous.sampleOrderItems,
        environmentalFields: {
          ...previous.sampleOrderItems?.environmentalFields,
          [key]: value,
        },
      },
    }));

  const storedTrapTypeId = fields.vecTrapTypeId
    ? String(fields.vecTrapTypeId)
    : "";
  const listsLoaded = sampleTypeIds.every(
    (sampleTypeId) => trapTypesBySampleType[sampleTypeId] !== undefined,
  );
  const listsFailed = sampleTypeIds.some(
    (sampleTypeId) => trapTypesBySampleType[sampleTypeId] === null,
  );
  const offeredBy = (ids) =>
    ids.some((sampleTypeId) =>
      (trapTypesBySampleType[sampleTypeId] || []).some(
        (trapType) => String(trapType.id) === storedTrapTypeId,
      ),
    );
  const offered = offeredBy(sampleTypeIds);
  const [storedTrapType, setStoredTrapType] = useState(null);
  const lastSampleTypeIds = useRef([]);
  const recheckFrom = useRef(null);

  useEffect(() => {
    if (sampleTypeIds.length === 0) {
      return;
    }
    const before = lastSampleTypeIds.current;
    lastSampleTypeIds.current = sampleTypeIds;
    if (
      before.length > 0 &&
      before.join() !== sampleTypeIds.join() &&
      recheckFrom.current === null
    ) {
      recheckFrom.current = before;
    }
  }, [sampleTypeIds]);

  useEffect(() => {
    if (recheckFrom.current === null || !listsLoaded) {
      return;
    }
    const before = recheckFrom.current;
    recheckFrom.current = null;
    if (storedTrapTypeId && !listsFailed && !offered && offeredBy(before)) {
      setField("vecTrapTypeId", "");
    }
  }, [sampleTypeIds, listsLoaded, listsFailed, offered, storedTrapTypeId]);

  useEffect(() => {
    if (
      !storedTrapTypeId ||
      !listsLoaded ||
      offered ||
      recheckFrom.current !== null ||
      String(storedTrapType?.id) === storedTrapTypeId
    ) {
      return;
    }
    getFromOpenElisServer(
      `/rest/admin/vector/trap-types/${storedTrapTypeId}`,
      (response) => {
        if (mounted.current && response && response.id !== undefined) {
          setStoredTrapType(response);
        }
      },
    );
  }, [storedTrapTypeId, listsLoaded, offered, storedTrapType]);

  const notOfferedTrapType =
    storedTrapTypeId &&
    !offered &&
    String(storedTrapType?.id) === storedTrapTypeId
      ? storedTrapType
      : null;

  const start = fields.vecDeploymentStart || "";
  const end = fields.vecDeploymentEnd || "";
  const temperature = fields.vecStorageTemperatureC ?? "";

  const deploymentInputs = (key, value, labelId, timeLabelId) => {
    const { date, time } = deploymentParts(value);
    return (
      <>
        <Column lg={4} md={4} sm={4}>
          <CustomDatePicker
            id={`trap-${key}-date`}
            labelText={intl.formatMessage({ id: labelId })}
            value={formatIsoDateForBackend(date, dateLocale)}
            updateStateValue
            disallowFutureDate
            disabled={isReadOnly}
            onChange={(picked) =>
              setField(
                key,
                deploymentValue(
                  formatPickerDateForIso(picked, dateLocale),
                  time,
                ),
              )
            }
          />
        </Column>
        <Column lg={4} md={4} sm={4}>
          <TimePicker
            id={`trap-${key}-time`}
            labelText={intl.formatMessage({ id: timeLabelId })}
            placeholder="hh:mm"
            value={time}
            disabled={isReadOnly || !date}
            invalid={!isDeploymentValue(value)}
            invalidText={intl.formatMessage({
              id: "vector.collectionLot.deploymentTime.invalid",
            })}
            onChange={(event) =>
              setField(key, deploymentValue(date, event.target.value))
            }
          />
        </Column>
      </>
    );
  };

  return (
    <Tile className="order-section trap-configuration-section">
      <h4 className="section-title">
        <FormattedMessage id="vector.collectionLot.section.trapConfiguration" />
      </h4>
      <p className="trap-configuration-help">
        <FormattedMessage id="vector.collectionLot.trapConfig.help" />
      </p>
      <Grid fullWidth className="trap-configuration-grid">
        <Column lg={8} md={4} sm={4}>
          <Select
            id="trap-type"
            labelText={intl.formatMessage({ id: "vector.trapType" })}
            helperText={intl.formatMessage({
              id: "vector.collectionLot.trapType.helper",
            })}
            value={fields.vecTrapTypeId || ""}
            disabled={isReadOnly || sampleTypeIds.length === 0}
            warn={listsFailed}
            warnText={intl.formatMessage({
              id: "vector.collectionLot.trapType.loadFailed",
            })}
            onChange={(event) => setField("vecTrapTypeId", event.target.value)}
          >
            <SelectItem value="" text="" />
            {notOfferedTrapType && (
              <SelectItem
                value={storedTrapTypeId}
                text={
                  listsFailed
                    ? notOfferedTrapType.name
                    : intl.formatMessage(
                        { id: "vector.collectionLot.trapType.notOffered" },
                        { name: notOfferedTrapType.name },
                      )
                }
              />
            )}
            {trapTypes.map((trapType) => (
              <SelectItem
                key={trapType.id}
                value={String(trapType.id)}
                text={trapType.name}
              />
            ))}
          </Select>
        </Column>
        <Column lg={8} md={4} sm={4}>
          <TextInput
            id="trap-lure"
            labelText={intl.formatMessage({ id: "vector.collectionLot.lure" })}
            helperText={intl.formatMessage({
              id: "vector.collectionLot.lure.placeholder",
            })}
            maxLength={LURE_LENGTH}
            value={fields.vecLure || ""}
            disabled={isReadOnly}
            onChange={(event) => setField("vecLure", event.target.value)}
          />
        </Column>
        <Column lg={8} md={4} sm={4}>
          <TextInput
            id="trap-count"
            type="number"
            min={1}
            step={1}
            labelText={intl.formatMessage({ id: "vector.trapCount" })}
            helperText={intl.formatMessage({ id: "vector.trapCount.helper" })}
            value={fields.vecTrapCount || ""}
            disabled={isReadOnly}
            onChange={(event) => setField("vecTrapCount", event.target.value)}
          />
        </Column>
        <Column lg={8} md={4} sm={4}>
          <TextInput
            id="trap-nights"
            type="number"
            min={1}
            step={1}
            labelText={intl.formatMessage({ id: "vector.trapNights" })}
            helperText={intl.formatMessage({ id: "vector.trapNights.helper" })}
            value={fields.vecTrapNights || ""}
            disabled={isReadOnly}
            onChange={(event) => setField("vecTrapNights", event.target.value)}
          />
        </Column>
        {deploymentInputs(
          "vecDeploymentStart",
          start,
          "vector.collectionLot.deploymentStart",
          "vector.collectionLot.deploymentStart.time",
        )}
        {deploymentInputs(
          "vecDeploymentEnd",
          end,
          "vector.collectionLot.deploymentEnd",
          "vector.collectionLot.deploymentEnd.time",
        )}
        {(deploymentReversed(start, end) ||
          deploymentHalfKnown(start, end)) && (
          <Column lg={16} md={8} sm={4}>
            <InlineNotification
              kind="warning"
              lowContrast
              hideCloseButton
              role="status"
              title={intl.formatMessage({
                id: deploymentReversed(start, end)
                  ? "vector.collectionLot.deploymentWindow.warning"
                  : "vector.collectionLot.deploymentWindow.incomplete",
              })}
            />
          </Column>
        )}
        <Column lg={8} md={4} sm={4}>
          <div className="trap-temperature">
            <TextInput
              id="trap-storage-temperature"
              type="number"
              step="0.1"
              labelText={intl.formatMessage({
                id: "vector.collectionLot.storageTemperatureC",
              })}
              value={temperature}
              disabled={isReadOnly}
              warn={temperatureOutsideRange(temperature)}
              warnText={intl.formatMessage(
                { id: "vector.collectionLot.storageTemperatureC.range" },
                {
                  min: STORAGE_TEMPERATURE_RANGE.min,
                  max: STORAGE_TEMPERATURE_RANGE.max,
                },
              )}
              onChange={(event) =>
                setField("vecStorageTemperatureC", event.target.value)
              }
            />
            <span className="trap-temperature-unit" aria-hidden="true">
              <FormattedMessage id="vector.collectionLot.storageTemperatureC.unit" />
            </span>
          </div>
        </Column>
      </Grid>
    </Tile>
  );
};

export default TrapConfigurationSection;
