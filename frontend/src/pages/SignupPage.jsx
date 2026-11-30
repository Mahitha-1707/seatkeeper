import { useEffect, useRef, useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { msUntil, syncClock } from '../clock.js';
import AuthLayout from '../components/AuthLayout.jsx';
import PasswordField from '../components/PasswordField.jsx';
import Notice from '../components/Notice.jsx';
import RoleChoice, { homeFor } from '../components/RoleChoice.jsx';
import { messageFor } from '../errors.js';
import { useTick } from '../hooks.js';

const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

function utf8Length(s) {
  return new TextEncoder().encode(s).length;
}

function passwordProblem(password) {
  if (password.length < 8) return 'Use at least 8 characters. A short phrase works well.';
  if (utf8Length(password) > 72) return 'Use 72 characters or fewer.';
  return null;
}

/** One-step signup, used while email verification is switched off on the server. */
function DirectSignup() {
  const { signup } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [role, setRole] = useState('ATTENDEE');
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [busy, setBusy] = useState(false);

  const validate = () => {
    const next = {};
    if (!name.trim()) next.name = 'Enter your name.';
    if (!EMAIL.test(email.trim())) next.email = 'Enter a valid email address, like name@example.com.';
    const pw = passwordProblem(password);
    if (pw) next.password = pw;
    setErrors(next);
    return Object.keys(next).length === 0;
  };

  const onSubmit = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!validate()) return;
    setBusy(true);
    try {
      const u = await signup(email.trim(), password, name.trim(), role);
      navigate(homeFor(u), { replace: true });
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
  });

  return (
    <form className="form" onSubmit={onSubmit} noValidate>
      {formError && <Notice kind="error">{formError}</Notice>}
      <RoleChoice value={role} onChange={setRole} name="signup-role" />
      <div className="field">
        <label htmlFor="signup-name">Full name</label>
        <input id="signup-name" type="text" autoComplete="name" maxLength={100}
               value={name} onChange={(e) => setName(e.target.value)} required {...fieldProps('name')} />
        {errors.name && <p id="signup-name-error" className="field-error">{errors.name}</p>}
      </div>
      <div className="field">
        <label htmlFor="signup-email">Email</label>
        <input id="signup-email" type="email" autoComplete="email" inputMode="email" autoCapitalize="none"
               spellCheck={false} value={email} onChange={(e) => setEmail(e.target.value)} required {...fieldProps('email')} />
        {errors.email && <p id="signup-email-error" className="field-error">{errors.email}</p>}
      </div>
      <PasswordField id="signup-password" label="Password" autoComplete="new-password" value={password}
                     onChange={(e) => setPassword(e.target.value)} hint="8 to 72 characters. Long passphrases are welcome."
                     error={errors.password} />
      <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
        {busy ? 'Creating account...' : 'Create account'}
      </button>
    </form>
  );
}

/** Three steps: name and email, then the emailed code, then a password. */
function VerifiedSignup() {
  useTick(1000);
  const { completeSignup } = useAuth();
  const navigate = useNavigate();
  const heading = useRef(null);
  const [step, setStep] = useState('email');
  const [role, setRole] = useState('ATTENDEE');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [challenge, setChallenge] = useState(null);
  const [code, setCode] = useState('');
  const [grant, setGrant] = useState(null);
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [info, setInfo] = useState(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    heading.current?.focus();
  }, [step]);

  const onStart = async (e) => {
    e.preventDefault();
    setFormError(null);
    const next = {};
    if (!name.trim()) next.name = 'Enter your name.';
    if (!EMAIL.test(email.trim())) next.email = 'Enter a valid email address, like name@example.com.';
    setErrors(next);
    if (Object.keys(next).length) return;
    setBusy(true);
    try {
      const c = await api.signupStart(name.trim(), email.trim());
      syncClock(c.serverTime);
      setChallenge(c);
      setCode('');
      setInfo(`We sent a 6-digit code to ${c.maskedEmail}. It expires in 10 minutes.`);
      setStep('code');
    } catch (err) {
      setFormError(messageFor(err));
    } finally {
      setBusy(false);
    }
  };

  const onResend = async () => {
    setFormError(null);
    setBusy(true);
    try {
      const c = await api.signupResend(challenge.challengeId);
      syncClock(c.serverTime);
      setChallenge(c);
      setCode('');
      setInfo(`We sent a new code to ${c.maskedEmail}. Earlier codes no longer work.`);
    } catch (err) {
      setFormError(messageFor(err));
    } finally {
      setBusy(false);
    }
  };

  const onVerify = async (e) => {
    e.preventDefault();
    setFormError(null);
    const digits = code.replace(/\D/g, '');
    if (digits.length !== 6) {
      setErrors({ code: 'Enter the 6-digit code from the email.' });
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      const v = await api.signupVerify(challenge.challengeId, digits);
      setGrant(v.enrollmentToken);
      setInfo(null);
      setStep('password');
    } catch (err) {
      setErrors({ code: messageFor(err) });
    } finally {
      setBusy(false);
    }
  };

  const onComplete = async (e) => {
    e.preventDefault();
    setFormError(null);
    const pw = passwordProblem(password);
    if (pw) {
      setErrors({ password: pw });
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      const u = await completeSignup(grant, password, role);
      navigate(homeFor(u), { replace: true });
    } catch (err) {
      if (['ENROLLMENT_EXPIRED', 'INVALID_ENROLLMENT'].includes(err.code)) {
        setStep('email');
        setInfo(null);
      }
      setFormError(messageFor(err));
    } finally {
      setBusy(false);
    }
  };

  const changeEmail = () => {
    setStep('email');
    setChallenge(null);
    setCode('');
    setErrors({});
    setFormError(null);
    setInfo(null);
  };

  const resendWait = challenge ? Math.max(0, Math.ceil(msUntil(challenge.resendAvailableAt) / 1000)) : 0;

  return (
    <div className="auth-body stack">
      <p className="muted small">Step {step === 'email' ? 1 : step === 'code' ? 2 : 3} of 3</p>
      <h2 ref={heading} tabIndex={-1} className="step-title">
        {step === 'email' ? 'Your details' : step === 'code' ? 'Check your email' : 'Choose a password'}
      </h2>
      {formError && <Notice kind="error">{formError}</Notice>}
      {info && <Notice kind="info">{info}</Notice>}

      {step === 'email' && (
        <form className="form" onSubmit={onStart} noValidate>
          <RoleChoice value={role} onChange={setRole} name="v-role" />
          <div className="field">
            <label htmlFor="v-name">Full name</label>
            <input id="v-name" type="text" autoComplete="name" maxLength={100} value={name}
                   onChange={(e) => setName(e.target.value)} aria-invalid={errors.name ? 'true' : undefined}
                   aria-describedby={errors.name ? 'v-name-error' : undefined} />
            {errors.name && <p id="v-name-error" className="field-error">{errors.name}</p>}
          </div>
          <div className="field">
            <label htmlFor="v-email">Email</label>
            <input id="v-email" type="email" autoComplete="email" inputMode="email" autoCapitalize="none" spellCheck={false}
                   value={email} onChange={(e) => setEmail(e.target.value)} aria-invalid={errors.email ? 'true' : undefined}
                   aria-describedby={errors.email ? 'v-email-error' : 'v-email-hint'} />
            <p id="v-email-hint" className="hint">We will email you a 6-digit code to confirm it is yours.</p>
            {errors.email && <p id="v-email-error" className="field-error">{errors.email}</p>}
          </div>
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? 'Sending code...' : 'Send code'}
          </button>
        </form>
      )}

      {step === 'code' && (
        <form className="form" onSubmit={onVerify} noValidate>
          <div className="field">
            <label htmlFor="v-code">6-digit code</label>
            <input id="v-code" className="otp-input" type="text" inputMode="numeric" autoComplete="one-time-code"
                   pattern="[0-9]*" maxLength={12} value={code}
                   onChange={(e) => setCode(e.target.value.replace(/[^\d]/g, '').slice(0, 6))}
                   aria-invalid={errors.code ? 'true' : undefined}
                   aria-describedby={errors.code ? 'v-code-error' : 'v-code-hint'} />
            <p id="v-code-hint" className="hint">You can paste the whole code.</p>
            {errors.code && <p id="v-code-error" className="field-error" role="alert">{errors.code}</p>}
          </div>
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? 'Checking...' : 'Verify code'}
          </button>
          <div className="actions otp-actions">
            <button type="button" className="btn btn-secondary btn-small" onClick={onResend} disabled={busy || resendWait > 0}>
              {resendWait > 0 ? `Resend code in ${resendWait}s` : 'Resend code'}
            </button>
            <button type="button" className="btn btn-link" onClick={changeEmail}>Change email</button>
          </div>
          <p className="hint">Not there? Check spam, or wait a minute: email can take a short while.</p>
        </form>
      )}

      {step === 'password' && (
        <form className="form" onSubmit={onComplete} noValidate>
          <p className="muted small">Email confirmed for {challenge?.maskedEmail}. Account type: {role === 'ORGANISER' ? 'Organiser' : 'Attendee'}.</p>
          <PasswordField id="v-password" label="Password" autoComplete="new-password" value={password}
                         onChange={(e) => setPassword(e.target.value)}
                         hint="8 to 72 characters. Long passphrases are welcome." error={errors.password} />
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? 'Creating account...' : 'Create account'}
          </button>
        </form>
      )}
    </div>
  );
}

export default function SignupPage() {
  const { user } = useAuth();
  const [config, setConfig] = useState(null);

  useEffect(() => {
    api.authConfig().then(setConfig).catch(() => setConfig({ emailVerification: false }));
  }, []);

  if (user) return <Navigate to="/events" replace />;

  return (
    <AuthLayout
      title="Create your account"
      subtitle="Book seats as an attendee, or run events as an organiser."
      alt={<p>Already have an account? <Link to="/login">Log in</Link></p>}
    >
      {config === null && <p className="muted auth-body" role="status">Loading...</p>}
      {config && (config.emailVerification ? <VerifiedSignup /> : <DirectSignup />)}
    </AuthLayout>
  );
}
