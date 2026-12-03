import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { messageFor } from '../errors.js';
import { formatDateTime, formatEventDate, seats } from '../format.js';
import { usePageTitle } from '../hooks.js';

/**
 * Door check for organisers: type the entry code printed on a ticket (or paste the text a phone's
 * camera reads from its QR code). The server answers only for the organiser's own events, so a
 * code from anyone else's event reads exactly like an unknown code.
 */

// The printed code is 12 letters and digits, shown as XXXX-XXXX-XXXX; QR text ends with it.
function looksLikeCode(raw) {
  const tail = raw.trim().split(':').pop() || '';
  return tail.replace(/[^0-9a-z]/gi, '').length === 12;
}

function Verdict({ result }) {
  if (result.kind === 'error') {
    return (
      <div className="check-result check-result-unknown" role="alert">
        <p className="check-verdict">Not recognised</p>
        <p>{result.text}</p>
        <p className="muted small">Code checked: <span className="mono">{result.code}</span></p>
      </div>
    );
  }
  const t = result.ticket;
  const valid = t.status === 'CONFIRMED';
  return (
    <div className={`check-result ${valid ? 'check-result-valid' : 'check-result-void'}`} role="status">
      <p className="check-verdict">{valid ? `Valid: admit ${t.quantity}` : 'Not valid: booking cancelled'}</p>
      <dl className="check-facts">
        <div><dt>Attendee</dt><dd>{t.attendeeName}</dd></div>
        <div><dt>Seats</dt><dd>{seats(t.quantity)}</dd></div>
        <div><dt>Ticket ID</dt><dd>{t.bookingRef}</dd></div>
        <div><dt>Event</dt><dd><Link to={`/events/${t.eventId}`}>{t.eventName}</Link></dd></div>
        <div><dt>Starts</dt><dd>{formatEventDate(t.startsAt)}</dd></div>
      </dl>
      {!valid && <p>The attendee cancelled this booking, so these seats were released. Do not admit on this ticket.</p>}
    </div>
  );
}

export default function CheckTicketsPage() {
  usePageTitle('Check tickets');
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [inputError, setInputError] = useState(null);
  const [result, setResult] = useState(null);
  const [recent, setRecent] = useState([]);
  const inputRef = useRef(null);

  const onSubmit = async (e) => {
    e.preventDefault();
    const raw = code.trim();
    if (!looksLikeCode(raw)) {
      setInputError('Enter the 12-character entry code from the ticket, for example 4865-NNXP-RY6Q.');
      inputRef.current?.focus();
      return;
    }
    setInputError(null);
    setBusy(true);
    let next;
    try {
      const ticket = await api.checkTicket(raw);
      next = { kind: 'ticket', ticket, code: raw, at: new Date().toISOString() };
    } catch (err) {
      next = {
        kind: 'error',
        code: raw,
        at: new Date().toISOString(),
        text: err.code === 'TICKET_NOT_FOUND'
          ? 'No ticket with this code exists for your events. Check the code, or ask the attendee to show the ticket again.'
          : messageFor(err),
      };
    } finally {
      setBusy(false);
    }
    setResult(next);
    setRecent((list) => [next, ...list].slice(0, 10));
    // Ready for the next person in the queue.
    setCode('');
    inputRef.current?.focus();
  };

  return (
    <section aria-labelledby="check-title" className="check-page">
      <header className="page-head">
        <div>
          <h1 id="check-title" className="display">Check tickets</h1>
          <p className="muted">Check the entry code on an attendee&rsquo;s ticket at the door. Only codes for your own events are recognised.</p>
        </div>
        <Link className="btn btn-secondary" to="/organiser">My events</Link>
      </header>

      <div className="check-layout">
        <form className="card check-form" onSubmit={onSubmit} noValidate>
          <div className="field">
            <label htmlFor="check-code">Entry code</label>
            <input id="check-code" ref={inputRef} className="mono check-input" type="text" inputMode="text"
                   autoComplete="off" autoCapitalize="characters" spellCheck={false} autoFocus maxLength={120}
                   placeholder="XXXX-XXXX-XXXX" value={code} onChange={(e) => setCode(e.target.value)}
                   aria-invalid={inputError ? 'true' : undefined}
                   aria-describedby={`check-code-hint${inputError ? ' check-code-error' : ''}`} />
            <p id="check-code-hint" className="hint">
              Printed under the QR code on the ticket. Dashes and capitals are optional. You can also paste the text your
              phone&rsquo;s camera reads from the QR code.
            </p>
            {inputError && <p id="check-code-error" className="field-error">{inputError}</p>}
          </div>
          <button type="submit" className="btn btn-primary btn-block" disabled={busy} aria-busy={busy || undefined}>
            {busy ? 'Checking...' : 'Check ticket'}
          </button>
        </form>

        <div className="check-output" aria-live="polite">
          {result ? <Verdict result={result} /> : (
            <div className="check-result check-result-idle">
              <p className="check-verdict">Ready</p>
              <p className="muted">The result appears here: who the ticket is for, how many people it admits, and whether it is still valid.</p>
            </div>
          )}
        </div>
      </div>

      {recent.length > 1 && (
        <div className="section">
          <h2>Checked on this device</h2>
          <p className="muted small">Kept only until you leave this page.</p>
          <ul className="check-recent">
            {recent.slice(1).map((r) => (
              <li key={`${r.at}-${r.code}`}>
                <span className="mono">{r.kind === 'ticket' ? r.ticket.bookingRef : r.code}</span>
                <span>{r.kind === 'ticket' ? `${r.ticket.attendeeName}, ${seats(r.ticket.quantity)}` : 'Not recognised'}</span>
                <span className={`check-tag ${r.kind !== 'ticket' ? 'is-unknown' : r.ticket.status === 'CONFIRMED' ? 'is-valid' : 'is-void'}`}>
                  {r.kind !== 'ticket' ? 'Unknown' : r.ticket.status === 'CONFIRMED' ? 'Valid' : 'Cancelled'}
                </span>
                <span className="muted small">{formatDateTime(r.at)}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}
