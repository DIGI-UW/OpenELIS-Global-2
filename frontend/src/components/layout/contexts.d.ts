import type { Context, Dispatch, ReactNode, SetStateAction } from "react";

export interface Notification {
  kind: "info" | "error" | "success" | "warning";
  title: string;
  message: ReactNode;
  subtitle?: ReactNode;
  /** Set when the notification is added; it is removed by this id. */
  id?: number;
  /** Milliseconds it stays once shown; 0 keeps it until it is closed. */
  timeout?: number;
}

export interface NotificationContextValue {
  notificationVisible: boolean;
  setNotificationVisible: Dispatch<SetStateAction<boolean>>;
  notifications: Notification[];
  /** Queues the notification and returns the id that removes it. */
  addNotification: (notification: Notification) => number;
  removeNotification: (id: number) => void;
  /** Starts the time a shown notification has left in the queue. */
  notificationShown?: (notification: Notification) => void;
  /** The mounted dialog that shows the toasts. */
  toastOwner?: object | null;
  /** Registers a mounted dialog; returns the call that releases it. */
  claimToastDisplay?: (dialog: object) => () => void;
}

export const NotificationContext: Context<NotificationContextValue | null>;
export const ConfigurationContext: Context<{
  configurationProperties: Record<string, unknown>;
  reloadConfiguration: () => void;
  supportedLocales: Array<{
    id: string;
    localeCode: string;
    displayName: string;
    active: boolean;
    fallback: boolean;
    sortOrder: number;
  }>;
  enabledLanguages: Record<
    string,
    {
      label: string;
      fallback?: boolean;
    }
  >;
} | null>;
