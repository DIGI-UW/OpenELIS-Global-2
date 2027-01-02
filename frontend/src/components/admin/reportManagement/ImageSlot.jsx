import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  Button,
  FileUploaderButton,
  FileUploaderItem,
  InlineLoading,
  InlineNotification,
} from "@carbon/react";
import { FormattedMessage, useIntl } from "react-intl";
import {
  IMAGE_TYPES,
  MAX_IMAGE_BYTES,
  loadImage,
  removeImage,
  uploadImage,
} from "./printSettings";

/**
 * One image of the patient report (RM-7): a thumbnail in the shape it prints,
 * a button to replace it and one to remove it. A replacement or removal saves
 * at once (RM-11); a file the page or the server refuses shows the uploader's
 * invalid state and changes nothing. An image that could not be loaded says
 * so, rather than claiming there is none.
 */
export default function ImageSlot({ name, shape, helpId }) {
  const intl = useIntl();
  const [image, setImage] = useState(undefined);
  const [busy, setBusy] = useState(false);
  const [picked, setPicked] = useState(null);
  const [notice, setNotice] = useState(null);
  const shown = useRef(true);

  const label = intl.formatMessage({
    id: `admin.reports.patient.image.${name}`,
  });
  const text = (id, values) =>
    intl.formatMessage({ id: `admin.reports.patient.image.${id}` }, values);

  const refresh = useCallback(
    () =>
      loadImage(name).then(
        (value) => shown.current && setImage(value),
        () => shown.current && setImage(null),
      ),
    [name],
  );

  useEffect(() => {
    shown.current = true;
    refresh();
    return () => {
      shown.current = false;
    };
  }, [refresh]);

  const choose = async (event) => {
    const file = event?.target?.files?.[0];
    if (event?.target) {
      event.target.value = "";
    }
    if (!file) {
      return;
    }
    setNotice(null);
    if (!IMAGE_TYPES.includes(file.type)) {
      setPicked({ name: file.name, error: text("invalidType") });
      return;
    }
    if (file.size > MAX_IMAGE_BYTES) {
      setPicked({ name: file.name, error: text("tooLarge") });
      return;
    }
    setPicked({ name: file.name });
    setBusy(true);
    let failure = null;
    try {
      await uploadImage(name, file);
      await refresh();
    } catch (refusal) {
      failure = refusal;
    }
    if (!shown.current) {
      return;
    }
    setBusy(false);
    if (failure) {
      setPicked({
        name: file.name,
        error: failure.reason
          ? text("refused", { reason: failure.reason })
          : text("failed"),
      });
      return;
    }
    setPicked(null);
    setNotice({ kind: "success", text: text("saved", { image: label }) });
  };

  const remove = async () => {
    setNotice(null);
    setPicked(null);
    setBusy(true);
    let removed = true;
    try {
      await removeImage(name);
      await refresh();
    } catch {
      removed = false;
    }
    if (!shown.current) {
      return;
    }
    setBusy(false);
    setNotice(
      removed
        ? { kind: "success", text: text("removed", { image: label }) }
        : { kind: "error", text: text("removeFailed") },
    );
  };

  return (
    <div className="reportManagement__imageSlot" data-testid={`image-${name}`}>
      <p className="cds--label">{label}</p>
      <div
        className={`reportManagement__thumb reportManagement__thumb--${shape}`}
      >
        {image === undefined && (
          <InlineLoading
            description={intl.formatMessage({ id: "loading.description" })}
          />
        )}
        {image === "" && (
          <span className="cds--label">
            <FormattedMessage id="admin.reports.patient.image.none" />
          </span>
        )}
        {image === null && (
          <span className="cds--label" role="alert">
            <FormattedMessage id="admin.reports.patient.image.loadFailed" />
          </span>
        )}
        {image && <img src={image} alt={text("alt", { image: label })} />}
      </div>
      <p className="cds--form__helper-text">
        <FormattedMessage id={helpId} />
      </p>
      <div className="reportManagement__imageActions">
        <FileUploaderButton
          labelText={text(image === "" ? "upload" : "replace")}
          buttonKind="tertiary"
          size="sm"
          accept={[".png", ".jpg", ".jpeg"]}
          multiple={false}
          disableLabelChanges
          disabled={busy || image === undefined}
          onChange={choose}
        />
        {image && (
          <Button kind="ghost" size="sm" disabled={busy} onClick={remove}>
            <FormattedMessage id="admin.reports.patient.image.remove" />
          </Button>
        )}
      </div>
      {picked && (
        <FileUploaderItem
          name={picked.name}
          size="sm"
          status={picked.error ? "edit" : "uploading"}
          invalid={Boolean(picked.error)}
          errorSubject={picked.error}
          iconDescription={text("dismiss")}
          onDelete={() => setPicked(null)}
        />
      )}
      {notice && (
        <InlineNotification
          kind={notice.kind}
          lowContrast
          role={notice.kind === "error" ? "alert" : "status"}
          title={notice.text}
          onClose={() => setNotice(null)}
        />
      )}
    </div>
  );
}
