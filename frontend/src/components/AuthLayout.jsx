import Wordmark from './Wordmark.jsx';
import Footer from './Footer.jsx';
import Poster from './Poster.jsx';
import { usePageTitle } from '../hooks.js';

/**
 * Shared shell for sign in, account creation and password recovery. On wide screens an editorial
 * panel (three overlapping event prints: a workshop, a concert, a talk) sits beside the form; on
 * phones it shrinks to a short banner so the form is visible straight away.
 */
export default function AuthLayout({ title, subtitle, children, alt }) {
  usePageTitle(title);
  return (
    <div className="layout auth-layout">
      <a className="skip-link" href="#main">Skip to content</a>
      <div className="auth-split">
        <section className="auth-art" aria-label="SeatKeeper">
          <div className="auth-art-top"><Wordmark to="/login" /></div>
          <div className="auth-prints" aria-hidden="true">
            <div className="auth-print auth-print-1"><Poster event={{ id: 'login-workshop', category: 'WORKSHOP' }} /></div>
            <div className="auth-print auth-print-2"><Poster event={{ id: 'login-concert', category: 'CONCERT' }} /></div>
            <div className="auth-print auth-print-3"><Poster event={{ id: 'login-talk', category: 'TALK' }} /></div>
          </div>
          <div className="auth-art-copy">
            <p className="auth-headline">Take your seat.</p>
            <p className="auth-strap">Reserve seats for workshops, concerts, talks, and more.</p>
          </div>
        </section>
        <main id="main" className="auth-main" tabIndex={-1}>
          <div className="auth-card">
            <h1>{title}</h1>
            {subtitle && <p className="muted">{subtitle}</p>}
            {children}
            {alt && <div className="auth-alt">{alt}</div>}
          </div>
        </main>
      </div>
      <Footer />
    </div>
  );
}
