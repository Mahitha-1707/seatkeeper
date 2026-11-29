import Wordmark from './Wordmark.jsx';
import Footer from './Footer.jsx';
import { usePageTitle } from '../hooks.js';

/** Shared shell for login, signup, verification and password recovery screens. */
export default function AuthLayout({ title, subtitle, children, alt }) {
  usePageTitle(title);
  return (
    <div className="layout">
      <a className="skip-link" href="#main">Skip to content</a>
      <header className="site-header">
        <div className="container header-row">
          <Wordmark to="/login" />
        </div>
      </header>
      <main id="main" className="auth-main" tabIndex={-1}>
        <div className="auth-card">
          <h1>{title}</h1>
          {subtitle && <p className="muted">{subtitle}</p>}
          {children}
          {alt && <div className="auth-alt">{alt}</div>}
        </div>
      </main>
      <Footer />
    </div>
  );
}
