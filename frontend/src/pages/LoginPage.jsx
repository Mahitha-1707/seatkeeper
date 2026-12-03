import { useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';
import AuthLayout from '../components/AuthLayout.jsx';
import PasswordField from '../components/PasswordField.jsx';
import Notice from '../components/Notice.jsx';
import { messageFor } from '../errors.js';
import { homeFor } from '../components/RoleChoice.jsx';

const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

/**
 * Only same-site paths like "/bookings" are allowed after login. Anything a browser could read as
 * another origin ("//evil", "/\evil", "http:") falls back to /events (open-redirect guard,
 * GHSA-wrjc-x8rr-h8h6 in react-router 6).
 */
export function safeReturnPath(from) {
  if (typeof from !== 'string' || !/^\/[A-Za-z0-9/_-]*$/.test(from) || from.startsWith('//')) {
    return '/events';
  }
  return from;
}

export default function LoginPage() {
  const { user, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to="/events" replace />;

  const validate = () => {
    const next = {};
    if (!EMAIL.test(email.trim())) next.email = 'Enter the email address you signed up with.';
    if (!password) next.password = 'Enter your password.';
    setErrors(next);
    return Object.keys(next).length === 0;
  };

  const onSubmit = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!validate()) return;
    setBusy(true);
    try {
      const u = await login(email.trim(), password);
      // A saved return path wins; otherwise each account type lands on its own home page.
      navigate(location.state?.from ? safeReturnPath(location.state.from) : homeFor(u), { replace: true });
    } catch (err) {
      // Keep the email; clear nothing else so the user can correct and resubmit.
      setFormError(messageFor(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <AuthLayout
      title="Sign in"
      subtitle="Welcome back. Sign in to hold and book seats, or to manage your events."
      alt={<p>New to SeatKeeper? <Link to="/signup">Create an account</Link></p>}
    >
      <form className="form" onSubmit={onSubmit} noValidate>
        {formError && <Notice kind="error">{formError}</Notice>}
        <div className="field">
          <label htmlFor="login-email">Email</label>
          <input
            id="login-email"
            name="email"
            type="email"
            autoComplete="username"
            inputMode="email"
            autoCapitalize="none"
            spellCheck={false}
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            onBlur={() => errors.email && validate()}
            aria-invalid={errors.email ? 'true' : undefined}
            aria-describedby={errors.email ? 'login-email-error' : undefined}
            required
          />
          {errors.email && <p id="login-email-error" className="field-error">{errors.email}</p>}
        </div>
        <PasswordField
          id="login-password"
          label="Password"
          autoComplete="current-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          error={errors.password}
        />
        {/* After the password field so keyboard order is email, password, show, forgot, submit. */}
        <p className="small forgot-link"><Link to="/forgot-password">Forgot password?</Link></p>
        <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
          {busy ? 'Signing in...' : 'Sign in'}
        </button>
      </form>
    </AuthLayout>
  );
}
