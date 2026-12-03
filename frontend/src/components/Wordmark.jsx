import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';

/** The SeatKeeper mark: a theatre seat whose backrest is a notched ticket. */
export function Mark({ size = 30 }) {
  return (
    <svg className="mark" width={size} height={size} viewBox="0 0 64 64" aria-hidden="true" focusable="false">
      <path fill="#FFC64A"
            d="M20 5h24a7 7 0 0 1 7 7v5.5a4.5 4.5 0 0 0 0 9V37H13V26.5a4.5 4.5 0 0 0 0-9V12a7 7 0 0 1 7-7zM4 30a3 3 0 0 1 6 0v11h44V30a3 3 0 0 1 6 0v19a5 5 0 0 1-5 5h-4v5h-6v-5H19v5h-6v-5H9a5 5 0 0 1-5-5z" />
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
