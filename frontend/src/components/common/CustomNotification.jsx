import React, { useContext, useEffect, useState } from "react";
import { ToastNotification } from "@carbon/react";
import { NotificationContext } from "../layout/contexts";
import { notificationTimeout } from "../layout/notificationList";

export const NotificationKinds = {
  info: "info",
  error: "error",
  success: "success",
  warning: "warning",
};

/**
 * The page's toasts. Each one it shows is reported to the queue, which removes
 * it when its time is up even if this dialog is hidden or the page changes
 * first. When several dialogs are mounted, only the first shows the toasts.
 */
export const AlertDialog = () => {
  const {
    notifications,
    removeNotification,
    notificationShown,
    toastOwner,
    claimToastDisplay,
  } = useContext(NotificationContext);
  const [dialog] = useState(() => ({}));
  const showsToasts = !claimToastDisplay || toastOwner === dialog;

  useEffect(() => claimToastDisplay?.(dialog), [claimToastDisplay, dialog]);

  useEffect(() => {
    if (!showsToasts) {
      return;
    }
    (notifications || []).forEach((notificationBody) =>
      notificationShown?.(notificationBody),
    );
  }, [notifications, notificationShown, showsToasts]);

  if (!showsToasts) {
    return null;
  }

  return (
    <div className="toastDisplay">
      {notifications &&
        notifications.map((notificationBody, index) => {
          return (
            <ToastNotification
              key={notificationBody.id ?? index}
              title={notificationBody.title}
              timeout={notificationTimeout(
                notificationBody.kind,
                notificationBody.timeout,
              )}
              onClose={(_event) => {
                // Remove notification from array when it closes automatically
                removeNotification(notificationBody.id);
              }}
              onCloseButtonClick={(_event) => {
                removeNotification(notificationBody.id);
              }}
              lowContrast={true}
              kind={notificationBody.kind}
              subtitle={notificationBody.subtitle}
            >
              {notificationBody.message}
              <br />
              <br />
            </ToastNotification>
          );
        })}
    </div>
  );
};
