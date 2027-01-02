import React, { useState } from "react";
import { useIntl } from "react-intl";
import { Button, Link, Modal } from "@carbon/react";
import { maintenanceCertificateUrl } from "../../../services/analyzerMaintenanceService";
import { datePart } from "./maintenanceText";

const Field = ({ label, children, testId }) => (
  <div className="maintenance-detail__field" data-testid={testId}>
    <span className="maintenance-detail__label">{label}</span>
    <span className="maintenance-detail__value">{children}</span>
  </div>
);

/**
 * The expanded row of an event (OGC-1015 FR-B2, FR-B4, FR-B6, FR-B7): who did
 * it, its certificate with view and download, who verified it or the Verify
 * action, and Edit fields, Log a correction and Archive or Unarchive. Verify is
 * offered only to a second person; archiving asks first. A retired instrument
 * takes no new event, so its verified events offer no correction.
 *
 * Props: event, correctsDate, currentUserId, canLog, canVerify,
 * instrumentRetired, busy, onVerify(event), onEdit(event), onCorrect(event),
 * onArchive(event), onUnarchive(event).
 */
const MaintenanceEventDetail = ({
  event,
  correctsDate,
  currentUserId,
  canLog,
  canVerify,
  instrumentRetired = false,
  busy,
  onVerify,
  onEdit,
  onCorrect,
  onArchive,
  onUnarchive,
}) => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const [confirmingArchive, setConfirmingArchive] = useState(false);
  const verified = !!event.verifiedByUserId;
  const me = String(currentUserId || "");
  const isOwnEvent =
    me !== "" &&
    (me === String(event.performedByUserId || "") ||
      me === String(event.loggedByUserId || ""));
  const canOfferVerify =
    canVerify &&
    !verified &&
    !event.archived &&
    event.outcome === "COMPLETED" &&
    !isOwnEvent;
  const performer = [event.performedByName, event.vendor]
    .filter(Boolean)
    .join(", ");

  return (
    <div
      className="maintenance-detail"
      data-testid={`maintenance-detail-${event.id}`}
    >
      <div className="maintenance-detail__fields">
        <Field
          label={t("label.analyzer.maintenance.form.performedBy")}
          testId="maintenance-detail-performer"
        >
          {performer || t("analyzer.maintenance.notRecorded")}
        </Field>
        {event.certificateNumber || event.certificateFileName ? (
          <Field
            label={t("analyzer.maintenance.certificate")}
            testId="maintenance-detail-certificate"
          >
            {[
              event.certificateNumber,
              event.certificateIssuer &&
                t("analyzer.maintenance.issuedByValue", {
                  issuer: event.certificateIssuer,
                }),
            ]
              .filter(Boolean)
              .join(", ")}
            {event.certificateFileName && (
              <span
                className="maintenance-detail__links"
                data-testid="maintenance-certificate-links"
              >
                <Link
                  href={maintenanceCertificateUrl(event.id)}
                  target="_blank"
                  rel="noopener noreferrer"
                  data-testid="maintenance-certificate-view"
                >
                  {t("analyzer.maintenance.viewCertificate")}
                </Link>
                <Link
                  href={maintenanceCertificateUrl(event.id, true)}
                  data-testid="maintenance-certificate-download"
                >
                  {t("analyzer.maintenance.downloadCertificate", {
                    name: event.certificateFileName,
                  })}
                </Link>
              </span>
            )}
          </Field>
        ) : null}
        <Field
          label={t("label.analyzer.maintenance.form.verifiedBy")}
          testId="maintenance-detail-verified"
        >
          {verified ? (
            t("analyzer.maintenance.byOn", {
              name: event.verifiedByName || event.verifiedByUserId,
              date: datePart(event.verifiedAt),
            })
          ) : (
            <>
              {t("label.analyzer.maintenance.notVerified")}
              {canOfferVerify && (
                <>
                  {" "}
                  <Button
                    size="sm"
                    kind="ghost"
                    disabled={busy}
                    onClick={() => onVerify(event)}
                    data-testid="maintenance-verify"
                  >
                    {t("analyzer.maintenance.verify")}
                  </Button>
                </>
              )}
              {canVerify &&
                isOwnEvent &&
                !event.archived &&
                event.outcome === "COMPLETED" && (
                  <span
                    className="maintenance-detail__hint"
                    data-testid="maintenance-verify-own"
                  >
                    {" "}
                    {t("validation.analyzer.maintenance.selfVerify")}
                  </span>
                )}
            </>
          )}
        </Field>
        <Field
          label={t("analyzer.maintenance.loggedBy")}
          testId="maintenance-detail-logged"
        >
          {t("analyzer.maintenance.byOn", {
            name: event.loggedByName || event.loggedByUserId,
            date: datePart(event.loggedAt),
          })}
        </Field>
        {event.downtimeHours !== null && event.downtimeHours !== undefined && (
          <Field label={t("label.analyzer.maintenance.form.downtime")}>
            {event.downtimeHours}
          </Field>
        )}
        {event.cost !== null && event.cost !== undefined && (
          <Field label={t("label.analyzer.maintenance.form.cost")}>
            {event.cost}
          </Field>
        )}
        {event.partsReplaced && (
          <Field label={t("label.analyzer.maintenance.form.partsReplaced")}>
            {event.partsReplaced}
          </Field>
        )}
        {event.correctsEventId && (
          <Field
            label={t("analyzer.maintenance.correctsLabel")}
            testId="maintenance-detail-corrects"
          >
            {t("analyzer.maintenance.corrects", {
              date: correctsDate || `#${event.correctsEventId}`,
            })}
          </Field>
        )}
        {event.archived && (
          <Field
            label={t("label.analyzer.maintenance.tag.archivedShort")}
            testId="maintenance-detail-archived"
          >
            {t("analyzer.maintenance.byOn", {
              name: event.archivedByName || "",
              date: datePart(event.archivedAt),
            })}
          </Field>
        )}
        {event.notes && (
          <Field
            label={t("label.analyzer.maintenance.form.notes")}
            testId="maintenance-detail-notes"
          >
            {event.notes}
          </Field>
        )}
      </div>
      {canLog && (
        <div className="maintenance-detail__actions">
          {!verified && !event.archived && (
            <Button
              size="sm"
              kind="tertiary"
              disabled={busy}
              onClick={() => onEdit(event)}
              data-testid="maintenance-edit-fields"
            >
              {t("analyzer.maintenance.editFields")}
            </Button>
          )}
          {verified && !event.archived && !instrumentRetired && (
            <Button
              size="sm"
              kind="tertiary"
              disabled={busy}
              onClick={() => onCorrect(event)}
              data-testid="maintenance-log-correction"
            >
              {t("analyzer.maintenance.logCorrection")}
            </Button>
          )}
          {event.archived ? (
            <Button
              size="sm"
              kind="ghost"
              disabled={busy}
              onClick={() => onUnarchive(event)}
              data-testid="maintenance-unarchive"
            >
              {t("label.analyzer.maintenance.form.unarchive")}
            </Button>
          ) : (
            <Button
              size="sm"
              kind="ghost"
              disabled={busy}
              onClick={() => setConfirmingArchive(true)}
              data-testid="maintenance-archive"
            >
              {t("label.analyzer.maintenance.form.archive")}
            </Button>
          )}
        </div>
      )}
      <Modal
        open={confirmingArchive}
        danger
        size="sm"
        modalHeading={t("analyzer.maintenance.archive.confirmTitle")}
        primaryButtonText={t("label.analyzer.maintenance.form.archive")}
        secondaryButtonText={t("label.analyzer.maintenance.form.cancel")}
        onRequestClose={() => setConfirmingArchive(false)}
        onRequestSubmit={() => {
          setConfirmingArchive(false);
          onArchive(event);
        }}
        data-testid="maintenance-archive-confirm"
      >
        <p>{t("analyzer.maintenance.archive.confirmBody")}</p>
      </Modal>
    </div>
  );
};

export default MaintenanceEventDetail;
