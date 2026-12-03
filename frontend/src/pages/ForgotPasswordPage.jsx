import { useEffect, useRef, useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { msUntil, syncClock } from '../clock.js';
import AuthLayout from '../components/AuthLayout.jsx';
import Notice from '../components/Notice.jsx';
import PasswordField from '../components/PasswordField.jsx';
import { messageFor } from '../errors.js';
import { useTick } from '../hooks.js';
import { SITE } from '../siteConfig.js';
import { homeFor } from '../components/RoleChoice.jsx';

const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

function passwordProblem(password) {
  if (password.length < 8) return 'Use at least 8 characters. A short phrase works well.';
  if (new TextEncoder().encode(password).length > 72) return 'Use 72 characters or fewer.';
  return null;
}

/** Shown while reset by email is switched off on the server. */
function ContactSupport() {
  return (
    <div className="stack auth-body">
      <Notice kind="info">
        <p>Password reset by email is not available right now.</p>
        <p>
          {SITE.supportEmail
            ? <>Email <a href={`mailto:${SITE.supportEmail}`}>{SITE.supportEmail}</a> from the address on your account and we will help you get back in.</>
            : <>Contact the SeatKeeper team through the <Link to="/support">Support page</Link> and we will help you get back in.</>}
        </p>
      </Notice>
    </div>
  );
}

/** Three steps: email, the emailed code, a new password. */
function ResetByEmail() {
  useTick(1000);
  const { completeReset } = useAuth();
  const navigate = useNavigate();
  const heading = useRef(null);
  const [step, setStep] = useState('email');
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

  // The wording never says whether an account exists for the address.
  const sentMessage = (c, again) =>
    `If there is a SeatKeeper account for ${c.maskedEmail}, we sent it ${again ? 'a new' : 'a'} 6-digit code. It expires in 10 minutes.`;

  const onStart = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!EMAIL.test(email.trim())) {
      setErrors({ email: 'Enter the email address you signed up with.' });
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      const c = await api.resetStart(email.trim());
      syncClock(c.serverTime);
      setChallenge(c);
      setCode('');
      setInfo(sentMessage(c, false));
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
      const c = await api.resetResend(challenge.challengeId);
      syncClock(c.serverTime);
      setChallenge(c);
      setCode('');
      setInfo(`${sentMessage(c, true)} Earlier codes no longer work.`);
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
      const v = await api.resetVerify(challenge.challengeId, digits);
      setGrant(v.resetToken);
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
      const u = await completeReset(grant, password);
      navigate(homeFor(u), { replace: true });
    } catch (err) {
      if (['RESET_EXPIRED', 'INVALID_RESET'].includes(err.code)) {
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
        {step === 'email' ? 'Find your account' : step === 'code' ? 'Check your email' : 'Choose a new password'}
      </h2>
      {formError && <Notice kind="error">{formError}</Notice>}
      {info && <Notice kind="info">{info}</Notice>}

      {step === 'email' && (
        <form className="form" onSubmit={onStart} noValidate>
          <div className="field">
            <label htmlFor="r-email">Email</label>
            <input id="r-email" type="email" autoComplete="username" inputMode="email" autoCapitalize="none" spellCheck={false}
                   value={email} onChange={(e) => setEmail(e.target.value)} aria-invalid={errors.email ? 'true' : undefined}
                   aria-describedby={errors.email ? 'r-email-error' : 'r-email-hint'} />
            <p id="r-email-hint" className="hint">We will email a 6-digit code to the address on your account.</p>
            {errors.email && <p id="r-email-error" className="field-error">{errors.email}</p>}
          </div>
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? 'Sending code...' : 'Send code'}
          </button>
        </form>
      )}

      {step === 'code' && (
        <form className="form" onSubmit={onVerify} noValidate>
          <div className="field">
            <label htmlFor="r-code">6-digit code</label>
            <input id="r-code" className="otp-input" type="text" inputMode="numeric" autoComplete="one-time-code"
                   pattern="[0-9]*" maxLength={12} value={code}
                   onChange={(e) => setCode(e.target.value.replace(/[^\d]/g, '').slice(0, 6))}
                   aria-invalid={errors.code ? 'true' : undefined}
                   aria-describedby={errors.code ? 'r-code-error' : 'r-code-hint'} />
            <p id="r-code-hint" className="hint">You can paste the whole code.</p>
            {errors.code && <p id="r-code-error" className="field-error" role="alert">{errors.code}</p>}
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
          <p className="muted small">Code confirmed for {challenge?.maskedEmail}. Saving a new password signs you out on every other device.</p>
          <PasswordField id="r-password" label="New password" autoComplete="new-password" value={password}
                         onChange={(e) => setPassword(e.target.value)}
                         hint="8 to 72 characters. Long passphrases are welcome." error={errors.password} />
          <button type="submit" className="btn btn-primary btn-block" disabled={busy}>
            {busy ? 'Saving...' : 'Save new password'}
          </button>
        </form>
      )}
    </div>
  );
}

export default function ForgotPasswordPage() {
  const { user } = useAuth();
  const [config, setConfig] = useState(null);

  useEffect(() => {
    api.authConfig().then(setConfig).catch(() => setConfig({ passwordReset: false }));
  }, []);

  if (user) return <Navigate to="/events" replace />;

  return (
    <AuthLayout
      title="Reset your password"
      alt={<p><Link to="/login">Back to sign in</Link></p>}
    >
      {config === null && <p className="muted auth-body" role="status">Loading...</p>}
      {config && (config.passwordReset ? <ResetByEmail /> : <ContactSupport />)}
    </AuthLayout>
  );
}
