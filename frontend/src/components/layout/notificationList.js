import { useCallback, useRef, useState } from "react";

/**
 * How long a toast stays up, in milliseconds: its own time when it names one,
 * where 0 keeps it until it is closed, otherwise its kind's.
 */
export const notificationTimeout = (kind, own) =>
  own ?? (kind !== "error" ? 2000 : 3000);

/**
 * The page-wide notification queue. Each notification gets an id when it is
 * added and is removed by that id: removing by position let two toasts that
 * closed together remove the first and then nothing, so the second stayed
 * queued and showed again beside the next notification.
 *
 * Adding a notification hands back its id, so a page can take back a notice
 * it keeps until closed (timeout 0) once that notice no longer applies.
 *
 * A notification leaves the queue its timeout after a dialog first shows it,
 * whether or not that dialog is still mounted. One added just before the page
 * changes still shows on the next page, and one whose dialog was hidden early
 * does not come back with the next notification.
 */
export function useNotificationList() {
  const [notifications, setNotifications] = useState([]);
  const nextId = useRef(0);
  const expiring = useRef(new Set());

  const addNotification = useCallback((notificationBody) => {
    nextId.current += 1;
    const id = nextId.current;
    setNotifications((current) => [...current, { ...notificationBody, id }]);
    return id;
  }, []);

  const removeNotification = useCallback((id) => {
    expiring.current.delete(id);
    setNotifications((current) =>
      current.filter((notification) => notification.id !== id),
    );
  }, []);

  const notificationShown = useCallback(
    (notification) => {
      if (expiring.current.has(notification.id)) {
        return;
      }
      expiring.current.add(notification.id);
      const timeout = notificationTimeout(
        notification.kind,
        notification.timeout,
      );
      if (timeout > 0) {
        setTimeout(() => removeNotification(notification.id), timeout);
      }
    },
    [removeNotification],
  );

  return {
    notifications,
    addNotification,
    removeNotification,
    notificationShown,
  };
}
