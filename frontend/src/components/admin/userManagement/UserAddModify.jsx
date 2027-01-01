import React, { useContext, useState, useEffect, useMemo, useRef } from "react";
import {
  Grid,
  Column,
  Section,
  Heading,
  Form,
  TextInput,
  UnorderedList,
  ListItem,
  RadioButton,
  Button,
  Loading,
  Select,
  SelectItem,
  PasswordInput,
  Checkbox,
  FormGroup,
  InlineNotification,
  Modal,
} from "@carbon/react";
import { FormattedMessage, injectIntl, useIntl } from "react-intl";
import { useHistory, useLocation } from "react-router-dom";
import PageBreadCrumb from "../../common/PageBreadCrumb";
import {
  AlertDialog,
  NotificationKinds,
} from "../../common/CustomNotification";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";
import {
  useInvalidateServerData,
  useServerData,
} from "../../utils/useServerData";
import CustomDatePicker from "../../common/CustomDatePicker";
import AutoComplete from "../../common/AutoComplete";
import { RequiredMarker, requiredProps } from "../../common/RequiredMarker";

const breadcrumbs = [
  { label: "home.label", link: "/" },
  { label: "breadcrums.admin.managment", link: "/MasterListsPage" },
  {
    label: "unifiedSystemUser.browser.title",
    link: "/MasterListsPage/userManagement",
  },
];

// The server's rule (HaitiPasswordValidation, used by the shipped CDI setting):
// 7+ letters, digits, _ or *$#!, with at least one of *$#!. Accepting other
// characters here let a save through that the server then refused.
const passwordPatternRegex = /^(?=.*[*$#!])[A-Za-z0-9_*$#!]{7,}$/;
// The shipped site setting "userNameCharset" (checked by NameValidator
// USERNAME), used until the site's own arrives with the configuration
// properties.
const SHIPPED_LOGIN_NAME_CHARSET = "a-zàâçéèêëîïôûùüÿñæœ ._@-";
// login_user.login_name and system_user.login_name are varchar(30).
const LOGIN_NAME_MAX_LENGTH = 30;

/**
 * The saved notice the last save left up (OGC-1786), with the queue's remove
 * function. It outlives the form: the notice follows the admin to the user
 * list, and the save of the next form opened must still take it back.
 */
let savedNotice = null;

/**
 * The site's login name characters (OGC-1786) and the pattern the server
 * checks them with on save: its userNameCharset as a case-insensitive
 * character class. A form stricter than the server refused logins the site
 * allows (digits, for one) and marked stored ones such as qa_recept invalid.
 * The site's setting is always the one named; one the browser cannot read
 * gets no pattern, so the server alone checks it on save.
 */
const loginNameRule = (siteCharset) =>
  siteCharset
    ? { charset: siteCharset, pattern: charsetPattern(siteCharset) }
    : {
        charset: SHIPPED_LOGIN_NAME_CHARSET,
        pattern: charsetPattern(SHIPPED_LOGIN_NAME_CHARSET),
      };

const compiledOrNull = (source, flags) => {
  try {
    return new RegExp(source, flags);
  } catch {
    return null;
  }
};

/**
 * A character class as a whole-value pattern, or null if the browser cannot
 * read it. Unicode mode refuses escapes Java reads (\_ for one), so the class
 * is read without it when it must be.
 */
const charsetPattern = (charset) =>
  compiledOrNull(`^[${charset}]+$`, "iu") ??
  compiledOrNull(`^[${charset}]+$`, "i");

/**
 * The allowed characters as a reader sees them: ranges and runs of letters
 * kept together, each other character on its own (an escaped one without its
 * backslash), and whether a space is allowed, since a space does not show in a
 * list.
 */
const describeLoginNameCharset = (charset) => {
  const chars = Array.from(charset);
  const parts = [];
  let letters = "";
  let spaces = false;
  const endLetters = () => {
    if (letters) {
      parts.push(letters);
      letters = "";
    }
  };
  for (let i = 0; i < chars.length; i++) {
    const c = chars[i];
    if (c === "\\" && i + 1 < chars.length) {
      endLetters();
      parts.push(chars[i + 1]);
      i += 1;
    } else if (chars[i + 1] === "-" && i + 2 < chars.length) {
      endLetters();
      parts.push(`${c}-${chars[i + 2]}`);
      i += 2;
    } else if (c === " ") {
      spaces = true;
    } else if (/\p{L}/u.test(c)) {
      letters += c;
    } else {
      endLetters();
      parts.push(c);
    }
  }
  endLetters();
  return { characters: parts.join(" "), spaces };
};

/**
 * Why a login name cannot be saved, as a message id and its values, or null
 * when it can. Spaces around it do not count: the server trims them, and so
 * does sign-in.
 */
const loginNameProblem = (loginName, rule) => {
  const value = (loginName || "").trim();
  if (value.length > LOGIN_NAME_MAX_LENGTH) {
    return {
      id: "systemuser.loginName.tooLong",
      values: { count: value.length, max: LOGIN_NAME_MAX_LENGTH },
    };
  }
  if (rule.pattern && !rule.pattern.test(value)) {
    return {
      id: "systemuser.loginName.charset",
      values: { allowed: rule.allowed },
    };
  }
  return null;
};
const nameRegex = /^(?=.*[a-zA-Z])[a-zA-Z .'_@-]*$/;
const ALL_LAB_UNITS = "AllLabUnits";
const NO_USER_TO_COPY = "0";
const ALL_LAB_UNITS_EXCLUSIVE_ERROR = "labUnitRoles.allLabUnitsExclusive";
// Only this forward means the user was written; a refused save answers 400
// with the reason in the user's language (OGC-1545).
const SAVED_USER_FORWARD = "redirect:/UnifiedSystemUser";

const labUnitRoleIds = (labUnitRoles) =>
  (labUnitRoles || []).map((role) => role.roleId);

// A lab unit with no roles on offer must not read as "everything selected".
const hasEveryLabUnitRole = (selectedRoles, roleIds) =>
  roleIds.length > 0 &&
  roleIds.every((roleId) => (selectedRoles || []).includes(roleId));

const toggleEveryLabUnitRole = (selectedRoles, roleIds) => {
  const currentRoles = selectedRoles || [];
  return hasEveryLabUnitRole(currentRoles, roleIds)
    ? currentRoles.filter((roleId) => !roleIds.includes(roleId))
    : currentRoles.concat(
        roleIds.filter((roleId) => !currentRoles.includes(roleId)),
      );
};

function UserAddModify() {
  const {
    notificationVisible,
    setNotificationVisible,
    addNotification,
    removeNotification,
  } = useContext(NotificationContext);
  const { configurationProperties } = useContext(ConfigurationContext);

  const componentMounted = useRef(false);
  const intl = useIntl();
  const siteLoginNameCharset = configurationProperties?.USER_NAME_CHARSET;
  const loginRule = useMemo(() => {
    const { charset, pattern } = loginNameRule(siteLoginNameCharset);
    const { characters, spaces } = describeLoginNameCharset(charset);
    return {
      pattern,
      allowed: spaces
        ? intl.formatMessage(
            { id: "systemuser.loginName.allowedWithSpaces" },
            { characters },
          )
        : characters,
    };
  }, [siteLoginNameCharset, intl]);

  const [, setSaveButton] = useState(true);
  // The server's refusal of the login, shown under the field (OGC-1593): the
  // site's userNameCharset can be stricter than the pattern checked here.
  const [loginNameRefusal, setLoginNameRefusal] = useState(null);
  const [validation, setValidation] = useState({
    validatepassword: false,
    password: false,
    password2: false,
    loginName: false,
    firstName: false,
    secondName: false,
  });
  const [isLoading, setIsLoading] = useState(true);
  const [isLocked, setIsLocked] = useState("radio-2");
  const [isDisabled, setIsDisabled] = useState("radio-4");
  const [isActive, setIsActive] = useState("radio-6");
  const [copyUserPermission, setCopyUserPermission] = useState(NO_USER_TO_COPY);
  const [copyUserPermissionList, setCopyUserPermissionList] = useState(null);
  const [userData, setUserData] = useState(null);
  const [userDataShow, setUserDataShow] = useState({});
  const [userDataPost, setUserDataPost] = useState(null);
  const [selectedGlobalLabUnitRoles, setSelectedGlobalLabUnitRoles] = useState(
    [],
  );
  const [selectedTestSectionLabUnits, setSelectedTestSectionLabUnits] =
    useState({});
  const [selectedTestSectionList, setSelectedTestSectionList] = useState([]);
  const [pendingAllLabUnitsKey, setPendingAllLabUnitsKey] = useState(null);
  const [passwordTouched, setPasswordTouched] = useState({
    userPassword: false,
    confirmPassword: false,
  });

  const location = useLocation();
  const history = useHistory();
  const ID = (() => {
    const search = location.search;
    if (search) {
      const urlParams = new URLSearchParams(search);
      return urlParams.get("ID");
    }
    return "0";
  })();

  const {
    data: readUser,
    isPreviousData: readUserIsPrevious,
    isFetchedAfterMount: readUserIsFresh,
    isError: readUserFailed,
  } = useServerData(
    ID ? `/rest/UnifiedSystemUser?ID=${ID}&startingRecNo=1&roleFilter=` : null,
  );
  const invalidateServerData = useInvalidateServerData();
  const loadedUserFor = useRef(null);
  const reloadUser = useRef(false);
  const savingUser = useRef(false);

  /**
   * The saved notice stays until it is closed (OGC-1786), so the form takes it
   * back itself once it no longer applies: when the next save starts and when
   * the form hides the notices. Left queued, it showed again beside the next
   * notice. It is taken back only through the queue that holds it.
   */
  const dropSavedNotice = () => {
    if (savedNotice && removeNotification === savedNotice.remove) {
      removeNotification(savedNotice.id);
    }
    savedNotice = null;
  };

  const hideNotices = () => {
    dropSavedNotice();
    setNotificationVisible(false);
  };

  // The form is seeded once per user from a read made after mount (never from
  // the cached copy of an earlier visit) and again after a save. Every other
  // read arrives while the user may be typing and must not replace their input.
  useEffect(() => {
    if (!readUser || readUserIsPrevious || !readUserIsFresh) {
      return;
    }
    if (loadedUserFor.current === ID && !reloadUser.current) {
      return;
    }
    loadedUserFor.current = ID;
    reloadUser.current = false;
    handleUserData(readUser);
  }, [readUser, readUserIsPrevious, readUserIsFresh, ID]);

  useEffect(() => {
    if (!ID) {
      history.push("/MasterListsPage/userManagement");
    }
  }, [ID, history]);

  const handleUserData = (res) => {
    if (!res) {
      setIsLoading(true);
    } else {
      setUserData(res);
      const hasLogin = Boolean(res.loginUserId);
      setValidation((prev) => ({
        ...prev,
        validatepassword: hasLogin,
        password: hasLogin,
        password2: hasLogin,
        loginName: hasLogin || Boolean(res.userLoginName),
        firstName: Boolean(res.userFirstName),
        secondName: Boolean(res.userLastName),
      }));
      var KeyList = [];
      Object.keys(res.selectedTestSectionLabUnits).map((key) =>
        KeyList.push(key),
      );
      setSelectedTestSectionList(KeyList);
    }
  };

  useEffect(() => {
    componentMounted.current = true;
    setIsLoading(true);
    getFromOpenElisServer(`/rest/users`, handleCopyUserPermissionsList);
    return () => {
      componentMounted.current = false;
      setIsLoading(false);
    };
  }, []);

  const handleCopyUserPermissionsList = (res) => {
    if (!res) {
      setIsLoading(true);
    } else {
      setCopyUserPermissionList(res);
    }
  };

  useEffect(() => {
    if (userData) {
      const userManagementInfoToShow = {
        accountActive: userData.accountActive,
        accountDisabled: userData.accountDisabled,
        accountLocked: userData.accountLocked,
        allowCopyUserRoles: userData.allowCopyUserRoles,
        cancelAction: userData.cancelAction,
        cancelMethod: userData.cancelMethod,
        confirmPassword: userData.confirmPassword,
        expirationDate: userData.expirationDate,
        formAction: userData.formAction,
        formMethod: userData.formMethod,
        formName: userData.formName,
        loginUserId: userData.loginUserId,
        selectedRoles: userData.selectedRoles,
        selectedTestSectionLabUnits: userData.selectedTestSectionLabUnits,
        systemUserId: userData.systemUserId,
        systemUserIdToCopy: userData.systemUserIdToCopy,
        systemUserLastupdated: userData.systemUserLastupdated,
        timeout: userData.timeout,
        userFirstName: userData.userFirstName,
        userLastName: userData.userLastName,
        userLoginName: userData.userLoginName,
        userPassword: userData.userPassword,
      };

      const userManagementInfoToPost = {
        accountActive: userData.accountActive,
        accountDisabled: userData.accountDisabled,
        accountLocked: userData.accountLocked,
        allowCopyUserRoles: userData.allowCopyUserRoles,
        cancelAction: userData.cancelAction,
        cancelMethod: userData.cancelMethod,
        confirmPassword: userData.confirmPassword,
        expirationDate: userData.expirationDate,
        formAction: userData.formAction,
        formMethod: userData.formMethod,
        formName: userData.formName,
        globalRoles: userData.globalRoles,
        labUnitRoles: userData.labUnitRoles,
        loginUserId: userData.loginUserId,
        selectedRoles: userData.selectedRoles,
        selectedTestSectionLabUnits: userData.selectedTestSectionLabUnits,
        systemUserId: userData.systemUserId,
        systemUserIdToCopy: userData.systemUserIdToCopy,
        systemUserLastupdated: userData.systemUserLastupdated,
        testSections: userData.testSections,
        timeout: userData.timeout,
        userFirstName: userData.userFirstName,
        userLastName: userData.userLastName,
        userLoginName: userData.userLoginName,
        userPassword: userData.userPassword,
      };
      setUserDataShow(userManagementInfoToShow);
      setUserDataPost(userManagementInfoToPost);

      if (userData.globalRoles) {
        const globalRoles = userData.globalRoles.map((item) => {
          return {
            childrenID: item.childrenID,
            elementID: item.elementID,
            groupingRole: item.groupingRole,
            nestingLevel: item.nestingLevel,
            parentRole: item.parentRole,
            roleId: item.roleId,
            roleName: item.roleName,
          };
        });
        setUserDataShow((prevUserDataShow) => ({
          ...prevUserDataShow,
          globalRoles: globalRoles,
        }));
      }

      if (userData.labUnitRoles) {
        const labUnitRoles = userData.labUnitRoles.map((item) => {
          return {
            childrenID: item.childrenID,
            elementID: item.elementID,
            groupingRole: item.groupingRole,
            nestingLevel: item.nestingLevel,
            parentRole: item.parentRole,
            roleId: item.roleId,
            roleName: item.roleName,
          };
        });
        setUserDataShow((prevUserDataShow) => ({
          ...prevUserDataShow,
          labUnitRoles: labUnitRoles,
        }));
      }

      if (userData.testSections) {
        const testSections = userData.testSections.map((item) => {
          return {
            id: item.id,
            value: item.value,
          };
        });
        const updatedTestSections = [
          {
            id: "AllLabUnits",
            value: intl.formatMessage({
              id: "label.testCatalog.list.filter.allLabUnits",
            }),
          },
          ...testSections,
        ];
        setUserDataShow((prevUserDataShow) => ({
          ...prevUserDataShow,
          testSections: updatedTestSections,
        }));
      }

      if (userData.selectedRoles !== undefined) {
        if (ID !== "0") {
          const selectedGlobalLabUnitRoles = userData.selectedRoles.map(
            (item) => item,
          );
          setSelectedGlobalLabUnitRoles(selectedGlobalLabUnitRoles);
        } else {
          setSelectedGlobalLabUnitRoles([]);
        }
      } else {
        setSelectedGlobalLabUnitRoles([]);
      }

      if (userData.selectedTestSectionLabUnits) {
        if (ID !== "0") {
          setSelectedTestSectionLabUnits(userData.selectedTestSectionLabUnits);
        } else {
          setSelectedTestSectionLabUnits({});
          setSelectedTestSectionList([]);
        }
      }
    }
  }, [userData, ID]);

  useEffect(() => {
    if (userDataShow) {
      setIsLocked(userDataShow.accountLocked === "Y" ? "radio-1" : "radio-2");
      setIsDisabled(
        userDataShow.accountDisabled === "Y" ? "radio-3" : "radio-4",
      );
      setIsActive(userDataShow.accountActive === "Y" ? "radio-5" : "radio-6");
      if (
        userDataShow.userPassword &&
        userDataShow.userPassword === userDataShow.confirmPassword
      ) {
        setValidation((prev) => ({ ...prev, validatepassword: true }));
      } else {
        setValidation((prev) => ({ ...prev, validatepassword: false }));
      }
    }
  }, [userDataShow]);

  useEffect(() => {
    const isCopying = copyUserPermission !== NO_USER_TO_COPY;
    const copyRequest = {
      systemUserIdToCopy: isCopying ? copyUserPermission : "",
      allowCopyUserRoles: isCopying ? "Y" : "N",
    };
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      ...copyRequest,
    }));
    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      ...copyRequest,
    }));
  }, [copyUserPermission]);

  useEffect(() => {
    if (selectedTestSectionLabUnits) {
      setUserDataPost((prevUserDataPost) => ({
        ...prevUserDataPost,
        selectedTestSectionLabUnits: selectedTestSectionLabUnits,
      }));

      setUserDataShow((prevUserData) => ({
        ...prevUserData,
        selectedTestSectionLabUnits: selectedTestSectionLabUnits,
      }));
    }
  }, [selectedTestSectionLabUnits]);

  function userSavePostCall() {
    if (savingUser.current) {
      return;
    }
    savingUser.current = true;
    dropSavedNotice();
    setIsLoading(true);
    const savedLoginName = (userDataPost?.userLoginName || "").trim();
    postToOpenElisServerJsonResponse(
      `/rest/UnifiedSystemUser`,
      JSON.stringify(userDataPost),
      (res) => {
        userSavePostCallback(res, savedLoginName);
      },
    );
  }

  /**
   * The saved notice names the login the server stored (OGC-1786), so the
   * admin can hand the user the exact value to sign in with. It stays until
   * closed: a success notice closes after two seconds, too soon to copy from.
   */
  function userSavePostCallback(res, savedLoginName) {
    savingUser.current = false;
    const responseStatus = res?.statusCode ?? res?.status ?? 200;
    const saved =
      res && responseStatus < 400 && res.forward === SAVED_USER_FORWARD;
    if (saved) {
      const savedNoticeId = addNotification({
        title: intl.formatMessage({
          id: "notification.title",
        }),
        message: intl.formatMessage(
          {
            id:
              ID === "0"
                ? "systemuser.saved.added"
                : "systemuser.saved.updated",
          },
          { loginName: savedLoginName },
        ),
        kind: NotificationKinds.success,
        timeout: 0,
      });
      savedNotice = { id: savedNoticeId, remove: removeNotification };
      setNotificationVisible(true);
      reloadUser.current = true;
      invalidateServerData();
    } else {
      if (res?.errorKey === "errors.loginName.charset" && res?.error) {
        setLoginNameRefusal(res.error);
      }
      addNotification({
        kind: NotificationKinds.error,
        title: intl.formatMessage({ id: "notification.title" }),
        message:
          res?.error === ALL_LAB_UNITS_EXCLUSIVE_ERROR
            ? intl.formatMessage({
                id: "systemuserrole.allLabUnits.exclusive.error",
              })
            : res?.errorKey && res?.error
              ? res.error
              : intl.formatMessage({ id: "server.error.msg" }),
      });
      setNotificationVisible(true);
    }
  }

  /**
   * The box keeps what the admin typed, so a space inside a login stays where
   * it was typed (OGC-1786: trimming on every key dropped it). The login sent
   * on Save is that text trimmed, which the box shows once the admin leaves it.
   */
  function handleUserLoginNameChange(e) {
    setLoginNameRefusal(null);
    const typed = e.target.value;
    const value = typed.trim();
    const problem = loginNameProblem(value, loginRule);

    if (problem) {
      if (!notificationVisible) {
        setNotificationVisible(true);
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message: intl.formatMessage({ id: problem.id }, problem.values),
          kind: NotificationKinds.info,
        });
      }
      setSaveButton(true);
      setValidation((prev) => ({ ...prev, loginName: false }));
    } else {
      hideNotices();
      setSaveButton(false);
      setValidation((prev) => ({ ...prev, loginName: true }));
      setUserDataPost((prevUserDataPost) => ({
        ...prevUserDataPost,
        userLoginName: value,
      }));
    }

    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      userLoginName: typed,
    }));
  }

  function handleUserLoginNameBlur() {
    setUserDataShow((prevUserData) =>
      prevUserData?.userLoginName
        ? { ...prevUserData, userLoginName: prevUserData.userLoginName.trim() }
        : prevUserData,
    );
  }

  function handleUserPasswordChange(e) {
    setPasswordTouched((prev) => ({
      ...prev,
      userPassword: true,
    }));
    const value = e.target.value.trim();
    const isValid = passwordPatternRegex.test(value);

    if (value && !isValid) {
      if (!notificationVisible) {
        setNotificationVisible(true);
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message: intl.formatMessage({
            id: "notification.invalid.password",
          }),
          kind: NotificationKinds.info,
        });
      }
      setSaveButton(true);
      setValidation((prev) => ({ ...prev, password: false }));
    } else {
      hideNotices();
      setSaveButton(false);
      setValidation((prev) => ({ ...prev, password: true }));
      setUserDataPost((prevUserDataPost) => ({
        ...prevUserDataPost,
        userPassword: value,
      }));
    }

    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      userPassword: value,
    }));
  }

  function handleConfirmPasswordChange(e) {
    setPasswordTouched((prev) => ({
      ...prev,
      confirmPassword: true,
    }));
    const value = e.target.value.trim();
    const isValid = passwordPatternRegex.test(value);

    if (value && !isValid) {
      if (!notificationVisible) {
        setNotificationVisible(true);
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message: intl.formatMessage({
            id: "notification.invalid.confirm.password",
          }),
          kind: NotificationKinds.info,
        });
      }
      setSaveButton(true);
      setValidation((prev) => ({ ...prev, password2: false }));
    } else {
      hideNotices();
      setSaveButton(false);
      setValidation((prev) => ({ ...prev, password2: true }));
      setUserDataPost((prevUserDataPost) => ({
        ...prevUserDataPost,
        confirmPassword: value,
      }));
    }

    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      confirmPassword: value,
    }));
  }

  function handleUserFirstNameChange(e) {
    const value = e.target.value;
    const isValid = nameRegex.test(value);

    if (!value || (value && !isValid)) {
      if (!notificationVisible) {
        setNotificationVisible(true);
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message: intl.formatMessage({
            id: "notification.invalid.name",
          }),
          kind: NotificationKinds.info,
        });
      }
      setSaveButton(true);
      setValidation((prev) => ({ ...prev, firstName: false }));
    } else {
      hideNotices();
      setSaveButton(false);
      setValidation((prev) => ({ ...prev, firstName: true }));
      setUserDataPost((prevUserDataPost) => ({
        ...prevUserDataPost,
        userFirstName: value,
      }));
    }

    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      userFirstName: value,
    }));
  }

  function handleUserLastNameChange(e) {
    const value = e.target.value;
    const isValid = nameRegex.test(value);

    if (!value || (value && !isValid)) {
      if (!notificationVisible) {
        setNotificationVisible(true);
        addNotification({
          title: intl.formatMessage({ id: "notification.title" }),
          message: intl.formatMessage({
            id: "notification.invalid.name",
          }),
          kind: NotificationKinds.info,
        });
      }
      setSaveButton(true);
      setValidation((prev) => ({ ...prev, secondName: false }));
    } else {
      hideNotices();
      setUserDataPost((prevUserDataPost) => ({
        ...prevUserDataPost,
        userLastName: value,
      }));
      setSaveButton(false);
      setValidation((prev) => ({ ...prev, secondName: true }));
    }

    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      userLastName: value,
    }));
  }

  function handleExpirationDateChange(date) {
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, expDate: true }));
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      expirationDate: date,
    }));
    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      expirationDate: date,
    }));
  }

  function handleTimeoutChange(e) {
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, timeout: true }));
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      timeout: e.target.value,
    }));
    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      timeout: e.target.value,
    }));
  }

  function handleAccountActiveChange(e) {
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, active: true }));
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      accountActive: e.target.value,
    }));
    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      accountActive: e.target.value,
    }));
  }

  function handleAccountDisabledChange(e) {
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, disabled: true }));
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      accountDisabled: e.target.value,
    }));
    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      accountDisabled: e.target.value,
    }));
  }

  function handleAccountLockedChange(e) {
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, locked: true }));
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      accountLocked: e.target.value,
    }));
    setUserDataShow((prevUserData) => ({
      ...prevUserData,
      accountLocked: e.target.value,
    }));
  }

  // Typing in the box drops the user chosen before; choosing one sets it again.
  function handleCopyUserPermissionsChange() {
    setCopyUserPermission(NO_USER_TO_COPY);
    if (copyUserPermission.length > 0) {
      setSaveButton(false);
      setValidation((prev) => ({ ...prev, copy: true }));
    }
  }

  function handleAutoCompleteCopyUserPermissionsChange(selectedUserId) {
    setCopyUserPermission(selectedUserId);
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, autoCopy: true }));
  }

  function handleCopyUserPermissionsChangeClick() {
    setSelectedTestSectionLabUnits([]);
    setSelectedTestSectionList([]);
    userSavePostCall();
  }

  function handleCheckboxChange(roleId) {
    const numberToUpdate = userDataShow.globalRoles
      .filter((role) => role.roleName !== "Global Administrator")
      .map((role) => role.roleId);
    let updatedRoles = [...selectedGlobalLabUnitRoles];

    const globalAdminRoleId = userDataShow.globalRoles.find(
      (role) => role.roleName === "Global Administrator",
    )?.roleId;

    if (globalAdminRoleId && roleId === globalAdminRoleId) {
      if (selectedGlobalLabUnitRoles.includes(roleId)) {
        updatedRoles = updatedRoles.filter((role) => role !== roleId);
      } else {
        updatedRoles = Array.from(
          new Set([...updatedRoles, roleId, ...numberToUpdate]),
        );
      }
    } else {
      if (selectedGlobalLabUnitRoles.includes(roleId)) {
        updatedRoles = updatedRoles.filter((id) => id !== roleId);
      } else {
        updatedRoles = [...updatedRoles, roleId];
      }
    }

    setSelectedGlobalLabUnitRoles(updatedRoles);
    setUserDataPost((prevUserDataPost) => ({
      ...prevUserDataPost,
      selectedRoles: updatedRoles,
    }));
    setUserDataShow((prevUserDataPost) => ({
      ...prevUserDataPost,
      selectedRoles: updatedRoles,
    }));
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, checkBox: true }));
  }

  const hasAllLabUnitsRow = Object.keys(selectedTestSectionLabUnits).includes(
    ALL_LAB_UNITS,
  );

  const labUnitName = (key) =>
    userDataShow?.testSections?.find((section) => section.id === key)?.value ||
    key;

  const roleName = (roleId) =>
    userDataShow?.labUnitRoles?.find((role) => role.roleId === roleId)
      ?.roleName || roleId;

  const scopedGrantsReplacedBy = (key) =>
    Object.entries(selectedTestSectionLabUnits)
      .filter(([unit]) => unit !== key && unit !== ALL_LAB_UNITS)
      .map(([unit, roles]) => ({
        id: unit,
        unit: labUnitName(unit),
        roles: roles.map(roleName),
      }));

  function applyAllLabUnits() {
    setSelectedTestSectionLabUnits({ [ALL_LAB_UNITS]: [] });
    setSelectedTestSectionList([ALL_LAB_UNITS]);
    setPendingAllLabUnitsKey(null);
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, testSection: true }));
  }

  function handleTestSectionsSelectChange(e, key) {
    const selectedValue = e.target.value;
    if (
      selectedValue === ALL_LAB_UNITS &&
      scopedGrantsReplacedBy(key).length > 0
    ) {
      setPendingAllLabUnitsKey(key);
      return;
    }
    const index = selectedTestSectionList.indexOf(key);
    if (index != -1) {
      const testSectionList = [...selectedTestSectionList];
      testSectionList[index] = selectedValue;
      setSelectedTestSectionList(testSectionList);
    }

    if (Object.keys(selectedTestSectionLabUnits).includes(selectedValue)) {
      alert(
        intl.formatMessage(
          { id: "unifiedSystemUser.labUnit.alreadySelected" },
          { section: selectedValue },
        ),
      );
      const updatedSelections = { ...selectedTestSectionLabUnits };
      delete updatedSelections[selectedValue];
      setSelectedTestSectionLabUnits(updatedSelections);
      return;
    }

    let updatedTestSectionLabUnits = { ...selectedTestSectionLabUnits };

    if (!Object.keys(updatedTestSectionLabUnits).includes(selectedValue)) {
      updatedTestSectionLabUnits[selectedValue] = [];
    } else {
      delete updatedTestSectionLabUnits[selectedValue];
    }

    if (key !== selectedValue) {
      delete updatedTestSectionLabUnits[key];
    }

    setSelectedTestSectionLabUnits(updatedTestSectionLabUnits);
    setSaveButton(false);
    setValidation((prev) => ({ ...prev, testSection: true }));
  }

  const addRoleToSelectedUnits = (key, roleIdToAdd) => {
    setSelectedTestSectionLabUnits((prevUnits) => {
      const updatedUnits = { ...prevUnits };
      const currentRoles = updatedUnits[key] || [];
      if (!currentRoles.includes(roleIdToAdd)) {
        updatedUnits[key] = [...currentRoles, roleIdToAdd];
        setSaveButton(false);
        setValidation((prev) => ({ ...prev, role: true }));
      }
      return updatedUnits;
    });
  };

  const removeRoleFromSelectedUnits = (key, roleIdToRemove) => {
    setSelectedTestSectionLabUnits((prevUnits) => {
      const updatedUnits = { ...prevUnits };
      if (updatedUnits[key]) {
        updatedUnits[key] = updatedUnits[key].filter(
          (roleId) => roleId !== roleIdToRemove,
        );
        setSaveButton(false);
        setValidation((prev) => ({ ...prev, removeSelected: true }));
      }
      return updatedUnits;
    });
  };

  const addNewSection = () => {
    if (hasAllLabUnitsRow) {
      return;
    }
    const newSectionsToAdd = userDataShow.testSections.filter(
      (section) =>
        section.id !== ALL_LAB_UNITS &&
        !Object.keys(selectedTestSectionLabUnits).includes(section.id),
    );

    if (newSectionsToAdd.length > 0) {
      const nextSectionToAdd = newSectionsToAdd[0];
      setSelectedTestSectionLabUnits((prev) => ({
        ...prev,
        [nextSectionToAdd.id]: [],
      }));
      const testSectionList = [...selectedTestSectionList];
      testSectionList.push(nextSectionToAdd.id);
      setSelectedTestSectionList(testSectionList);
    }
  };

  const removeSection = (keyToRemove) => {
    const updatedSections = { ...selectedTestSectionLabUnits };
    delete updatedSections[keyToRemove];
    setSelectedTestSectionLabUnits(updatedSections);
    const index = selectedTestSectionList.indexOf(keyToRemove);
    if (index != -1) {
      const testSectionList = [...selectedTestSectionList];
      testSectionList.splice(index, 1);
      setSelectedTestSectionList(testSectionList);
    }
  };

  if (!isLoading || (!userData && !readUserFailed)) {
    return (
      <>
        <Loading />
      </>
    );
  }

  if (readUserFailed && ID !== "0") {
    return (
      <div className="adminPageContent">
        <PageBreadCrumb breadcrumbs={breadcrumbs} />
        <InlineNotification
          kind="error"
          lowContrast
          hideCloseButton
          data-testid="user-not-found"
          title={intl.formatMessage({ id: "user.notFound" })}
        />
      </div>
    );
  }

  const availableLabUnitRoleIds = labUnitRoleIds(userDataShow?.labUnitRoles);
  const shownLoginNameProblem = userDataShow?.userLoginName
    ? loginNameProblem(userDataShow.userLoginName, loginRule)
    : null;

  return (
    <>
      {notificationVisible === true ? <AlertDialog /> : ""}
      <div className="adminPageContent">
        <PageBreadCrumb breadcrumbs={breadcrumbs} />
        <Grid>
          <Column lg={16} md={8} sm={4}>
            <Section>
              <Section>
                <Heading>
                  {ID === "0" ? (
                    <FormattedMessage id="unifiedSystemUser.add.user" />
                  ) : (
                    <FormattedMessage id="unifiedSystemUser.edit.user" />
                  )}
                </Heading>
              </Section>
            </Section>
          </Column>
        </Grid>
        <div className="orderLegendBody">
          <Grid fullWidth={true}>
            <Column lg={16} md={8} sm={4}>
              <Form
              // onSubmit={handleSubmit}
              // onChange={setSaveButton(false)}
              // onBlur={handleBlur}
              >
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="login-name">
                      <FormattedMessage id="login.login.name" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id="login-name"
                      {...requiredProps()}
                      className="defalut"
                      type="text"
                      labelText=""
                      placeholder={intl.formatMessage({
                        id: "login.login.name",
                      })}
                      helperText={intl.formatMessage(
                        { id: "systemuser.loginName.helper" },
                        {
                          count: (userDataShow?.userLoginName || "").trim()
                            .length,
                          max: LOGIN_NAME_MAX_LENGTH,
                          allowed: loginRule.allowed,
                        },
                      )}
                      invalid={!!loginNameRefusal || !!shownLoginNameProblem}
                      invalidText={
                        loginNameRefusal ||
                        (shownLoginNameProblem &&
                          intl.formatMessage(
                            { id: shownLoginNameProblem.id },
                            shownLoginNameProblem.values,
                          ))
                      }
                      required={true}
                      value={
                        userDataShow && userDataShow.userLoginName
                          ? userDataShow.userLoginName
                          : ""
                      }
                      onChange={(e) => handleUserLoginNameChange(e)}
                      onBlur={handleUserLoginNameBlur}
                    />
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={16} md={8} sm={4}>
                    <h5>
                      <FormattedMessage id="login.complexity.message" />
                    </h5>
                    <br />

                    <h6>
                      <UnorderedList nested={true}>
                        <ListItem>
                          <FormattedMessage id="login.complexity.message.1" />
                        </ListItem>
                        <ListItem>
                          <FormattedMessage id="login.complexity.message.2" />
                        </ListItem>
                        <ListItem>
                          <FormattedMessage id="login.complexity.message.3" />
                        </ListItem>
                        <ListItem>
                          <FormattedMessage id="login.complexity.message.4" />
                        </ListItem>
                      </UnorderedList>
                    </h6>
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="login-password">
                      <FormattedMessage id="login.login.password" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <PasswordInput
                      id="login-password"
                      {...requiredProps()}
                      className="defalut"
                      type="password"
                      labelText=""
                      placeholder={intl.formatMessage({
                        id: "login.login.password",
                      })}
                      required={true}
                      invalid={
                        !!(
                          passwordTouched.userPassword &&
                          userDataShow &&
                          userDataShow.userPassword &&
                          !passwordPatternRegex.test(userDataShow.userPassword)
                        )
                      }
                      // invalidText={errors.order}
                      value={
                        userDataShow && userDataShow.userPassword
                          ? userDataShow.userPassword
                          : ""
                      }
                      onChange={(e) => handleUserPasswordChange(e)}
                    />
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="login-repeat-password">
                      <FormattedMessage id="login.login.repeat.password" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <PasswordInput
                      id="login-repeat-password"
                      {...requiredProps()}
                      className="defalut"
                      type="password"
                      labelText=""
                      placeholder={intl.formatMessage({
                        id: "login.login.repeat.password",
                      })}
                      required={true}
                      invalid={
                        !!(
                          (passwordTouched.confirmPassword &&
                            userDataShow &&
                            userDataShow.userPassword &&
                            userDataShow.confirmPassword &&
                            !passwordPatternRegex.test(
                              userDataShow.confirmPassword,
                            )) ||
                          (passwordTouched.confirmPassword &&
                            userDataShow.confirmPassword !==
                              userDataShow.userPassword)
                        )
                      }
                      // invalidText={errors.order}
                      value={
                        userDataShow && userDataShow.confirmPassword
                          ? userDataShow.confirmPassword
                          : ""
                      }
                      onChange={(e) => handleConfirmPasswordChange(e)}
                    />
                  </Column>
                </Grid>
                <br />

                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="first-name">
                      <FormattedMessage id="login.login.first" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id="first-name"
                      maxLength={30}
                      {...requiredProps()}
                      className="defalut"
                      type="text"
                      labelText=""
                      placeholder={intl.formatMessage({
                        id: "login.login.first",
                      })}
                      required={true}
                      invalid={
                        !!(
                          userDataShow &&
                          userDataShow.userFirstName &&
                          !nameRegex.test(userDataShow.userFirstName)
                        )
                      }
                      // invalidText={errors.order}
                      value={
                        userDataShow && userDataShow.userFirstName
                          ? userDataShow.userFirstName
                          : ""
                      }
                      onChange={(e) => handleUserFirstNameChange(e)}
                    />
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="last-name">
                      <FormattedMessage id="login.login.last" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id="last-name"
                      maxLength={30}
                      {...requiredProps()}
                      className="defalut"
                      type="text"
                      labelText=""
                      placeholder={intl.formatMessage({
                        id: "login.login.last",
                      })}
                      required={true}
                      invalid={
                        !!(
                          userDataShow &&
                          userDataShow.userLastName &&
                          !nameRegex.test(userDataShow.userLastName)
                        )
                      }
                      // invalidText={errors.order}
                      value={
                        userDataShow && userDataShow.userLastName
                          ? userDataShow.userLastName
                          : ""
                      }
                      onChange={(e) => handleUserLastNameChange(e)}
                    />
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="password-expire-date">
                      <FormattedMessage id="login.password.expired.date" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <CustomDatePicker
                      id="password-expire-date"
                      {...requiredProps()}
                      className="defalut"
                      labelText=""
                      required={true}
                      disallowPastDate={true}
                      updateStateValue={true}
                      value={
                        userDataShow && userDataShow.expirationDate
                          ? userDataShow.expirationDate
                          : ""
                      }
                      onChange={(date) => handleExpirationDateChange(date)}
                    />
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <label htmlFor="login-timeout">
                      <FormattedMessage id="login.timeout" />
                      <RequiredMarker /> :
                    </label>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <TextInput
                      id="login-timeout"
                      {...requiredProps()}
                      className="defalut"
                      type="number"
                      placeholder={intl.formatMessage({
                        id: "login.timeout.placeholder",
                      })}
                      required={true}
                      labelText=""
                      min={0}
                      // invalid={errors.order && touched.order}
                      // invalidText={errors.order}
                      value={
                        userDataShow && userDataShow.timeout
                          ? userDataShow.timeout
                          : ""
                      }
                      onChange={(e) => handleTimeoutChange(e)}
                    />
                  </Column>
                </Grid>
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <>
                      <FormattedMessage id="login.account.locked" />
                      <RequiredMarker announce /> :
                    </>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <span style={{ display: "flex", alignItems: "center" }}>
                      <RadioButton
                        checked={isLocked === "radio-1"}
                        labelText="Y"
                        value="Y"
                        id="radio-1"
                        onClick={(e) => {
                          setIsLocked("radio-1");
                          handleAccountLockedChange(e);
                        }}
                      />
                      <RadioButton
                        checked={isLocked === "radio-2"}
                        labelText="N"
                        value="N"
                        id="radio-2"
                        onClick={(e) => {
                          setIsLocked("radio-2");
                          handleAccountLockedChange(e);
                        }}
                      />
                    </span>
                  </Column>
                </Grid>
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <>
                      <FormattedMessage id="login.account.disabled" />
                      <RequiredMarker announce /> :
                    </>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <span style={{ display: "flex", alignItems: "center" }}>
                      <RadioButton
                        checked={isDisabled === "radio-3"}
                        labelText="Y"
                        value="Y"
                        id="radio-3"
                        onClick={(e) => {
                          setIsDisabled("radio-3");
                          handleAccountDisabledChange(e);
                        }}
                      />
                      <RadioButton
                        checked={isDisabled === "radio-4"}
                        labelText="N"
                        value="N"
                        id="radio-4"
                        onClick={(e) => {
                          setIsDisabled("radio-4");
                          handleAccountDisabledChange(e);
                        }}
                      />
                    </span>
                  </Column>
                </Grid>
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <>
                      <FormattedMessage id="systemuser.isActive" />
                      <RequiredMarker announce /> :
                    </>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <span style={{ display: "flex", alignItems: "center" }}>
                      <RadioButton
                        checked={isActive === "radio-5"}
                        labelText="Y"
                        value="Y"
                        id="radio-5"
                        onClick={(e) => {
                          setIsActive("radio-5");
                          handleAccountActiveChange(e);
                        }}
                      />
                      <RadioButton
                        checked={isActive === "radio-6"}
                        labelText="N"
                        value="N"
                        id="radio-6"
                        onClick={(e) => {
                          setIsActive("radio-6");
                          handleAccountActiveChange(e);
                        }}
                      />
                    </span>
                  </Column>
                </Grid>
                <br />
                <hr />
                <br />
                <Grid fullWidth={true} className="gridBoundary">
                  <Column lg={16} md={8} sm={4}>
                    <Section>
                      <Section>
                        <Heading>
                          <FormattedMessage id="systemuser.role" />
                        </Heading>
                      </Section>
                    </Section>
                  </Column>
                  <Column lg={16} md={8} sm={4}>
                    <br />
                    <FormattedMessage id="systemuserrole.instruction.1" />
                    <br />
                    <br />
                    <FormattedMessage id="systemuserrole.instruction.2" />
                    <br />
                    <br />
                    <FormattedMessage id="systemuserrole.instruction.labUnitRoles" />
                    <br />
                    <br />
                    <FormattedMessage id="systemuserrole.instruction.4" />
                    <br />
                    <br />
                    <FormattedMessage id="systemuserrole.instruction.5" />
                    <br />
                    <br />
                  </Column>
                </Grid>
                <br />
                <hr />
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <>
                      <FormattedMessage id="systemuserrole.copypermissions" /> :
                    </>
                  </Column>
                  <Column lg={8} md={4} sm={4}>
                    <AutoComplete
                      name="copy-permissions"
                      id="copy-permissions"
                      allowFreeText={
                        !(
                          configurationProperties.restrictFreeTextProviderEntry ===
                          "true"
                        )
                      }
                      onChange={handleCopyUserPermissionsChange}
                      onSelect={handleAutoCompleteCopyUserPermissionsChange}
                      suggestions={
                        copyUserPermissionList?.length > 0
                          ? copyUserPermissionList
                          : []
                      }
                    />
                  </Column>
                  <br />
                  <Button
                    data-cy="apply-button"
                    disabled={copyUserPermission === NO_USER_TO_COPY}
                    type="button"
                    onClick={() => {
                      handleCopyUserPermissionsChangeClick();
                    }}
                  >
                    <FormattedMessage id="systemuserrole.apply" />
                  </Button>
                </Grid>
                <hr />
                <br />
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <FormattedMessage id="systemuserrole.roles.global" />
                    <br />
                    <FormGroup legendId="globalRules" legendText="">
                      {userDataShow &&
                      userDataShow.globalRoles &&
                      userDataShow.globalRoles.length > 0 ? (
                        userDataShow.globalRoles.map((section) => (
                          <Checkbox
                            key={section.elementID}
                            id={section.elementID}
                            value={section.roleId}
                            labelText={section.roleName}
                            checked={selectedGlobalLabUnitRoles.includes(
                              section.roleId,
                            )}
                            onChange={() => {
                              handleCheckboxChange(section.roleId);
                            }}
                          />
                        ))
                      ) : (
                        <Checkbox
                          id="no-options-global-roles"
                          value=""
                          labelText={intl.formatMessage({
                            id: "label.no.options.available",
                          })}
                        />
                      )}
                    </FormGroup>
                    <br />
                  </Column>
                </Grid>
                <Grid fullWidth={true}>
                  <Column lg={8} md={4} sm={4}>
                    <FormattedMessage id="systemuserrole.roles.labunit" />
                    <br />
                    <span
                      className="cds--label"
                      data-testid="all-lab-units-exclusive-info"
                    >
                      <FormattedMessage id="systemuserrole.allLabUnits.exclusive.info" />
                    </span>
                  </Column>
                </Grid>
                <br />
                <>
                  {selectedTestSectionList.map((key) => (
                    <Grid
                      fullWidth={true}
                      key={key}
                      style={{ paddingBottom: "10px" }}
                    >
                      <Column lg={4} md={4} sm={4}>
                        <Select
                          id={`select-${key}`}
                          noLabel={true}
                          value={
                            userDataShow?.testSections?.some(
                              (section) => section.id === key,
                            )
                              ? key
                              : ""
                          }
                          onChange={(e) =>
                            handleTestSectionsSelectChange(e, key)
                          }
                        >
                          {userDataShow &&
                          userDataShow.testSections &&
                          userDataShow.testSections.length > 0 ? (
                            userDataShow.testSections
                              .filter(
                                (section) =>
                                  !Object.keys(
                                    selectedTestSectionLabUnits,
                                  ).includes(section.id) || section.id === key,
                              )
                              .map((section) => (
                                <SelectItem
                                  key={`${section.id}-${key}`}
                                  value={section.id}
                                  text={section.value}
                                />
                              ))
                          ) : (
                            <SelectItem
                              key="no-option-test-section"
                              value=""
                              text={intl.formatMessage({
                                id: "label.no.options.available",
                              })}
                            />
                          )}
                        </Select>
                        <br />
                        <Checkbox
                          id={`all-permissions-${key}`}
                          data-testid={`all-permissions-${(userDataShow?.testSections?.find((s) => s.id === key)?.value || key).replace(/\s+/g, "-")}`}
                          labelText={intl.formatMessage({
                            id: "unifiedSystemUser.labUnit.allPermissions",
                          })}
                          checked={hasEveryLabUnitRole(
                            selectedTestSectionLabUnits[key],
                            availableLabUnitRoleIds,
                          )}
                          onChange={() => {
                            setSelectedTestSectionLabUnits((prev) => ({
                              ...prev,
                              [key]: toggleEveryLabUnitRole(
                                prev[key],
                                availableLabUnitRoleIds,
                              ),
                            }));
                            setSaveButton(false);
                            setValidation((prev) => ({
                              ...prev,
                              selectedLab: true,
                            }));
                          }}
                        />
                        <FormGroup
                          key={key}
                          legendId={`labUnitRoles-${key}`}
                          legendText=""
                        >
                          {userDataShow &&
                          userDataShow.labUnitRoles &&
                          userDataShow.labUnitRoles.length > 0 ? (
                            userDataShow.labUnitRoles.map((section) => (
                              <Checkbox
                                key={`${section.elementID}-${key}`}
                                id={`${section.elementID}-${key}`}
                                value={section.roleId}
                                labelText={section.roleName}
                                checked={Boolean(
                                  selectedTestSectionLabUnits[key]?.includes(
                                    section.roleId,
                                  ),
                                )}
                                onChange={() => {
                                  if (
                                    selectedTestSectionLabUnits[key]?.includes(
                                      section.roleId,
                                    )
                                  ) {
                                    removeRoleFromSelectedUnits(
                                      key,
                                      section.roleId,
                                    );
                                  } else {
                                    addRoleToSelectedUnits(key, section.roleId);
                                  }
                                }}
                              />
                            ))
                          ) : (
                            <Checkbox
                              id="no-options-lab-units"
                              value=""
                              labelText={intl.formatMessage({
                                id: "label.no.options.available",
                              })}
                            />
                          )}
                        </FormGroup>
                      </Column>
                      <Column lg={4} md={4} sm={4}>
                        <Button
                          data-cy="removePermission"
                          onClick={() => removeSection(key)}
                          kind="tertiary"
                          type="button"
                        >
                          <FormattedMessage id="systemuserrole.rmpermissions" />
                        </Button>
                      </Column>
                    </Grid>
                  ))}
                </>
                <Grid fullWidth={true}>
                  <Column lg={16} md={8} sm={4}>
                    <Button
                      data-cy="addNewPermission"
                      onClick={addNewSection}
                      disabled={hasAllLabUnitsRow}
                      type="button"
                    >
                      <FormattedMessage id="systemuserrole.newpermissions" />
                    </Button>
                  </Column>
                </Grid>
                <Modal
                  open={pendingAllLabUnitsKey !== null}
                  danger
                  size="sm"
                  modalHeading={intl.formatMessage({
                    id: "systemuserrole.allLabUnits.confirm.title",
                  })}
                  primaryButtonText={intl.formatMessage({
                    id: "systemuserrole.allLabUnits.confirm.primary",
                  })}
                  secondaryButtonText={intl.formatMessage({
                    id: "label.button.cancel",
                  })}
                  onRequestSubmit={applyAllLabUnits}
                  onRequestClose={() => setPendingAllLabUnitsKey(null)}
                  onSecondarySubmit={() => setPendingAllLabUnitsKey(null)}
                >
                  <p>
                    <FormattedMessage id="systemuserrole.allLabUnits.confirm.body" />
                  </p>
                  <UnorderedList>
                    {pendingAllLabUnitsKey !== null &&
                      scopedGrantsReplacedBy(pendingAllLabUnitsKey).map(
                        (grant) => (
                          <ListItem key={grant.id}>
                            {grant.unit}
                            {": "}
                            {grant.roles.length > 0
                              ? grant.roles.join(", ")
                              : intl.formatMessage({
                                  id: "systemuserrole.allLabUnits.confirm.noPermissions",
                                })}
                          </ListItem>
                        ),
                      )}
                  </UnorderedList>
                </Modal>
                <hr />
                <br />
                <Grid fullWidth={true}>
                  <Column lg={16} md={8} sm={4}>
                    <Button
                      disabled={Object.values(validation).some(
                        (value) => !value,
                      )}
                      data-cy="saveButton"
                      onClick={userSavePostCall}
                      type="button"
                    >
                      <FormattedMessage id="label.button.save" />
                    </Button>{" "}
                    <Button
                      onClick={() =>
                        history.push("/MasterListsPage/userManagement")
                      }
                      data-cy="exitButton"
                      kind="tertiary"
                      type="button"
                    >
                      <FormattedMessage id="label.button.exit" />
                    </Button>
                  </Column>
                </Grid>
              </Form>
            </Column>
          </Grid>
        </div>
      </div>
    </>
  );
}

export default injectIntl(UserAddModify);
