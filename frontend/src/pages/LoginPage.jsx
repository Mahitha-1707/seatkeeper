import { useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';
import Notice from '../components/Notice.jsx';

/**
 * Only same-site paths like "/bookings" are allowed after login. Anything that a browser could
 * read as another origin ("//evil", "/\evil", "http:") falls back to /events (open-redirect guard,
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
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to="/events" replace />;

  const onSubmit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await login(email, password);
      navigate(safeReturnPath(location.state?.from), { replace: true });
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <section aria-labelledby="login-title" className="narrow">
      <h1 id="login-title">Log in</h1>
      <form className="card form" onSubmit={onSubmit}>
        <div className="field">
          <label htmlFor="login-email">Email</label>
          <input id="login-email" type="email" autoComplete="email" required
                 value={email} onChange={(e) => setEmail(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="login-password">Password</label>
          <input id="login-password" type="password" autoComplete="current-password" required
                 value={password} onChange={(e) => setPassword(e.target.value)} />
        </div>
        <Notice kind="error">{error}</Notice>
        <button type="submit" className="btn btn-primary" disabled={busy}>{busy ? 'Logging in...' : 'Log in'}</button>
      </form>
      <p>No account yet? <Link to="/signup">Sign up</Link></p>
    </section>
  );
}
