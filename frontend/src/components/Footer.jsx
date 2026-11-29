import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';

export default function Footer() {
  return (
    <footer className="site-footer">
      <div className="container footer-row">
        <p>{SITE.product} by {SITE.by}</p>
        <nav aria-label="Footer">
          <ul className="footer-links">
            <li><Link to="/privacy">Privacy</Link></li>
            <li><Link to="/terms">Terms</Link></li>
            <li><Link to="/support">Support</Link></li>
          </ul>
        </nav>
      </div>
    </footer>
  );
}
