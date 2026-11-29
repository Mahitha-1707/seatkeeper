import { Link } from 'react-router-dom';
import AuthLayout from '../components/AuthLayout.jsx';
import Notice from '../components/Notice.jsx';
import { SITE } from '../siteConfig.js';

// Self-service reset by email arrives with email delivery (upgrade phase 2). Until then this
// page says so plainly rather than offering a form that would not send anything.
export default function ForgotPasswordPage() {
  return (
    <AuthLayout
      title="Reset your password"
      alt={<p><Link to="/login">Back to log in</Link></p>}
    >
      <div className="stack auth-body">
        <Notice kind="info">
          <p>Password reset by email is not available yet.</p>
          <p>
            {SITE.supportEmail
              ? <>Email <a href={`mailto:${SITE.supportEmail}`}>{SITE.supportEmail}</a> from the address on your account and we will help you get back in.</>
              : <>Contact the SeatKeeper team through the <Link to="/support">Support page</Link> and we will help you get back in.</>}
          </p>
        </Notice>
      </div>
    </AuthLayout>
  );
}
