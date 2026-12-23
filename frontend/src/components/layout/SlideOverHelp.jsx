import React from "react";
import PropTypes from "prop-types";
import { useIntl } from "react-intl";
import { Theme } from "@carbon/react";
import { Catalog, Document, Launch, Video } from "@carbon/icons-react";
import "./SlideOverHelp.scss";

const HELP_ITEMS = [
  {
    type: "manual",
    labelId: "banner.menu.help.usermanual",
    Icon: Document,
  },
  {
    type: "tutorials",
    labelId: "banner.menu.help.about",
    Icon: Video,
  },
  {
    type: "release-notes",
    labelId: "banner.menu.help.contact",
    Icon: Catalog,
  },
];

const SlideOverHelp = ({ helpUrls, useInAppManual = false, onOpenHelp }) => {
  const intl = useIntl();

  return (
    <Theme theme="white">
      <nav aria-label="Help Panel" className="slide-over-help">
        <ul className="slide-over-help__list">
          {HELP_ITEMS.map(({ type, labelId, Icon }) => {
            const isDisabled = !(
              helpUrls[type] ||
              (type === "manual" && useInAppManual)
            );

            return (
              <li key={type} className="slide-over-help__item">
                <button
                  type="button"
                  className="slide-over-help__button"
                  disabled={isDisabled}
                  onClick={() => onOpenHelp(type)}
                >
                  <Icon
                    size={16}
                    className="slide-over-help__icon"
                    aria-hidden="true"
                  />
                  <span className="slide-over-help__label">
                    {intl.formatMessage({ id: labelId })}
                  </span>
                  <Launch
                    size={16}
                    className="slide-over-help__external-icon"
                    aria-hidden="true"
                  />
                </button>
              </li>
            );
          })}
        </ul>
      </nav>
    </Theme>
  );
};

SlideOverHelp.propTypes = {
  helpUrls: PropTypes.shape({
    manual: PropTypes.string,
    tutorials: PropTypes.string,
    "release-notes": PropTypes.string,
  }).isRequired,
  useInAppManual: PropTypes.bool,
  onOpenHelp: PropTypes.func.isRequired,
};

export default SlideOverHelp;
