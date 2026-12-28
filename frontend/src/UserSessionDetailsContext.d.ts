import type { Context } from "react";

export interface UserSessionDetails {
  authenticated: boolean;
  [key: string]: unknown;
}

export interface UserSessionDetailsContextValue {
  userSessionDetails: UserSessionDetails;
  refresh: () => void;
  [key: string]: unknown;
}

declare const UserSessionDetailsContext: Context<UserSessionDetailsContextValue>;
export default UserSessionDetailsContext;
