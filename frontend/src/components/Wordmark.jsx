import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';

/** The ticket-notch mark: a marigold admission ticket with side notches and a perforation. */
export function Mark({ size = 28 }) {
  return (
    <svg className="mark" width={size} height={size} viewBox="0 0 64 64" aria-hidden="true" focusable="false">
      <path fill="#FFC64A" fillRule="evenodd"
            d="M8 14h48a4 4 0 0 1 4 4v8.5a5.5 5.5 0 0 0 0 11V46a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4v-8.5a5.5 5.5 0 0 0 0-11V18a4 4 0 0 1 4-4zm34 6h-4v5h4zm0 9.5h-4v5h4zm0 9.5h-4v5h4z" />
    </svg>
  );
}

export default function Wordmark({ to = '/' }) {
  return (
    <Link to={to} className="wordmark" aria-label={`${SITE.product} by ${SITE.by}, home`}>
      <Mark />
      <span className="wordmark-name">{SITE.product}</span>
      <span className="wordmark-by">by {SITE.by}</span>
    </Link>
  );
}
