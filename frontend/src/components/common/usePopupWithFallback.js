import { useContext, useState } from "react";
import { useIntl } from "react-intl";
import { NotificationContext } from "../layout/contexts";
import { NotificationKinds } from "./CustomNotification";
import { openPopupSafe } from "../utils/popupSafe";

export const usePopupWithFallback = () => {
  const intl = useIntl();
  const notifications = useContext(NotificationContext);
  const [blockedItems, setBlockedItems] = useState([]);

  // Returns true when every window opened.
  const openPopups = (items) => {
    const blocked = items.filter(({ url }) => !openPopupSafe(url));
    setBlockedItems(blocked);
    if (blocked.length > 0) {
      notifications?.addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message: intl.formatMessage({ id: "popup.blocked.message" }),
      });
      notifications?.setNotificationVisible(true);
    }
    return blocked.length === 0;
  };

  // For pages whose data can change under a link that is still showing.
  const clearBlockedItems = () => setBlockedItems([]);

  return { openPopups, blockedItems, clearBlockedItems };
};
