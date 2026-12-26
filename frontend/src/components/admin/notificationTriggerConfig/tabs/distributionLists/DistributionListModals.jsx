import React, { useState } from "react";
import {
  InlineNotification,
  Modal,
  Stack,
  TextArea,
  TextInput,
  Toggle,
} from "@carbon/react";
import { useIntl } from "react-intl";
import StaleSaveNotice, {
  isStaleConflict,
} from "../../../../common/StaleSaveNotice";
import {
  LISTS_URL,
  fieldRefusal,
  isEmail,
  isPhone,
  listBody,
  memberBody,
  sendJson,
} from "./distributionListApi";

/**
 * Adds a list, or edits one's name, description and "May receive patient
 * identifiers". Rendered only while open, so each opening starts from the list
 * as loaded. onSaved runs after a save; onRefresh, after a refused stale save,
 * only reloads, because nothing was saved.
 */
export function ListModal({ list, onClose, onSaved, onRefresh }) {
  const intl = useIntl();
  const isEdit = !!list;
  const [name, setName] = useState(list ? list.name : "");
  const [description, setDescription] = useState(
    list && list.description ? list.description : "",
  );
  const [identifiers, setIdentifiers] = useState(
    !!(list && list.mayReceiveIdentifiers),
  );
  const [errors, setErrors] = useState({});
  const [stale, setStale] = useState(false);
  const [failed, setFailed] = useState(false);
  const [saving, setSaving] = useState(false);

  const submit = () => {
    if (!name.trim()) {
      setErrors({
        name: intl.formatMessage({
          id: "admin.notifications.lists.nameRequired",
        }),
      });
      return;
    }
    setErrors({});
    setFailed(false);
    setSaving(true);
    const changes = {
      name: name.trim(),
      description,
      mayReceiveIdentifiers: identifiers,
    };
    const body = isEdit ? listBody(list, changes) : changes;
    sendJson(
      isEdit ? "PUT" : "POST",
      isEdit ? `${LISTS_URL}/${list.id}` : LISTS_URL,
      body,
      (status, answer) => {
        setSaving(false);
        if (status >= 200 && status < 300) {
          onSaved();
          return;
        }
        if (isStaleConflict(status, answer)) {
          setStale(true);
          return;
        }
        const refusal = fieldRefusal(status, answer, intl);
        if (refusal) {
          setErrors({ [refusal.field]: refusal.text });
        } else {
          setFailed(true);
        }
      },
    );
  };

  return (
    <Modal
      open
      size="sm"
      onRequestClose={onClose}
      onRequestSubmit={submit}
      primaryButtonDisabled={saving}
      modalHeading={intl.formatMessage({
        id: isEdit
          ? "admin.notifications.lists.edit"
          : "admin.notifications.lists.add",
      })}
      primaryButtonText={intl.formatMessage({ id: "label.button.save" })}
      secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
    >
      <Stack gap={5}>
        <TextInput
          id="list-name"
          labelText={intl.formatMessage({ id: "common.name" })}
          value={name}
          maxLength={100}
          invalid={!!errors.name}
          invalidText={errors.name}
          onChange={(e) => setName(e.target.value)}
        />
        <TextArea
          id="list-description"
          labelText={intl.formatMessage({ id: "common.description" })}
          value={description}
          maxCount={500}
          enableCounter
          invalid={!!errors.description}
          invalidText={errors.description}
          onChange={(e) => setDescription(e.target.value)}
        />
        <Toggle
          id="list-identifiers"
          labelText={intl.formatMessage({
            id: "admin.notifications.lists.identifiers",
          })}
          labelA={intl.formatMessage({ id: "label.no" })}
          labelB={intl.formatMessage({ id: "label.yes" })}
          toggled={identifiers}
          onToggle={(checked) => setIdentifiers(checked)}
        />
        <p className="cds--form__helper-text">
          {intl.formatMessage({
            id: "admin.notifications.lists.identifiers.helper",
          })}
        </p>
        {stale && (
          <StaleSaveNotice testId="list-stale-save" onRefresh={onRefresh} />
        )}
        {failed && (
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            title={intl.formatMessage({ id: "error.title" })}
            subtitle={intl.formatMessage({
              id: "admin.notifications.lists.saveFailed",
            })}
          />
        )}
      </Stack>
    </Modal>
  );
}

/**
 * Adds a member to a list, or edits one. A member needs a name and an email
 * address or a phone number. onSaved runs after a save; onRefresh, after a
 * refused stale save, only reloads, because nothing was saved.
 */
export function MemberModal({ listId, member, onClose, onSaved, onRefresh }) {
  const intl = useIntl();
  const isEdit = !!member;
  const [name, setName] = useState(member ? member.name : "");
  const [email, setEmail] = useState(
    member && member.email ? member.email : "",
  );
  const [phone, setPhone] = useState(
    member && member.phone ? member.phone : "",
  );
  const [errors, setErrors] = useState({});
  const [stale, setStale] = useState(false);
  const [failed, setFailed] = useState(false);
  const [saving, setSaving] = useState(false);

  const message = (id) => intl.formatMessage({ id });

  const check = () => {
    const found = {};
    if (!name.trim()) {
      found.name = message("admin.notifications.lists.member.nameRequired");
    }
    if (!email.trim() && !phone.trim()) {
      found.email = message("admin.notifications.lists.member.needAddress");
      found.phone = found.email;
    }
    if (email.trim() && !isEmail(email.trim())) {
      found.email = message("admin.notifications.lists.member.emailInvalid");
    }
    if (phone.trim() && !isPhone(phone.trim())) {
      found.phone = message("admin.notifications.lists.member.phoneInvalid");
    }
    return found;
  };

  const submit = () => {
    const found = check();
    setErrors(found);
    if (Object.keys(found).length > 0) {
      return;
    }
    setFailed(false);
    setSaving(true);
    const changes = {
      name: name.trim(),
      email: email.trim(),
      phone: phone.trim(),
    };
    sendJson(
      isEdit ? "PUT" : "POST",
      isEdit
        ? `${LISTS_URL}/${listId}/members/${member.id}`
        : `${LISTS_URL}/${listId}/members`,
      isEdit ? memberBody(member, changes) : changes,
      (status, answer) => {
        setSaving(false);
        if (status >= 200 && status < 300) {
          onSaved();
          return;
        }
        if (isStaleConflict(status, answer)) {
          setStale(true);
          return;
        }
        const refusal = fieldRefusal(status, answer, intl);
        if (refusal && refusal.field === "address") {
          setErrors({ email: refusal.text, phone: refusal.text });
        } else if (refusal) {
          setErrors({ [refusal.field]: refusal.text });
        } else {
          setFailed(true);
        }
      },
    );
  };

  return (
    <Modal
      open
      size="sm"
      onRequestClose={onClose}
      onRequestSubmit={submit}
      primaryButtonDisabled={saving}
      modalHeading={message(
        isEdit
          ? "admin.notifications.lists.member.editTitle"
          : "admin.notifications.lists.addMember",
      )}
      primaryButtonText={message("label.button.save")}
      secondaryButtonText={message("label.button.cancel")}
    >
      <Stack gap={5}>
        <TextInput
          id="member-name"
          labelText={message("common.name")}
          value={name}
          maxLength={100}
          invalid={!!errors.name}
          invalidText={errors.name}
          onChange={(e) => setName(e.target.value)}
        />
        <TextInput
          id="member-email"
          type="email"
          labelText={message("common.email")}
          value={email}
          maxLength={100}
          invalid={!!errors.email}
          invalidText={errors.email}
          onChange={(e) => setEmail(e.target.value)}
        />
        <TextInput
          id="member-phone"
          type="tel"
          labelText={message("admin.notifications.lists.member.phone")}
          value={phone}
          maxLength={20}
          invalid={!!errors.phone}
          invalidText={errors.phone}
          onChange={(e) => setPhone(e.target.value)}
        />
        {stale && (
          <StaleSaveNotice testId="member-stale-save" onRefresh={onRefresh} />
        )}
        {failed && (
          <InlineNotification
            kind="error"
            lowContrast
            hideCloseButton
            title={message("error.title")}
            subtitle={message("admin.notifications.lists.saveFailed")}
          />
        )}
      </Stack>
    </Modal>
  );
}
