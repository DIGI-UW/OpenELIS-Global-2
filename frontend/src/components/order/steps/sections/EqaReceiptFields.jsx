import React, { useEffect, useRef, useState } from "react";
import { FormattedMessage, useIntl } from "react-intl";
import { Checkbox, Column, Grid, TextInput } from "@carbon/react";
import {
  fetchFromOpenElisServer,
  getFromOpenElisServer,
} from "../../../utils/Utils";
import { eqaReceiptNoteMissing } from "../../../eqa/eqaReceipt";
import SearchableSelect from "../../../common/SearchableSelect";

/**
 * The panel receipt an EQA order records when it names a cycle: the inbound
 * consignment it takes delivery of, the temperature on arrival, and whether
 * the panel arrived intact, with the note a damaged panel needs. The order
 * save records it in the same transaction. A receipt already on file for the
 * cycle is shown instead of the fields, since saving again changes nothing.
 * The lookup answers 404 while none is on file, the usual case for a panel
 * just arriving, which is not an error.
 *
 * Consignments linked to the chosen cycle come first; a box imported before
 * the cycle existed, or for another cycle, stays selectable.
 *
 * Moved here from the retired Add Order screen's EQA form (OGC-1239).
 */
const EqaReceiptFields = ({ sampleOrderItems, updateOrder, isReadOnly }) => {
  const intl = useIntl();
  const mounted = useRef(true);
  const [inboundBoxes, setInboundBoxes] = useState([]);
  const [existingReceipt, setExistingReceipt] = useState(null);

  const cycleId = sampleOrderItems.eqaCycleId || "";
  const enrollmentId = sampleOrderItems.eqaProgramId || "";

  useEffect(() => {
    mounted.current = true;
    getFromOpenElisServer(
      "/rest/shipping-box/by-state/IN_TRANSIT",
      (response) => {
        if (mounted.current && Array.isArray(response)) {
          setInboundBoxes(response);
        }
      },
    );
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    if (!cycleId || !enrollmentId) {
      return;
    }
    fetchFromOpenElisServer(
      `/rest/eqa/cycles/${encodeURIComponent(cycleId)}/receipt?labEnrollmentId=${encodeURIComponent(enrollmentId)}`,
    )
      .then((response) => {
        if (mounted.current) {
          setExistingReceipt(response?.id ? response : null);
        }
      })
      .catch((error) => {
        if (error?.status !== 404) {
          console.error(error);
        }
        if (mounted.current) {
          setExistingReceipt(null);
        }
      });
  }, [cycleId, enrollmentId]);

  const receiptOnFile =
    existingReceipt && String(existingReceipt.cycleId) === String(cycleId)
      ? existingReceipt
      : null;

  const consignments = [...inboundBoxes]
    .sort((a, b) => {
      const aMatch = String(a.eqaCycleId) === String(cycleId) ? 0 : 1;
      const bMatch = String(b.eqaCycleId) === String(cycleId) ? 0 : 1;
      return aMatch - bMatch || String(a.boxId).localeCompare(String(b.boxId));
    })
    .map((box) => ({
      id: box.id,
      boxId: box.boxId,
      label:
        box.boxId +
        (String(box.eqaCycleId) === String(cycleId)
          ? ` · ${intl.formatMessage({ id: "eqa.order.receipt.consignment.thisCycle" })}`
          : "") +
        (box.destinationFacilityName
          ? ` · ${box.destinationFacilityName}`
          : ""),
    }));
  const selectedBox = consignments.find(
    (box) => String(box.id) === String(sampleOrderItems.eqaShippingBoxId || ""),
  );

  return (
    <div className="eqa-receipt" data-testid="eqa-receipt">
      <h5>
        <FormattedMessage id="eqa.order.receipt.title" />
      </h5>
      {receiptOnFile ? (
        <p data-testid="eqa-receipt-on-file">
          <FormattedMessage
            id="eqa.order.receipt.recorded"
            values={{ date: receiptOnFile.receivedDate }}
          />
          {receiptOnFile.boxCode && (
            <>
              {" "}
              <FormattedMessage
                id="eqa.order.receipt.referenceRecorded"
                values={{ code: receiptOnFile.boxCode }}
              />
            </>
          )}
        </p>
      ) : (
        <Grid>
          <Column lg={16} md={8} sm={4}>
            <SearchableSelect
              id="eqaShippingBoxId"
              labelText={intl.formatMessage({
                id: "eqa.order.receipt.consignment",
              })}
              helperText={intl.formatMessage({
                id: "eqa.order.receipt.consignment.help",
              })}
              placeholder={intl.formatMessage({
                id: "eqa.order.receipt.consignment.none",
              })}
              options={consignments.map((box) => ({
                id: String(box.id),
                value: box.label,
              }))}
              value={sampleOrderItems.eqaShippingBoxId || ""}
              onChange={(boxId) => updateOrder({ eqaShippingBoxId: boxId })}
              disabled={isReadOnly}
            />
          </Column>
          {selectedBox && (
            <Column lg={16} md={8} sm={4}>
              <TextInput
                id="eqaShipmentReference"
                readOnly
                labelText={intl.formatMessage({
                  id: "eqa.order.receipt.reference",
                })}
                value={selectedBox.boxId}
              />
            </Column>
          )}
          <Column lg={8} md={4} sm={4}>
            <TextInput
              id="eqaReceivedTempC"
              type="number"
              labelText={intl.formatMessage({
                id: "eqa.order.receipt.tempC",
              })}
              value={sampleOrderItems.eqaReceivedTempC || ""}
              onChange={(e) =>
                updateOrder({ eqaReceivedTempC: e.target.value })
              }
              disabled={isReadOnly}
            />
          </Column>
          <Column lg={8} md={4} sm={4}>
            <Checkbox
              id="eqaIntegrityOk"
              labelText={intl.formatMessage({
                id: "eqa.order.receipt.integrityOk",
              })}
              checked={sampleOrderItems.eqaIntegrityOk !== false}
              onChange={(_event, { checked }) =>
                updateOrder({ eqaIntegrityOk: checked })
              }
              disabled={isReadOnly}
            />
          </Column>
          <Column lg={16} md={8} sm={4}>
            <TextInput
              id="eqaIntegrityNotes"
              labelText={intl.formatMessage({
                id: "eqa.order.receipt.notes",
              })}
              invalid={eqaReceiptNoteMissing({ sampleOrderItems })}
              invalidText={intl.formatMessage({
                id: "eqa.order.receipt.notes.required",
              })}
              value={sampleOrderItems.eqaIntegrityNotes || ""}
              onChange={(e) =>
                updateOrder({ eqaIntegrityNotes: e.target.value })
              }
              disabled={isReadOnly}
            />
          </Column>
        </Grid>
      )}
    </div>
  );
};

export default EqaReceiptFields;
