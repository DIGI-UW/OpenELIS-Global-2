import { useContext } from "react";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { Roles } from "../utils/Utils";

/**
 * True for a User Account Administrator who is not also a Global
 * Administrator: of the admin pages, only user management is theirs.
 */
export default function useAccountsOnly() {
  const { userSessionDetails } = useContext(UserSessionDetailsContext);
  const roles = userSessionDetails?.roles;
  return (
    !!roles?.includes(Roles.USER_ACCOUNT_ADMIN) &&
    !roles?.includes(Roles.GLOBAL_ADMIN)
  );
}
