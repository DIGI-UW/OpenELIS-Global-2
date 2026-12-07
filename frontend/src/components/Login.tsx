import React, {
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from "react";
import config from "../config.json";
import "./Style.css";
import { FormattedMessage, injectIntl, type IntlShape } from "react-intl";
import { HardwareSecurityModule } from "@carbon/icons-react";
import {
  Form,
  Section,
  Heading,
  FormLabel,
  Grid,
  Column,
  TextInput,
  PasswordInput,
  Button,
  Stack,
  Loading,
} from "@carbon/react";
import { Formik } from "formik";
import { AlertDialog, NotificationKinds } from "./common/CustomNotification";
import UserSessionDetailsContext, {
  type UserSessionDetailsContextValue,
} from "../UserSessionDetailsContext";
import {
  ConfigurationContext,
  NotificationContext,
  type NotificationContextValue,
} from "./layout/contexts";
import { getBranding, type BrandingConfiguration } from "./utils/BrandingUtils";

const LOGIN_LOGO_CACHE_KEY = "openelis.loginLogoUrl";

interface CachedLoginLogo {
  url: string;
  version: number;
}

const readCachedLoginLogo = (): CachedLoginLogo | null => {
  try {
    const raw = sessionStorage.getItem(LOGIN_LOGO_CACHE_KEY);
    if (!raw) return null;

    const parsed: unknown = JSON.parse(raw);
    if (parsed && typeof parsed === "object") {
      const cached = parsed as { url?: unknown; version?: unknown };
      if (typeof cached.url === "string") {
        return {
          url: cached.url,
          version: typeof cached.version === "number" ? cached.version : 0,
        };
      }
    }

    return null;
  } catch {
    return null;
  }
};

const writeCachedLoginLogo = (url: string | null, version: number): void => {
  try {
    if (url) {
      sessionStorage.setItem(
        LOGIN_LOGO_CACHE_KEY,
        JSON.stringify({ url, version }),
      );
    } else {
      sessionStorage.removeItem(LOGIN_LOGO_CACHE_KEY);
    }
  } catch {
    /* storage unavailable — non-fatal */
  }
};

/** `intl` is injected by react-intl's `injectIntl` HOC. */
export interface LoginProps {
  intl: IntlShape;
}

interface LoginValues {
  loginName: string;
  password: string;
}

interface LoginConfigurationProperties {
  useFormLogin?: string;
  useSaml?: string;
  useSamlLoginPage?: string;
  useOauth?: string;
  oauthUrls?: Array<{ key: string; value: string }>;
}

interface LoginBranding extends BrandingConfiguration {
  useHeaderLogoForLogin?: boolean;
  headerLogoUrl?: string;
  loginLogoUrl?: string;
  lastModified?: string;
}

interface LoginConfigurationContext {
  configurationProperties: Record<string, unknown>;
}

function Login(props: LoginProps) {
  const { notificationVisible, addNotification, setNotificationVisible } =
    useContext(NotificationContext) as NotificationContextValue;
  const { configurationProperties: rawConfigurationProperties } = useContext(
    ConfigurationContext,
  ) as LoginConfigurationContext;
  const configurationProperties = rawConfigurationProperties as
    | LoginConfigurationProperties
    | undefined;

  const { userSessionDetails, refresh } = useContext(
    UserSessionDetailsContext,
  ) as UserSessionDetailsContextValue;
  const [submitting, setSubmitting] = useState(false);
  const [loginLogoUrl, setLoginLogoUrl] = useState<string | null>(
    () => readCachedLoginLogo()?.url ?? null,
  );
  const [brandingResolved, setBrandingResolved] = useState<boolean>(
    () => readCachedLoginLogo() !== null,
  );
  const [logoVersion, setLogoVersion] = useState<number>(
    () => readCachedLoginLogo()?.version ?? 0,
  );
  const samlRedirectInitiatedRef = useRef(false);
  const shouldAutoRedirectToSaml =
    configurationProperties?.useSaml === "true" &&
    configurationProperties?.useSamlLoginPage === "false" &&
    !userSessionDetails.authenticated;
  const userIsActiveRef = useRef(false); // Track if user is actively typing without triggering re-renders
  const activityResetTimerRef = useRef<ReturnType<typeof setTimeout> | null>(
    null,
  );
  const markUserActive = useCallback(() => {
    userIsActiveRef.current = true;
    if (activityResetTimerRef.current) {
      clearTimeout(activityResetTimerRef.current);
    }
    activityResetTimerRef.current = setTimeout(() => {
      userIsActiveRef.current = false;
    }, 5000);
  }, []);
  const firstInput = useRef<HTMLInputElement>(null);

  // Auto-redirect to SAML if configured to bypass login page
  useEffect(() => {
    if (shouldAutoRedirectToSaml && !samlRedirectInitiatedRef.current) {
      // Mark as initiated to prevent multiple redirects
      samlRedirectInitiatedRef.current = true;

      // Use full-page redirect instead of popup to avoid popup blockers
      // Add 'redirect=true' parameter to tell backend to redirect to dashboard after auth
      window.location.href =
        config.serverBaseUrl + "/LoginPage?useSAML=true&redirect=true";
    }
  }, [shouldAutoRedirectToSaml]);

  const showsFormLogin = configurationProperties?.useFormLogin == "true";

  useEffect(() => {
    if (showsFormLogin) {
      firstInput?.current?.focus();
    }
  }, [showsFormLogin]);

  useEffect(() => {
    // Poll every 10s, but skip polling while the user is actively typing.
    // Using a ref (not state) keeps a single stable interval alive across renders.
    const interval = setInterval(() => {
      if (!userIsActiveRef.current) {
        refresh();
      }
    }, 1000 * 10);

    return () => {
      clearInterval(interval);
      if (activityResetTimerRef.current) {
        clearTimeout(activityResetTimerRef.current);
      }
    };
  }, [refresh]);

  // Load branding configuration for login logo
  // Colors are handled by App.js
  useEffect(() => {
    getBranding((response) => {
      const branding = response as LoginBranding | undefined;

      if (branding === undefined) {
        setBrandingResolved(true);
        return;
      }

      let newUrl: string | null = null;
      if (branding?.useHeaderLogoForLogin && branding.headerLogoUrl) {
        newUrl = branding.headerLogoUrl;
      } else if (branding?.loginLogoUrl) {
        newUrl = branding.loginLogoUrl;
      }

      if (!newUrl) {
        writeCachedLoginLogo(null, 0);
        setLoginLogoUrl(null);
        setBrandingResolved(true);
        return;
      }

      const revision =
        typeof branding?.lastModified === "string"
          ? Date.parse(branding.lastModified)
          : Number.NaN;
      const cached = readCachedLoginLogo();
      const newVersion = !Number.isNaN(revision)
        ? revision
        : cached?.url === newUrl
          ? cached.version
          : Date.now();
      writeCachedLoginLogo(newUrl, newVersion);
      setLoginLogoUrl(newUrl);
      setLogoVersion(newVersion);
      setBrandingResolved(true);
    });
  }, []);

  useEffect(() => {
    if (userSessionDetails.authenticated) {
      window.location.href = "/";
    }
  }, [userSessionDetails]);

  const loginMessage = () => {
    // Add cache-busting parameter to prevent stale logo display after upload
    const logoSrc = loginLogoUrl
      ? `${config.serverBaseUrl}${loginLogoUrl}?v=${logoVersion}`
      : brandingResolved
        ? `images/openelis_logo_full.png`
        : null;

    return (
      <>
        <Column lg={6} md={0} sm={0} />
        <Column lg={4} md={8} sm={4}>
          {logoSrc ? (
            <picture>
              <img
                src={logoSrc}
                alt="fullsize logo"
                width="300"
                height="56"
                style={{ objectFit: "contain" }}
                onError={(event: React.SyntheticEvent<HTMLImageElement>) => {
                  // Fallback to default logo if custom logo fails to load
                  event.currentTarget.src = `images/openelis_logo_full.png`;
                }}
              />
            </picture>
          ) : (
            <div style={{ width: 300, height: 56 }} aria-hidden="true" />
          )}
        </Column>
        <Column lg={6} md={0} sm={0} />
        <Column lg={6} md={0} sm={0} />
        <Column lg={4} md={8} sm={4}>
          <FormattedMessage id="login.notice.message" />
        </Column>
        <Column lg={6} md={0} sm={0} />
      </>
    );
  };

  const doLogin = (data: LoginValues) => {
    setSubmitting(true);
    fetch(config.serverBaseUrl + "/ValidateLogin?apiCall=true", {
      //includes the browser sessionId in the Header for Authentication on the backend server
      credentials: "include",
      method: "POST",
      headers: {
        "Content-Type": "application/x-www-form-urlencoded",
      },
      body: new URLSearchParams({
        loginName: data.loginName,
        password: data.password,
      }).toString(),
    })
      .then(async (response) => {
        setSubmitting(false);
        // get json response here
        const loginResponse = (await response.json()) as { error: string };
        if (response.status === 200) {
          window.location.href = "/";
        } else {
          addNotification({
            title: props.intl.formatMessage({
              id: "notification.title",
            }),
            message: props.intl.formatMessage({
              id: loginResponse.error,
            }),
            kind: NotificationKinds.error,
          });
          setNotificationVisible(true);
        }
      })
      .catch((error) => {
        setSubmitting(false);
        console.error(error);
        if (error instanceof SyntaxError) {
          addNotification({
            title: props.intl.formatMessage({
              id: "notification.title",
            }),
            message: props.intl.formatMessage({
              id: "notification.login.syntax.error",
            }),
            kind: NotificationKinds.error,
          });
          setNotificationVisible(true);
        } else {
          addNotification({
            title: props.intl.formatMessage({
              id: "notification.title",
            }),
            message: props.intl.formatMessage({
              id: "notification.login.generic.error",
            }),
            kind: NotificationKinds.error,
          });
          setNotificationVisible(true);
        }
      });
  };

  const renderOauthButtons = () => {
    return (
      <span id="oauth-buttons">
        {configurationProperties?.oauthUrls?.map((url) => (
          <Button
            key={url.key}
            type="button"
            renderIcon={HardwareSecurityModule}
            onClick={() => {
              window.location.href = config.serverBaseUrl + "/" + url.value;
            }}
          >
            <FormattedMessage id="label.button.login.sso" />
          </Button>
        ))}
      </span>
    );
  };

  return (
    <>
      <div
        data-cy="login-Page-Content"
        className="loginPageContent oe-loginPageContent"
      >
        {notificationVisible === true ? <AlertDialog /> : ""}
        <div className="oe-loginPageCenter">
          <Grid fullWidth={true}>{loginMessage()}</Grid>
          <Grid fullWidth={false}>
            <Column lg={16}>
              <br />
              <br />
            </Column>
            <Column lg={6} md={0} sm={0} />
            <Column lg={4} md={8} sm={4}>
              <Section>
                {shouldAutoRedirectToSaml ? (
                  <Stack gap={5}>
                    <FormLabel>
                      <Heading>
                        <FormattedMessage id="login.title" />
                      </Heading>
                    </FormLabel>
                    <div style={{ textAlign: "center", padding: "2rem" }}>
                      <Loading
                        description={props.intl.formatMessage({
                          id: "login.redirecting.sso",
                        })}
                        withOverlay={false}
                      />
                      <p style={{ marginTop: "1rem" }}>
                        <FormattedMessage id="login.redirecting.sso" />
                      </p>
                    </div>
                  </Stack>
                ) : (
                  <Formik<LoginValues>
                    initialValues={{
                      loginName: "",
                      password: "",
                    }}
                    onSubmit={(values) => doLogin(values)}
                  >
                    {({ isValid, handleChange, handleSubmit }) => (
                      <Form onSubmit={handleSubmit}>
                        <Stack gap={5}>
                          <FormLabel>
                            <Heading>
                              <FormattedMessage id="login.title" />
                            </Heading>
                          </FormLabel>
                          {showsFormLogin && (
                            <>
                              <TextInput
                                id="loginName"
                                name="loginName"
                                invalidText={props.intl.formatMessage({
                                  id: "login.msg.username.missing",
                                })}
                                labelText={props.intl.formatMessage({
                                  id: "login.msg.username",
                                })}
                                hideLabel={true}
                                placeholder={props.intl.formatMessage({
                                  id: "login.msg.username",
                                })}
                                autoComplete="off"
                                ref={firstInput}
                                onFocus={markUserActive}
                                onChange={(event) => {
                                  markUserActive();
                                  handleChange(event);
                                }}
                              />
                              <PasswordInput
                                id="password"
                                name="password"
                                invalidText={props.intl.formatMessage({
                                  id: "login.msg.password.missing",
                                })}
                                labelText={props.intl.formatMessage({
                                  id: "login.msg.password",
                                })}
                                hideLabel={true}
                                placeholder={props.intl.formatMessage({
                                  id: "login.msg.password",
                                })}
                                onFocus={markUserActive}
                                onChange={(event) => {
                                  markUserActive();
                                  handleChange(event);
                                }}
                              />
                              <Stack orientation="horizontal">
                                <Button
                                  type="submit"
                                  disabled={!isValid}
                                  data-cy="loginButton"
                                >
                                  <FormattedMessage id="label.button.login" />
                                  <Loading
                                    small={true}
                                    withOverlay={false}
                                    className={submitting ? "show" : "hidden"}
                                  />
                                </Button>

                                <Button
                                  data-cy="changePassword"
                                  type="button"
                                  onClick={() => {
                                    window.location.href =
                                      "/ChangePasswordLogin";
                                  }}
                                >
                                  <FormattedMessage id="label.button.changepassword" />
                                </Button>
                              </Stack>
                            </>
                          )}
                          {configurationProperties?.useSaml == "true" &&
                            configurationProperties?.useSamlLoginPage !==
                              "false" && (
                              <Button
                                type="button"
                                renderIcon={HardwareSecurityModule}
                                onClick={() => {
                                  // Use full-page redirect instead of popup to avoid popup blockers
                                  window.location.href =
                                    config.serverBaseUrl +
                                    "/LoginPage?useSAML=true&redirect=true";
                                }}
                              >
                                <FormattedMessage id="label.button.login.sso" />
                              </Button>
                            )}
                          {configurationProperties?.useOauth == "true" &&
                            renderOauthButtons()}
                        </Stack>
                      </Form>
                    )}
                  </Formik>
                )}
              </Section>
            </Column>
            <Column lg={6} md={0} sm={0} />
            <Column lg={0} md={0} sm={0}>
              {loginMessage()}
            </Column>
          </Grid>
        </div>
      </div>
    </>
  );
}

export default injectIntl(Login);
