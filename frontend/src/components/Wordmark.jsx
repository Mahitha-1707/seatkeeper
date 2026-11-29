import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';

export default function Wordmark({ to = '/' }) {
  return (
    <Link to={to} className="wordmark" aria-label={`${SITE.product} by ${SITE.by}, home`}>
      <img src="/favicon.svg" alt="" width="28" height="28" />
      <span>{SITE.product}</span>
      <span className="wordmark-by">by {SITE.by}</span>
    </Link>
  );
}
