import React, { useEffect, useState } from "react";
import { Button, FileUploaderButton, Modal, Tag } from "@carbon/react";
import { TrashCan } from "@carbon/icons-react";
import { FormattedMessage, useIntl } from "react-intl";
import ReferenceSection from "./ReferenceSection";
import SampleStatusBlock, { QuantitySnapshot } from "./SampleStatusBlock";
import {
  ScopedAttachment,
  attachmentVisibleOnRow as scopeVisible,
  scopedAttachmentUploadUrl,
} from "../attachmentScope";
import {
  deleteFromOpenElisServer,
  getFromOpenElisServer,
  postToOpenElisServerFormData,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
// the shipped programme-response renderer (programView/:id) — plain jsx
// eslint-disable-next-line @typescript-eslint/ban-ts-comment
// @ts-ignore
import QuestionnaireResponse from "../../common/QuestionnaireResponse";
// the shipped storage-location picker the old Results page opens inline —
// workflow-agnostic modal; the caller translates its confirm into the
// assign/move REST calls. Plain jsx/js, hence the ts-ignores.
// eslint-disable-next-line @typescript-eslint/ban-ts-comment
// @ts-ignore
import LocationPickerModal from "../../storage/LocationPicker/LocationPickerModal";
import {
  getDeepestLocationSelection,
  positionToCoordinate,
  // eslint-disable-next-line @typescript-eslint/ban-ts-comment
  // @ts-ignore
} from "../../storage/LocationPicker/locationSelectionMapper";
// eslint-disable-next-line @typescript-eslint/ban-ts-comment
// @ts-ignore
import { isStorageAssignmentSuccess } from "../../storage/LocationPicker/storageAssignmentResponse";
import { sampleItemStatusLabel } from "../../storage/sampleItemStatus";
// eslint-disable-next-line @typescript-eslint/ban-ts-comment
// @ts-ignore
import config from "../../../config.json";

/**
 * OGC-811 gallery parity — the reference-zone sections fed by the order
 * record: Order info (clinician / priority / collection), Programme info, and
 * Attachments, plus the per-item Storage section. Everything loads lazily from
 * shipped endpoints when the panel expands; sections with no content are not
 * mounted (FR-C5).
 */

/** FHIR QuestionnaireResponse — the programme's captured answers. */
interface ProgramQuestionnaireResponse {
  item?: unknown[];
}

interface SampleOrderItems {
  providerFirstName?: string;
  providerLastName?: string;
  providerWorkPhone?: string;
  referringSiteName?: string;
  referringSiteDepartmentName?: string;
  priority?: string;
  collectionDate?: string;
  receivedDateForDisplay?: string;
  program?: string;
  additionalQuestions?: ProgramQuestionnaireResponse;
}

export interface OrderContext {
  sampleOrderItems?: SampleOrderItems;
  loaded: boolean;
}

/** one fetch per accession, shared by the order-fed sections */
export const useOrderContext = (accessionNumber?: string): OrderContext => {
  const [state, setState] = useState<OrderContext>({ loaded: false });
  useEffect(() => {
    if (!accessionNumber) {
      setState({ loaded: true });
      return undefined;
    }
    let active = true;
    getFromOpenElisServer(
      `/rest/order/search?labNumber=${accessionNumber}`,
      (body: { sampleOrderItems?: SampleOrderItems }) => {
        if (active) {
          setState({ sampleOrderItems: body?.sampleOrderItems, loaded: true });
        }
      },
    );
    return () => {
      active = false;
    };
  }, [accessionNumber]);
  return state;
};

const KV: React.FC<{ labelKey: string; value?: React.ReactNode }> = ({
  labelKey,
  value,
}) =>
  value ? (
    <div>
      <span className="cds--label">
        <FormattedMessage id={labelKey} />
      </span>
      <span>{value}</span>
    </div>
  ) : null;

interface SectionProps {
  open: boolean;
  onToggle: (open: boolean) => void;
}

export const OrderInfoSection: React.FC<
  SectionProps & {
    order: OrderContext;
    sampleType?: string;
    receivedDate?: string;
    technician?: string;
  }
> = ({ open, onToggle, order, sampleType, receivedDate, technician }) => {
  const items = order.sampleOrderItems || {};
  const clinician = [items.providerFirstName, items.providerLastName]
    .filter(Boolean)
    .join(" ");
  const site = [items.referringSiteName, items.referringSiteDepartmentName]
    .filter(Boolean)
    .join(" — ");
  const summary = [clinician, items.priority, site].filter(Boolean).join(" · ");
  return (
    <ReferenceSection
      sectionId="orderInfo"
      title={<FormattedMessage id="label.results.section.orderInfo" />}
      summary={
        summary || [sampleType, receivedDate].filter(Boolean).join(" · ")
      }
      open={open}
      onToggle={onToggle}
    >
      <div className="unifiedRefGrid">
        <KV labelKey="label.results.order.clinician" value={clinician} />
        <KV
          labelKey="label.results.order.phone"
          value={items.providerWorkPhone}
        />
        <KV labelKey="label.results.order.site" value={site} />
        <KV labelKey="label.results.order.priority" value={items.priority} />
        <KV
          labelKey="label.results.order.collection"
          value={items.collectionDate}
        />
        <KV labelKey="label.results.receivedDate" value={receivedDate} />
        <KV labelKey="label.results.sampleType" value={sampleType} />
        <KV labelKey="label.results.technician" value={technician} />
      </div>
    </ReferenceSection>
  );
};

export const ProgrammeSection: React.FC<
  SectionProps & {
    order: OrderContext;
    eqaSample?: boolean;
    eqaPriority?: string;
  }
> = ({ open, onToggle, order, eqaSample, eqaPriority }) => {
  const program = order.sampleOrderItems?.program;
  const capturedAnswers = order.sampleOrderItems?.additionalQuestions;
  if (!order.loaded || (!program && !eqaSample)) {
    return null;
  }
  return (
    <ReferenceSection
      sectionId="program"
      title={<FormattedMessage id="label.results.section.program" />}
      summary={program || (eqaSample ? "EQA" : "")}
      open={open}
      onToggle={onToggle}
    >
      <div className="unifiedRefGrid">
        <KV labelKey="label.results.program.name" value={program} />
        {eqaSample && (
          <div>
            <span className="cds--label">
              <FormattedMessage id="label.results.program.eqa" />
            </span>
            <Tag type="purple" size="sm">
              EQA{eqaPriority ? ` · ${eqaPriority}` : ""}
            </Tag>
          </div>
        )}
      </div>
      {/* the programme's captured answers, rendered exactly as programView/:id
          renders them (shared QuestionnaireResponse component) */}
      {capturedAnswers?.item && capturedAnswers.item.length > 0 && (
        <div
          className="unifiedProgramAnswers"
          data-testid="program-captured-data"
        >
          <span className="cds--label">
            <FormattedMessage id="label.results.program.capturedData" />
          </span>
          <QuestionnaireResponse questionnaireResponse={capturedAnswers} />
        </div>
      )}
      <div className="unifiedHistoryFootnote">
        <FormattedMessage id="label.results.program.readonly" />
      </div>
    </ReferenceSection>
  );
};

interface StorageLocation extends QuantitySnapshot {
  status?: string;
  hierarchicalPath?: string;
  positionCoordinate?: string;
  notes?: string;
}

export interface LocationPickerConfirm {
  selection: Record<string, unknown>;
  position: unknown;
  reason?: string;
  notes?: string;
}

/**
 * The confirm-to-REST translation inherited from the old Results page: deepest
 * assignable level wins, movement (a location already exists) goes to /move
 * with a defaulted reason, first assignment goes to /assign. Returns null
 * when nothing assignable was selected.
 */
export const storageAssignmentRequest = (
  sampleItemId: string,
  isMovement: boolean,
  confirm: LocationPickerConfirm,
): { url: string; body: Record<string, unknown> } | null => {
  const deepest = getDeepestLocationSelection(confirm.selection || {}, {
    requireAssignable: true,
  });
  if (!deepest) {
    return null;
  }
  const body: Record<string, unknown> = {
    sampleItemId,
    locationId: String(deepest.value.id),
    locationType: deepest.type,
    positionCoordinate: positionToCoordinate(confirm.position) || "",
    notes: confirm.notes || "",
  };
  if (isMovement) {
    body.reason = confirm.reason || "Reassignment from result entry workflow";
  }
  return {
    url: isMovement
      ? "/rest/storage/sample-items/move"
      : "/rest/storage/sample-items/assign",
    body,
  };
};

export const StorageSection: React.FC<
  SectionProps & {
    sampleItemId?: string;
    accessionNumber?: string;
    sampleType?: string;
    editable?: boolean;
    actions?: React.ReactNode;
    /** Changes when another section changed the item, such as an aliquot taken. */
    refreshToken?: number;
  }
> = ({
  open,
  onToggle,
  sampleItemId,
  accessionNumber,
  sampleType,
  editable,
  actions,
  refreshToken,
}) => {
  const intl = useIntl();
  const [location, setLocation] = useState<StorageLocation | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [pickerOpen, setPickerOpen] = useState(false);
  const [saveError, setSaveError] = useState("");
  useEffect(() => {
    if (!sampleItemId) {
      return;
    }
    getFromOpenElisServer(
      `/rest/storage/sample-items/${sampleItemId}`,
      (body: StorageLocation) => setLocation(body || {}),
    );
  }, [sampleItemId, refreshKey, refreshToken]);
  if (!sampleItemId) {
    return null;
  }
  const path = location?.hierarchicalPath || "";

  // storage stays analysis/sample-item-level, shared by all component rows
  const handlePickerConfirm = (confirm: LocationPickerConfirm) => {
    const request = storageAssignmentRequest(
      sampleItemId,
      Boolean(path),
      confirm,
    );
    if (!request) {
      setSaveError(
        intl.formatMessage({
          id: "storage.location.assigned.error",
          defaultMessage: "Failed to assign location",
        }),
      );
      return;
    }
    postToOpenElisServerJsonResponse(
      request.url,
      JSON.stringify(request.body),
      (response: Record<string, unknown> | undefined) => {
        if (isStorageAssignmentSuccess(response)) {
          setSaveError("");
          setPickerOpen(false);
          setRefreshKey((k) => k + 1);
        } else {
          setSaveError(
            (response?.message as string) ||
              intl.formatMessage({
                id: "storage.location.assigned.error",
                defaultMessage: "Failed to assign location",
              }),
          );
        }
      },
    );
  };

  return (
    <ReferenceSection
      sectionId="storage"
      title={<FormattedMessage id="label.results.section.storage" />}
      summary={
        path || intl.formatMessage({ id: "label.results.storage.unassigned" })
      }
      open={open}
      onToggle={onToggle}
    >
      <div className="unifiedRefGrid">
        <KV
          labelKey="label.results.storage.location"
          value={
            path ||
            intl.formatMessage({ id: "label.results.storage.unassigned" })
          }
        />
        <KV
          labelKey="label.results.storage.position"
          value={location?.positionCoordinate}
        />
        <KV labelKey="label.results.storage.notes" value={location?.notes} />
      </div>
      <Button
        kind="secondary"
        size="sm"
        className="unifiedFieldSpacer"
        onClick={() => setPickerOpen(true)}
        data-testid="storage-location-button"
      >
        <FormattedMessage
          id={
            path
              ? "label.results.storage.moveLocation"
              : "label.results.storage.assignLocation"
          }
        />
      </Button>
      {saveError && <div className="unifiedSampleStatusError">{saveError}</div>}
      {pickerOpen && (
        <LocationPickerModal
          isOpen={pickerOpen}
          occupantType="SAMPLE_ITEM"
          occupant={{
            label: accessionNumber || "",
            type: sampleType || "",
            status: sampleItemStatusLabel(location?.status, intl),
          }}
          currentLocation={
            path
              ? {
                  selection: {},
                  hierarchicalPath: path,
                  position: location?.positionCoordinate
                    ? { mode: "text", value: location.positionCoordinate }
                    : null,
                }
              : null
          }
          onConfirm={handlePickerConfirm}
          onCancel={() => setPickerOpen(false)}
        />
      )}
      {location && (
        <SampleStatusBlock
          sampleItemId={sampleItemId}
          snapshot={location}
          editable={Boolean(editable)}
          onChanged={() => setRefreshKey((k) => k + 1)}
        />
      )}
      {actions}
    </ReferenceSection>
  );
};

type AttachmentDto = ScopedAttachment;

export { attachmentVisibleOnRow } from "../attachmentScope";

const ATTACHMENT_MAX_SIZE = 10 * 1024 * 1024;
const ATTACHMENT_ACCEPT = [
  "application/pdf",
  "image/jpeg",
  "image/png",
  "image/tiff",
];

export const AttachmentsSection: React.FC<
  SectionProps & {
    accessionNumber?: string;
    analysisId?: string;
    componentId?: string;
    editable?: boolean;
  }
> = ({
  open,
  onToggle,
  accessionNumber,
  analysisId,
  componentId,
  editable,
}) => {
  const intl = useIntl();
  const [files, setFiles] = useState<AttachmentDto[] | null>(null);
  const [uploading, setUploading] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<AttachmentDto | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState("");
  const loadFiles = React.useCallback(() => {
    if (!accessionNumber) {
      return;
    }
    getFromOpenElisServer(
      `/rest/order/${accessionNumber}/attachments`,
      (body: AttachmentDto[]) => setFiles(Array.isArray(body) ? body : []),
    );
  }, [accessionNumber]);
  useEffect(loadFiles, [loadFiles]);
  if (!accessionNumber) {
    return null;
  }
  const visibleFiles = (files || []).filter((file) =>
    scopeVisible(file, analysisId, componentId),
  );
  const count = visibleFiles.length;
  const sizeLabel = (bytes?: number) =>
    bytes ? `${Math.max(1, Math.round(bytes / 1024))} KB` : "";

  const handleUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) {
      return;
    }
    if (file.size > ATTACHMENT_MAX_SIZE) {
      setError(
        intl.formatMessage({ id: "label.results.attachments.tooLarge" }),
      );
      return;
    }
    setError("");
    setUploading(true);
    const formData = new FormData();
    formData.append("files", file, file.name);
    postToOpenElisServerFormData(
      scopedAttachmentUploadUrl(accessionNumber, analysisId, componentId),
      formData,
      (status: number) => {
        setUploading(false);
        if (status >= 200 && status < 300) {
          loadFiles();
        } else {
          setError(
            intl.formatMessage({
              id: "label.results.attachments.uploadFailed",
            }),
          );
        }
      },
    );
  };

  const handleConfirmDelete = () => {
    if (!deleteTarget || deleting) {
      return;
    }
    setDeleting(true);
    setError("");
    deleteFromOpenElisServer(
      `/rest/order/attachments/${encodeURIComponent(deleteTarget.id)}`,
      (status: number) => {
        setDeleting(false);
        setDeleteTarget(null);
        if (status >= 200 && status < 300) {
          loadFiles();
        } else {
          setError(
            intl.formatMessage({
              id: "order.attachment.delete.failed",
            }),
          );
        }
      },
    );
  };

  return (
    <ReferenceSection
      sectionId="attachments"
      title={<FormattedMessage id="label.results.section.attachments" />}
      summary={
        count > 0
          ? intl.formatMessage(
              { id: "label.results.attachments.summary" },
              { 0: count },
            )
          : intl.formatMessage({ id: "label.results.attachments.none" })
      }
      open={open}
      onToggle={onToggle}
    >
      {visibleFiles.map((file) => (
        <div className="unifiedHistoryRow" key={file.id}>
          <span className="unifiedHistoryDetail">
            {file.fileName}
            <span className="unifiedHistoryFootnote">
              {" "}
              {sizeLabel(file.fileSizeBytes)}
              {file.uploadedAt ? ` · ${file.uploadedAt}` : ""}
            </span>
          </span>
          <Tag size="sm" type={file.analysisId ? "blue" : "purple"}>
            <FormattedMessage
              id={
                file.analysisId
                  ? "label.results.attachments.resultsScope"
                  : "label.results.attachments.orderScope"
              }
            />
          </Tag>
          <Button
            kind="ghost"
            size="sm"
            onClick={() =>
              window.open(
                `${config.serverBaseUrl}/rest/order/attachments/${file.id}/view`,
                "_blank",
              )
            }
          >
            <FormattedMessage id="label.results.attachments.view" />
          </Button>
          <Button
            kind="ghost"
            size="sm"
            onClick={() =>
              window.open(
                `${config.serverBaseUrl}/rest/order/attachments/${file.id}/download`,
                "_blank",
              )
            }
          >
            <FormattedMessage id="label.results.attachments.download" />
          </Button>
          {editable !== false &&
            Boolean(file.analysisId) &&
            (!analysisId || String(file.analysisId) === String(analysisId)) && (
              <Button
                kind="ghost"
                size="sm"
                hasIconOnly
                renderIcon={TrashCan}
                iconDescription={intl.formatMessage({
                  id: "order.attachment.action.delete",
                  defaultMessage: "Delete attachment",
                })}
                data-testid={`attachment-delete-${file.id}`}
                onClick={() => {
                  setError("");
                  setDeleteTarget(file);
                }}
              />
            )}
        </div>
      ))}
      {count === 0 && (
        <div className="unifiedHistoryFootnote">
          <FormattedMessage id="label.results.attachments.empty" />
        </div>
      )}
      {/* Results entry offers upload whatever the row's edit state, as the old
          page did; a review-only caller (validation) passes editable={false}
          and gets the list without the button. */}
      {editable !== false && (
        <div className="unifiedFieldSpacer">
          <FileUploaderButton
            labelText={intl.formatMessage({
              id: "label.results.attachments.add",
            })}
            accept={ATTACHMENT_ACCEPT}
            multiple={false}
            disabled={uploading}
            onChange={handleUpload}
            disableLabelChanges
            size="sm"
            data-testid="attachment-upload"
          />
        </div>
      )}
      {error && <div className="unifiedSampleStatusError">{error}</div>}
      {deleteTarget && (
        <Modal
          open={Boolean(deleteTarget)}
          modalHeading={intl.formatMessage({
            id: "order.attachment.delete.confirm.title",
            defaultMessage: "Delete attachment",
          })}
          primaryButtonText={intl.formatMessage({
            id: "label.delete",
            defaultMessage: "Delete",
          })}
          secondaryButtonText={intl.formatMessage({
            id: "label.cancel",
            defaultMessage: "Cancel",
          })}
          danger
          size="sm"
          primaryButtonDisabled={deleting}
          onRequestClose={() => {
            if (!deleting) {
              setDeleteTarget(null);
            }
          }}
          onRequestSubmit={handleConfirmDelete}
        >
          <p>
            <FormattedMessage
              id="order.attachment.delete.confirm.body"
              defaultMessage='Are you sure you want to delete "{fileName}"? This cannot be undone.'
              values={{ fileName: deleteTarget.fileName || "" }}
            />
          </p>
        </Modal>
      )}
    </ReferenceSection>
  );
};
