import { useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';
import AuthLayout from '../components/AuthLayout.jsx';
import PasswordField from '../components/PasswordField.jsx';
import Notice from '../components/Notice.jsx';
import { messageFor } from '../errors.js';

const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

function utf8Length(s) {
  return new TextEncoder().encode(s).length;
}

export default function SignupPage() {
  const { user, signup } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to="/events" replace />;

  const validate = () => {
    const next = {};
    if (!name.trim()) next.name = 'Enter your name.';
    else if (name.trim().length > 100) next.name = 'Name must be 100 characters or fewer.';
    if (!EMAIL.test(email.trim())) next.email = 'Enter a valid email address, like name@example.com.';
    if (password.length < 8) next.password = 'Use at least 8 characters.';
    else if (utf8Length(password) > 72) next.password = 'Use 72 characters or fewer.';
    setErrors(next);
    return Object.keys(next).length === 0;
  };

  const onSubmit = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!validate()) return;
    setBusy(true);
    try {
      await signup(email.trim(), password, name.trim());
      navigate('/events', { replace: true });
    } catch (err) {
      if (err.code === 'EMAIL_TAKEN') setErrors({ email: messageFor(err) });
      else setFormError(messageFor(err));
    } finally {
      setBusy(false);
    }
  };

  const fieldProps = (key) => ({
    'aria-invalid': errors[key] ? 'true' : undefined,
    'aria-describedby': errors[key] ? `signup-${key}-error` : undefined,
    onBlur: () => errors[key] && validate(),
  });

  return (
    <AuthLayout
      title="Create your account"
      subtitle="Hold and book seats in a few steps."
      alt={<p>Already have an account? <Link to="/login">Log in</Link></p>}
    >
      <form className="form" onSubmit={onSubmit} noValidate>
        {formError && <Notice kind="error">{formError}</Notice>}
        <div className="field">
          <label htmlFor="signup-name">Full name</label>
          <input id="signup-name" name="name" type="text" autoComplete="name" maxLength={100}
                 value={name} onChange={(e) => setName(e.target.value)} required {...fieldProps('name')} />
          {errors.name && <p id="signup-name-error" className="field-error">{errors.name}</p>}
        </div>
        <div className="field">
          <label htmlFor="signup-email">Email</label>
          <input id="signup-email" name="email" type="email" autoComplete="email" inputMode="email"
                 autoCapitalize="none" spellCheck={false} value={email}
                 onChange={(e) => setEmail(e.target.value)} required {...fieldProps('email')} />
          {errors.email && (
            <p id="signup-email-error" className="field-error">
              {errors.email} {errors.email.includes('already exists') && <Link to="/login">Log in</Link>}
            </p>
          )}
        </div>
        <PasswordField
          id="signup-password"
          label="Password"
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          hint="8 to 72 characters."
          error={errors.password}
        />
        <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
          {busy ? 'Creating account...' : 'Create account'}
        </button>
        <p className="hint">New accounts can book seats. Organiser access is approved by the SeatKeeper team.</p>
      </form>
    </AuthLayout>
  );
}
