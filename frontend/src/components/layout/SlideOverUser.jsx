import React from "react";
import PropTypes from "prop-types";
import { FormattedMessage } from "react-intl";
import { Select, SelectItem, Theme } from "@carbon/react";
import {
  LocationFilled,
  Logout,
  Password,
  UserAvatarFilledAlt,
} from "@carbon/icons-react";
import "./SlideOverUser.scss";

const SlideOverUser = ({
  userSessionDetails,
  releaseNumber,
  languages,
  locale,
  onChangeLanguage,
  onChangePassword,
  onLogout,
  label,
}) => {
  const authenticated = userSessionDetails.authenticated === true;
  const fullName = [userSessionDetails.firstName, userSessionDetails.lastName]
    .filter(Boolean)
    .join(" ");

  return (
    <Theme theme="white">
      <nav aria-label={label} className="slide-over-user headerPanel">
        <ul className="slide-over-user__list">
          {authenticated && (
            <>
              <li className="slide-over-user__item slide-over-user__detail">
                <UserAvatarFilledAlt
                  size={16}
                  className="slide-over-user__icon"
                  aria-hidden="true"
                />
                <span>{fullName}</span>
              </li>
              {userSessionDetails.loginLabUnit && (
                <li className="slide-over-user__item slide-over-user__detail">
                  <LocationFilled
                    size={16}
                    className="slide-over-user__icon"
                    aria-hidden="true"
                  />
                  <span>{userSessionDetails.loginLabUnit}</span>
                </li>
              )}
            </>
          )}
          <li className="slide-over-user__item slide-over-user__locale">
            <Select
              id="selector"
              name="selectLocale"
              className="selectLocale"
              labelText={<FormattedMessage id="header.label.selectlocale" />}
              onChange={(event) => onChangeLanguage(event.target.value)}
              value={locale}
            >
              {Object.entries(languages).map(([code, { label: text }]) => (
                <SelectItem key={code} text={text} value={code} />
              ))}
            </Select>
          </li>
          {authenticated && (
            <>
              <li className="slide-over-user__item">
                <button
                  type="button"
                  data-cy="headerChangePassword"
                  className="slide-over-user__button"
                  onClick={onChangePassword}
                >
                  <Password
                    size={16}
                    className="slide-over-user__icon"
                    aria-hidden="true"
                  />
                  <span className="slide-over-user__label">
                    <FormattedMessage id="label.button.changepassword" />
                  </span>
                </button>
              </li>
              <li className="slide-over-user__item">
                <button
                  type="button"
                  data-cy="logOut"
                  className="slide-over-user__button"
                  onClick={onLogout}
                >
                  <Logout
                    size={16}
                    className="slide-over-user__icon"
                    aria-hidden="true"
                  />
                  <span className="slide-over-user__label">
                    <FormattedMessage id="header.label.logout" />
                  </span>
                </button>
              </li>
            </>
          )}
          <li className="slide-over-user__item slide-over-user__version">
            <span>
              <FormattedMessage id="header.label.version" /> {releaseNumber}
            </span>
          </li>
        </ul>
      </nav>
    </Theme>
  );
};

SlideOverUser.propTypes = {
  userSessionDetails: PropTypes.shape({
    authenticated: PropTypes.bool,
    firstName: PropTypes.string,
    lastName: PropTypes.string,
    loginLabUnit: PropTypes.string,
  }).isRequired,
  releaseNumber: PropTypes.string,
  languages: PropTypes.objectOf(
    PropTypes.shape({ label: PropTypes.string.isRequired }),
  ).isRequired,
  locale: PropTypes.string.isRequired,
  onChangeLanguage: PropTypes.func.isRequired,
  onChangePassword: PropTypes.func.isRequired,
  onLogout: PropTypes.func.isRequired,
  label: PropTypes.string,
};

export default SlideOverUser;
