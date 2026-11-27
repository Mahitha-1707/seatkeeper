import { useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';
import Notice from '../components/Notice.jsx';

export default function SignupPage() {
  const { user, signup } = useAuth();
  const navigate = useNavigate();
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to="/events" replace />;

  const onSubmit = async (e) => {
    e.preventDefault();
    if (password.length < 8) {
      setError('Password must be at least 8 characters.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await signup(email, password, displayName);
      navigate('/events', { replace: true });
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <section aria-labelledby="signup-title" className="narrow">
      <h1 id="signup-title">Create an account</h1>
      <form className="card form" onSubmit={onSubmit}>
        <div className="field">
          <label htmlFor="signup-name">Name</label>
          <input id="signup-name" autoComplete="name" maxLength={100}
                 value={displayName} onChange={(e) => setDisplayName(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="signup-email">Email</label>
          <input id="signup-email" type="email" autoComplete="email" required
                 value={email} onChange={(e) => setEmail(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="signup-password">Password</label>
          <input id="signup-password" type="password" autoComplete="new-password" required minLength={8} maxLength={72}
                 aria-describedby="signup-password-hint"
                 value={password} onChange={(e) => setPassword(e.target.value)} />
          <span id="signup-password-hint" className="hint">8 to 72 characters.</span>
        </div>
        <Notice kind="error">{error}</Notice>
        <button type="submit" className="btn btn-primary" disabled={busy}>{busy ? 'Creating account...' : 'Sign up'}</button>
      </form>
      <p>New accounts can book seats. Organiser access is granted by the site operator.</p>
      <p>Already have an account? <Link to="/login">Log in</Link></p>
    </section>
  );
}
