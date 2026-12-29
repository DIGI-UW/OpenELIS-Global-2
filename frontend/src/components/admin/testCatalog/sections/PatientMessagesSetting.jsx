import React, { useEffect, useState } from "react";
import {
  InlineNotification,
  Select,
  SelectItem,
  SkeletonText,
} from "@carbon/react";
import { useIntl } from "react-intl";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";

const OPTIONS = [
  {
    value: "NOTICE_ONLY",
    labelId: "label.testCatalog.patientMessages.noticeOnly",
  },
  {
    value: "ON_REQUEST",
    labelId: "label.testCatalog.patientMessages.onRequest",
  },
  {
    value: "BY_DEFAULT",
    labelId: "label.testCatalog.patientMessages.byDefault",
  },
];

/**
 * OGC-1506 FR-F4: the test's Patient messages setting, which says whether
 * messages to patients about the test may include the result. It is saved as
 * soon as it is changed; a refused save puts the stored value back. The parent
 * keys it by test, so another test starts from a fresh load.
 */
const PatientMessagesSetting = ({ testId }) => {
  const intl = useIntl();
  const [value, setValue] = useState(null);
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState(null);
  const path = `/rest/test-catalog/${testId}/patient-messages`;

  useEffect(() => {
    getFromOpenElisServer(path, (response) => {
      if (response && response.patientMessages) {
        setValue(response.patientMessages);
      } else {
        setNotice({
          kind: "error",
          text: intl.formatMessage({
            id: "label.testCatalog.patientMessages.loadError",
          }),
        });
      }
    });
  }, [path]);

  const change = (next) => {
    const previous = value;
    setValue(next);
    setSaving(true);
    setNotice(null);
    putToOpenElisServerFullResponse(
      path,
      JSON.stringify({ patientMessages: next }),
      (response) => {
        setSaving(false);
        if (response && response.status >= 200 && response.status < 300) {
          setNotice({
            kind: "success",
            text: intl.formatMessage({
              id: "label.testCatalog.patientMessages.saved",
            }),
          });
        } else {
          setValue(previous);
          setNotice({
            kind: "error",
            text: intl.formatMessage({
              id: "label.testCatalog.patientMessages.saveError",
            }),
          });
        }
      },
    );
  };

  const message = notice && (
    <InlineNotification
      kind={notice.kind}
      lowContrast
      title={notice.text}
      onCloseButtonClick={() => setNotice(null)}
    />
  );

  if (value === null) {
    return notice ? (
      message
    ) : (
      <SkeletonText data-testid="patient-messages-loading" />
    );
  }

  return (
    <div data-testid="patient-messages-setting" style={{ maxWidth: "32rem" }}>
      <Select
        id="test-patient-messages"
        labelText={intl.formatMessage({
          id: "label.testCatalog.patientMessages",
        })}
        helperText={intl.formatMessage({
          id: "label.testCatalog.patientMessages.helper",
        })}
        value={value}
        disabled={saving}
        onChange={(event) => change(event.target.value)}
      >
        {OPTIONS.map((option) => (
          <SelectItem
            key={option.value}
            value={option.value}
            text={intl.formatMessage({ id: option.labelId })}
          />
        ))}
      </Select>
      {message}
    </div>
  );
};

export default PatientMessagesSetting;
