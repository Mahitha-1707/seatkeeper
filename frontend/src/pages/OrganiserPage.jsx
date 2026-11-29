import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { messageFor } from '../errors.js';
import { formatEventDate, placeLabel } from '../format.js';
import { usePageTitle, usePolling } from '../hooks.js';
import Notice from '../components/Notice.jsx';

const EMPTY = { name: '', capacity: '', startsAt: '', venue: '', online: false, description: '' };

function CreateEventForm({ onCreated }) {
  const [form, setForm] = useState(EMPTY);
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [busy, setBusy] = useState(false);
  const set = (key) => (e) => setForm({ ...form, [key]: e.target.type === 'checkbox' ? e.target.checked : e.target.value });

  const validate = () => {
    const next = {};
    if (!form.name.trim()) next.name = 'Enter an event name.';
    if (!/^\d+$/.test(form.capacity.trim()) || Number(form.capacity) < 1 || Number(form.capacity) > 100000) {
      next.capacity = 'Enter a whole number from 1 to 100,000.';
    }
    if (form.startsAt && Number.isNaN(Date.parse(form.startsAt))) next.startsAt = 'Enter a valid date and time.';
    if (!form.online && !form.venue.trim() && form.startsAt) next.venue = 'Add a venue, or tick "Online event".';
    setErrors(next);
    return Object.keys(next).length === 0;
  };

  const onSubmit = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!validate()) return;
    setBusy(true);
    try {
      const created = await api.createEvent({
        name: form.name.trim(),
        capacity: Number(form.capacity),
        // datetime-local is in the organiser's local time; send UTC.
        startsAt: form.startsAt ? new Date(form.startsAt).toISOString() : null,
        venue: form.venue.trim() || null,
        online: form.online,
        description: form.description.trim() || null,
      });
      setForm(EMPTY);
      setErrors({});
      onCreated(created);
    } catch (err) {
      setFormError(messageFor(err));
    } finally {
      setBusy(false);
    }
  };

  const err = (key) => ({
    'aria-invalid': errors[key] ? 'true' : undefined,
    'aria-describedby': [`ev-${key}-hint`, errors[key] ? `ev-${key}-error` : null].filter(Boolean).join(' '),
  });

  return (
    <form className="card form" onSubmit={onSubmit} noValidate aria-labelledby="create-title">
      <h2 id="create-title">Create an event</h2>
      {formError && <Notice kind="error">{formError}</Notice>}
      <div className="field">
        <label htmlFor="ev-name">Event name</label>
        <input id="ev-name" type="text" maxLength={200} value={form.name} onChange={set('name')} required {...err('name')} />
        <p id="ev-name-hint" className="hint">For example: Intro to Spring Boot workshop.</p>
        {errors.name && <p id="ev-name-error" className="field-error">{errors.name}</p>}
      </div>
      <div className="field-row">
        <div className="field">
          <label htmlFor="ev-capacity">Seat capacity</label>
          <input id="ev-capacity" type="number" inputMode="numeric" min="1" max="100000" step="1"
                 value={form.capacity} onChange={set('capacity')} required {...err('capacity')} />
          <p id="ev-capacity-hint" className="hint">Fixed after creation.</p>
          {errors.capacity && <p id="ev-capacity-error" className="field-error">{errors.capacity}</p>}
        </div>
        <div className="field">
          <label htmlFor="ev-startsAt">Starts <span className="optional">(optional)</span></label>
          <input id="ev-startsAt" type="datetime-local" value={form.startsAt} onChange={set('startsAt')} {...err('startsAt')} />
          <p id="ev-startsAt-hint" className="hint">Your local time.</p>
          {errors.startsAt && <p id="ev-startsAt-error" className="field-error">{errors.startsAt}</p>}
        </div>
      </div>
      <div className="field">
        <label htmlFor="ev-venue">Venue <span className="optional">(optional)</span></label>
        <input id="ev-venue" type="text" maxLength={200} value={form.venue} onChange={set('venue')} {...err('venue')} />
        <p id="ev-venue-hint" className="hint">Building, room or address.</p>
        {errors.venue && <p id="ev-venue-error" className="field-error">{errors.venue}</p>}
      </div>
      <label className="checkbox">
        <input type="checkbox" checked={form.online} onChange={set('online')} /> Online event
      </label>
      <div className="field">
        <label htmlFor="ev-description">Description <span className="optional">(optional)</span></label>
        <textarea id="ev-description" maxLength={2000} value={form.description} onChange={set('description')} aria-describedby="ev-description-hint" />
        <p id="ev-description-hint" className="hint">What attendees should know or bring. Up to 2000 characters.</p>
      </div>
      <div className="actions">
        <button type="submit" className="btn btn-primary" disabled={busy}>{busy ? 'Creating event...' : 'Create event'}</button>
      </div>
    </form>
  );
}

export default function OrganiserPage() {
  usePageTitle('Organiser dashboard');
  const { user } = useAuth();
  const [rows, setRows] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [notice, setNotice] = useState(null);

  const refresh = useCallback(async () => {
    if (user?.role !== 'ORGANISER') return;
    try {
      setRows((await api.organiserEvents()).events);
      setLoadError(null);
    } catch (err) {
      setLoadError(messageFor(err));
    }
  }, [user]);

  usePolling(refresh, 15000);

  if (user.role !== 'ORGANISER') {
    return (
      <div className="empty">
        <h1>Organiser access needed</h1>
        <p className="muted">Your account can book seats. Organiser access is approved by the SeatKeeper team.</p>
        <div className="actions"><Link className="btn btn-primary" to="/events">Browse events</Link></div>
      </div>
    );
  }

  return (
    <section aria-labelledby="org-title">
      <div className="page-head">
        <div>
          <h1 id="org-title">Organiser dashboard</h1>
          <p className="muted">Create events and see live seat numbers for the events you run.</p>
        </div>
      </div>

      {notice && <Notice kind={notice.kind} onDismiss={() => setNotice(null)}>{notice.text}</Notice>}

      <div className="section">
        <h2>Your events</h2>
        {loadError && (
          <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
            Could not load your events. {loadError}
          </Notice>
        )}
        {rows === null && !loadError && <div aria-busy="true" aria-label="Loading your events" className="skeleton" />}
        {rows && rows.length === 0 && <p className="muted">You have not created any events yet.</p>}
        {rows && rows.length > 0 && (
          <div className="table-wrap">
            <table className="table table-stack">
              <caption className="visually-hidden">Your events with seat breakdown</caption>
              <thead>
                <tr>
                  <th scope="col">Event</th>
                  <th scope="col">Date and place</th>
                  <th scope="col" className="num">Capacity</th>
                  <th scope="col" className="num">Booked</th>
                  <th scope="col" className="num">On hold</th>
                  <th scope="col" className="num">Available</th>
                </tr>
              </thead>
              <tbody>
                {rows.map(({ event, held, booked }) => (
                  <tr key={event.id}>
                    <td data-label="Event"><Link to={`/events/${event.id}`}>{event.name}</Link></td>
                    <td data-label="Date and place">{formatEventDate(event.startsAt)}<br /><span className="muted small">{placeLabel(event)}</span></td>
                    <td data-label="Capacity" className="num">{event.capacity}</td>
                    <td data-label="Booked" className="num">{booked}</td>
                    <td data-label="On hold" className="num">{held}</td>
                    <td data-label="Available" className="num">{event.available}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="section">
        <CreateEventForm onCreated={(e) => { setNotice({ kind: 'success', text: `Event created: ${e.name}.` }); refresh(); }} />
      </div>
    </section>
  );
}
