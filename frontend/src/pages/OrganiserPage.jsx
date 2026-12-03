import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import { messageFor } from '../errors.js';
import { bookingClosed, bookingRef, formatDateTime, formatEventDate, PHASES, placeLabel, priceLabel, rupees, seats } from '../format.js';
import { serverNow } from '../clock.js';

const startedAlready = (event) => Boolean(event.startsAt) && Date.parse(event.startsAt) <= serverNow();
import { usePageTitle, usePolling } from '../hooks.js';
import Notice from '../components/Notice.jsx';
import StatusBadge from '../components/StatusBadge.jsx';
import Poster, { CATEGORIES, categoryLabel } from '../components/Poster.jsx';

const EMPTY = {
  name: '', capacity: '', price: '', startsAt: '', endsAt: '', venue: '', online: false, description: '', category: '',
  contactEmail: '', contactPhone: '', publish: false,
};

/** ISO instant to the value a datetime-local input expects, in the organiser's local time. */
function toLocalInput(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function formFrom(event) {
  return {
    name: event.name || '',
    capacity: String(event.capacity ?? ''),
    price: String(event.price ?? 0),
    startsAt: toLocalInput(event.startsAt),
    endsAt: toLocalInput(event.endsAt),
    venue: event.venue || '',
    online: Boolean(event.online),
    description: event.description || '',
    category: event.category || '',
    contactEmail: event.contactEmail || '',
    contactPhone: event.contactPhone || '',
    publish: event.status === 'PUBLISHED',
  };
}

/**
 * Create a new event, or edit one (`event` given). Editing changes everything except capacity,
 * which stays fixed so seats already sold can never exceed it; attendees who booked are notified.
 */
function EventForm({ event, onSaved, onCancel }) {
  const editing = Boolean(event);
  const [form, setForm] = useState(() => (editing ? formFrom(event) : EMPTY));
  const [errors, setErrors] = useState({});
  const [formError, setFormError] = useState(null);
  const [busy, setBusy] = useState(false);
  const set = (key) => (e) => setForm({ ...form, [key]: e.target.type === 'checkbox' ? e.target.checked : e.target.value });

  const validate = () => {
    const next = {};
    if (!form.name.trim()) next.name = 'Enter an event name.';
    if (!editing && (!/^\d+$/.test(form.capacity.trim()) || Number(form.capacity) < 1 || Number(form.capacity) > 100000)) {
      next.capacity = 'Enter a whole number from 1 to 100,000.';
    }
    if (!/^\d+$/.test(form.price.trim()) || Number(form.price) > 100000) {
      next.price = 'Enter whole rupees from 0 (free) to 1,00,000.';
    }
    if (form.contactEmail.trim() && !/^[^@\s]+@[^@\s]+\.[^@\s]{2,}$/.test(form.contactEmail.trim())) {
      next.contactEmail = 'Enter a valid email address, or leave it empty.';
    }
    if (form.contactPhone.trim() && !/^\+?[0-9 ()-]{6,30}$/.test(form.contactPhone.trim())) {
      next.contactPhone = 'Use digits, spaces, +, - or brackets (6 to 30 characters), or leave it empty.';
    }
    if (form.startsAt && Number.isNaN(Date.parse(form.startsAt))) next.startsAt = 'Enter a valid date and time.';
    if (form.endsAt) {
      if (Number.isNaN(Date.parse(form.endsAt))) next.endsAt = 'Enter a valid date and time.';
      else if (!form.startsAt) next.endsAt = 'Set a start time first.';
      else if (Date.parse(form.endsAt) <= Date.parse(form.startsAt)) next.endsAt = 'The end must be after the start.';
    }
    if (!form.online && !form.venue.trim() && form.startsAt) next.venue = 'Add a venue, or tick "Online event".';
    setErrors(next);
    return Object.keys(next).length === 0;
  };

  const onSubmit = async (e) => {
    e.preventDefault();
    setFormError(null);
    if (!validate()) return;
    setBusy(true);
    const details = {
      name: form.name.trim(),
      price: Number(form.price),
      // datetime-local is in the organiser's local time; send UTC.
      startsAt: form.startsAt ? new Date(form.startsAt).toISOString() : null,
      endsAt: form.endsAt ? new Date(form.endsAt).toISOString() : null,
      venue: form.venue.trim() || null,
      online: form.online,
      description: form.description.trim() || null,
      category: form.category || null,
      contactEmail: form.contactEmail.trim() || null,
      contactPhone: form.contactPhone.trim() || null,
    };
    try {
      if (editing) {
        const saved = await api.updateEvent(event.id, details);
        setErrors({});
        onSaved(saved.event, saved.notified);
      } else {
        const created = await api.createEvent({ ...details, capacity: Number(form.capacity), publish: form.publish });
        setForm(EMPTY);
        setErrors({});
        onSaved(created, 0);
      }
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
    <div className="create-layout">
    <form className="card form" onSubmit={onSubmit} noValidate aria-labelledby="create-title">
      <h2 id="create-title">{editing ? `Edit: ${event.name}` : 'Create an event'}</h2>
      <p className="muted small">
        {editing
          ? 'Attendees with a confirmed booking are notified about changes to the name, time, place, price, description or contact.'
          : 'Fields marked optional can be left empty. Everything else is required.'}
      </p>
      {formError && <Notice kind="error">{formError}</Notice>}
      <div className="field">
        <label htmlFor="ev-name">Event name</label>
        <input id="ev-name" type="text" maxLength={200} value={form.name} onChange={set('name')} required {...err('name')} />
        <p id="ev-name-hint" className="hint">For example: Intro to Spring Boot workshop.</p>
        {errors.name && <p id="ev-name-error" className="field-error">{errors.name}</p>}
      </div>
      <div className="field-row">
        <div className="field">
          <label htmlFor="ev-capacity">Seat capacity <span className="required">(fixed)</span></label>
          <input id="ev-capacity" type="number" inputMode="numeric" min="1" max="100000" step="1"
                 value={form.capacity} onChange={set('capacity')} required readOnly={editing} {...err('capacity')} />
          <p id="ev-capacity-hint" className="hint">
            {editing ? 'Capacity cannot be changed after creation, so seats already sold always fit.' : 'Fixed after creation. It cannot be edited later.'}
          </p>
          {errors.capacity && <p id="ev-capacity-error" className="field-error">{errors.capacity}</p>}
        </div>
        <div className="field">
          <label htmlFor="ev-price">Price per seat (₹)</label>
          <input id="ev-price" type="number" inputMode="numeric" min="0" max="100000" step="1" placeholder="500"
                 value={form.price} onChange={set('price')} required {...err('price')} />
          <p id="ev-price-hint" className="hint">You collect it at the venue. Enter 0 for a free event.</p>
          {errors.price && <p id="ev-price-error" className="field-error">{errors.price}</p>}
        </div>
        <div className="field">
          <label htmlFor="ev-startsAt">Starts <span className="optional">(optional)</span></label>
          <input id="ev-startsAt" type="datetime-local" value={form.startsAt} onChange={set('startsAt')} {...err('startsAt')} />
          <p id="ev-startsAt-hint" className="hint">Your local time.</p>
          {errors.startsAt && <p id="ev-startsAt-error" className="field-error">{errors.startsAt}</p>}
        </div>
        <div className="field">
          <label htmlFor="ev-endsAt">Ends <span className="optional">(optional)</span></label>
          <input id="ev-endsAt" type="datetime-local" value={form.endsAt} min={form.startsAt || undefined}
                 onChange={set('endsAt')} {...err('endsAt')} />
          <p id="ev-endsAt-hint" className="hint">Printed on each attendee&rsquo;s ticket.</p>
          {errors.endsAt && <p id="ev-endsAt-error" className="field-error">{errors.endsAt}</p>}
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
        <label htmlFor="ev-category">Kind of event <span className="optional">(optional)</span></label>
        <select id="ev-category" value={form.category} onChange={set('category')} aria-describedby="ev-category-hint">
          <option value="">Not specified</option>
          {CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
        </select>
        <p id="ev-category-hint" className="hint">Chooses the poster artwork. Without one, the event gets a general design.</p>
      </div>
      <div className="field">
        <label htmlFor="ev-description">Description <span className="optional">(optional)</span></label>
        <textarea id="ev-description" maxLength={2000} value={form.description} onChange={set('description')} aria-describedby="ev-description-hint" />
        <p id="ev-description-hint" className="hint">What attendees should know or bring. Up to 2000 characters.</p>
      </div>
      <fieldset className="fieldset">
        <legend>Contact for questions <span className="optional">(optional)</span></legend>
        <p className="hint">Shown on the event page and printed on tickets, so attendees can ask you about the event.</p>
        <div className="field-row">
          <div className="field">
            <label htmlFor="ev-contactEmail">Email</label>
            <input id="ev-contactEmail" type="email" maxLength={254} autoComplete="email" value={form.contactEmail}
                   onChange={set('contactEmail')} {...err('contactEmail')} />
            <p id="ev-contactEmail-hint" className="hint">For example: events@yourcollege.edu</p>
            {errors.contactEmail && <p id="ev-contactEmail-error" className="field-error">{errors.contactEmail}</p>}
          </div>
          <div className="field">
            <label htmlFor="ev-contactPhone">Phone</label>
            <input id="ev-contactPhone" type="tel" maxLength={30} autoComplete="tel" value={form.contactPhone}
                   onChange={set('contactPhone')} {...err('contactPhone')} />
            <p id="ev-contactPhone-hint" className="hint">Include the country code, for example +91.</p>
            {errors.contactPhone && <p id="ev-contactPhone-error" className="field-error">{errors.contactPhone}</p>}
          </div>
        </div>
      </fieldset>
      {!editing && (
        <>
          <label className="checkbox">
            <input type="checkbox" checked={form.publish} onChange={set('publish')} /> Publish now
          </label>
          <p className="hint">Unpublished events are drafts: only you can see them until you publish.</p>
        </>
      )}
      <div className="actions">
        <button type="submit" className="btn btn-primary" disabled={busy}>
          {editing
            ? (busy ? 'Saving...' : 'Save changes')
            : (busy ? 'Creating event...' : form.publish ? 'Create and publish' : 'Create draft')}
        </button>
        {editing && <button type="button" className="btn btn-secondary" onClick={onCancel} disabled={busy}>Cancel</button>}
      </div>
    </form>
    <aside className="poster-preview" aria-label="Poster preview">
      <p className="eyebrow">Preview</p>
      <div className="event-card preview-card">
        <div className="event-card-art">
          <Poster event={{ id: editing ? event.id : 'preview', category: form.category || null }} />
          {form.category && <span className="event-card-tag">{categoryLabel(form.category)}</span>}
        </div>
        <div className="event-card-body">
          <p className="event-card-title">{form.name.trim() || 'Your event name'}</p>
          <p className="event-card-meta">
            <span>{form.startsAt ? formatEventDate(new Date(form.startsAt).toISOString()) : 'Date to be announced'}</span>
            <span>{placeLabel({ venue: form.venue.trim(), online: form.online })}</span>
            <span className="event-card-price">{priceLabel({ price: Number(form.price) || 0 })}</span>
          </p>
          <p className="event-card-seats">
            {editing
              ? `${event.available} ${event.available === 1 ? 'seat' : 'seats'} available`
              : /^\d+$/.test(form.capacity.trim()) && Number(form.capacity) > 0
              ? `${form.capacity.trim()} ${Number(form.capacity) === 1 ? 'seat' : 'seats'} available` : 'Seats available'}
          </p>
        </div>
      </div>
      {!form.category && <p className="hint">Events without a kind get one of several general designs, fixed when the event is created.</p>}
    </aside>
    </div>
  );
}

function AttendeesPanel({ event, onClose }) {
  const [q, setQ] = useState('');
  const [applied, setApplied] = useState('');
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [downloading, setDownloading] = useState(false);

  const load = useCallback(async () => {
    try {
      setData(await api.attendees(event.id, applied));
      setError(null);
    } catch (err) {
      setError(messageFor(err));
    }
  }, [event.id, applied]);

  useEffect(() => { load(); }, [load]);

  const download = async () => {
    setDownloading(true);
    try {
      await api.downloadAttendeesCsv(event.id, applied);
    } catch (err) {
      setError(messageFor(err));
    } finally {
      setDownloading(false);
    }
  };

  return (
    <section className="card section stack" aria-labelledby="att-title">
      <div className="page-head">
        <div>
          <h2 id="att-title">Attendees: {event.name}</h2>
          <p className="muted small">Confirmed bookings only.</p>
        </div>
        <button type="button" className="btn btn-secondary btn-small" onClick={onClose}>Close</button>
      </div>
      <form className="filters filters-compact" role="search" aria-label="Search attendees"
            onSubmit={(e) => { e.preventDefault(); setApplied(q.trim()); }}>
        <div className="field filter-search">
          <label htmlFor="att-q">Search by name or email</label>
          <input id="att-q" type="search" maxLength={100} value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
        <div className="actions filter-actions">
          <button type="submit" className="btn btn-primary">Search</button>
          <button type="button" className="btn btn-secondary" onClick={download} disabled={downloading}>
            {downloading ? 'Preparing...' : 'Download CSV'}
          </button>
        </div>
      </form>
      {error && <Notice kind="error">{error}</Notice>}
      {!data && !error && <div aria-busy="true" aria-label="Loading attendees" className="skeleton" />}
      {data && (
        <p className="muted small" role="status">
          {data.attendees.length === 0
            ? (applied ? 'No attendees match this search.' : 'No confirmed bookings yet.')
            : `${data.attendees.length} ${data.attendees.length === 1 ? 'booking' : 'bookings'}, ${seats(data.totalSeats)}.`}
        </p>
      )}
      {data && data.attendees.length > 0 && (
        <div className="table-wrap">
          <table className="table table-stack">
            <caption className="visually-hidden">Attendees for {event.name}</caption>
            <thead>
              <tr>
                <th scope="col">Reference</th>
                <th scope="col">Name</th>
                <th scope="col">Email</th>
                <th scope="col" className="num">Seats</th>
                <th scope="col">Booked</th>
                <th scope="col">Checked in</th>
              </tr>
            </thead>
            <tbody>
              {data.attendees.map((a) => (
                <tr key={a.bookingId}>
                  <td data-label="Reference"><span className="ref">{bookingRef(a.bookingId)}</span></td>
                  <td data-label="Name">{a.name}</td>
                  <td data-label="Email">{a.email}</td>
                  <td data-label="Seats" className="num">{a.seats}</td>
                  <td data-label="Booked">{formatDateTime(a.bookedAt)}</td>
                  <td data-label="Checked in">{a.checkedInAt ? formatDateTime(a.checkedInAt) : <span className="muted">Not yet</span>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

export default function OrganiserPage() {
  usePageTitle('My events');
  const { user } = useAuth();
  const [rows, setRows] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [notice, setNotice] = useState(null);
  const [publishing, setPublishing] = useState(null);
  const [attendeesFor, setAttendeesFor] = useState(null);
  const [editing, setEditing] = useState(null);
  const [toggling, setToggling] = useState(null);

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

  const publish = async (event) => {
    setPublishing(event.id);
    try {
      await api.publishEvent(event.id);
      setNotice({ kind: 'success', text: `Published: ${event.name}. Attendees can now book it.` });
      refresh();
    } catch (err) {
      setNotice({ kind: 'error', text: messageFor(err) });
    } finally {
      setPublishing(null);
    }
  };

  const toggleBooking = async (event, close) => {
    setToggling(event.id);
    try {
      await (close ? api.closeBooking(event.id) : api.openBooking(event.id));
      setNotice({
        kind: 'success',
        text: close
          ? `Booking closed for ${event.name}. Nobody can hold or book new seats; existing bookings stay valid.`
          : `Booking reopened for ${event.name}.${event.startsAt ? ' It still closes automatically when the event starts.' : ''}`,
      });
      refresh();
    } catch (err) {
      setNotice({ kind: 'error', text: messageFor(err) });
    } finally {
      setToggling(null);
    }
  };

  const startEdit = (event) => {
    setAttendeesFor(null);
    setEditing(event);
    setTimeout(() => document.getElementById('create-title')?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 0);
  };

  if (user.role !== 'ORGANISER') {
    return (
      <div className="empty">
        <h1>Organiser access needed</h1>
        <p className="muted">This is an attendee account, which books seats. To run events, sign up again with a different email and choose Organiser.</p>
        <div className="actions"><Link className="btn btn-primary" to="/events">Browse events</Link></div>
      </div>
    );
  }

  return (
    <section aria-labelledby="org-title">
      <div className="page-head">
        <div>
          <h1 id="org-title" className="display">My events</h1>
          <p className="muted">Create events, publish them, and see live seat numbers and attendees for the events you run.</p>
        </div>
      </div>

      {notice && (
        <Notice kind={notice.kind} onDismiss={() => setNotice(null)}
                action={notice.eventId && <Link className="btn btn-primary btn-small" to={`/events/${notice.eventId}`}>Open event</Link>}>
          {notice.text}
        </Notice>
      )}

      <div className="section">
        <h2>Your events</h2>
        {loadError && (
          <Notice kind="error" action={<button type="button" className="btn btn-secondary btn-small" onClick={refresh}>Try again</button>}>
            Could not load your events. {loadError}
          </Notice>
        )}
        {rows === null && !loadError && <div aria-busy="true" aria-label="Loading your events" className="skeleton" />}
        {rows && rows.length === 0 && <p className="muted">You have not created any events yet.</p>}
        {rows && rows.length > 0 && PHASES.map(({ value, label }) => {
          const list = rows.filter(({ event }) => (event.phase || 'UPCOMING') === value);
          return (
            <div key={value} className="phase-group">
              <h3 className="phase-heading">
                {label} <span className="phase-count">{list.length}</span>
              </h3>
              {list.length === 0 ? (
                <p className="muted small">
                  {value === 'UPCOMING' ? 'No upcoming events. Create one below.'
                    : value === 'ONGOING' ? 'Nothing is happening right now.' : 'No events have ended yet.'}
                </p>
              ) : (
              <div className="table-wrap">
                <table className="table table-stack">
                  <caption className="visually-hidden">{label} events with seat breakdown</caption>
                  <thead>
                    <tr>
                      <th scope="col">Event</th>
                      <th scope="col">Status</th>
                      <th scope="col" className="num">Capacity</th>
                      <th scope="col" className="num">Booked</th>
                      <th scope="col" className="num">On hold</th>
                      <th scope="col" className="num">Available</th>
                      <th scope="col"><span className="visually-hidden">Actions</span></th>
                    </tr>
                  </thead>
                  <tbody>
                    {list.map(({ event, held, booked }) => (
                      <tr key={event.id}>
                        <td data-label="Event">
                          <div className="org-event">
                            <div className="history-thumb"><Poster event={event} /></div>
                            <div>
                              <Link to={`/events/${event.id}`}>{event.name}</Link>
                              <br /><span className="muted small">{formatEventDate(event.startsAt)}, {placeLabel(event)}, {event.price > 0 ? rupees(event.price) : 'free'}</span>
                            </div>
                          </div>
                        </td>
                        <td data-label="Status">
                          <StatusBadge status={event.status} />
                          {event.status === 'PUBLISHED' && bookingClosed(event) && <><br /><span className="muted small">Booking closed</span></>}
                        </td>
                        <td data-label="Capacity" className="num">{event.capacity}</td>
                        <td data-label="Booked" className="num">{booked}</td>
                        <td data-label="On hold" className="num">{held}</td>
                        <td data-label="Available" className="num">{event.available}</td>
                        <td data-label="Actions">
                          <div className="actions">
                            {event.status === 'DRAFT' && (
                              <button type="button" className="btn btn-primary btn-small" disabled={publishing === event.id}
                                      onClick={() => publish(event)}>
                                {publishing === event.id ? 'Publishing...' : 'Publish'}
                                <span className="visually-hidden"> {event.name}</span>
                              </button>
                            )}
                            <button type="button" className="btn btn-secondary btn-small" onClick={() => setAttendeesFor(event)}>
                              Attendees<span className="visually-hidden"> for {event.name}</span>
                            </button>
                            <button type="button" className="btn btn-secondary btn-small" onClick={() => startEdit(event)}>
                              Edit<span className="visually-hidden"> {event.name}</span>
                            </button>
                            {event.status === 'PUBLISHED' && !startedAlready(event) && (
                              <button type="button" className="btn btn-secondary btn-small" disabled={toggling === event.id}
                                      onClick={() => toggleBooking(event, !event.bookingClosedAt)}>
                                {toggling === event.id ? 'Saving...' : event.bookingClosedAt ? 'Reopen booking' : 'Close booking'}
                                <span className="visually-hidden"> for {event.name}</span>
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              )}
            </div>
          );
        })}
        <p className="hint section">
          Events move from Upcoming to Ongoing at their start time and to Completed at their end time, on their own.
          Booking closes when an event starts. Capacity is fixed when an event is created.
        </p>
      </div>

      {attendeesFor && <AttendeesPanel key={attendeesFor.id} event={attendeesFor} onClose={() => setAttendeesFor(null)} />}

      <div className="section">
        {editing ? (
          <EventForm key={`edit-${editing.id}`} event={editing} onCancel={() => setEditing(null)} onSaved={(e, notified) => {
            setEditing(null);
            setNotice({
              kind: 'success', eventId: e.id,
              text: `Saved changes to ${e.name}.${notified > 0 ? ` ${notified} ${notified === 1 ? 'attendee was' : 'attendees were'} notified.` : ''}`,
            });
            window.scrollTo({ top: 0, behavior: 'smooth' });
            refresh();
          }} />
        ) : (
          <EventForm key="create" onSaved={(e) => {
            setNotice({ kind: 'success', eventId: e.id, text: e.status === 'PUBLISHED' ? `Event created and published: ${e.name}. It is now listed in Explore events.` : `Draft created: ${e.name}. Publish it when it is ready.` });
            window.scrollTo({ top: 0, behavior: 'smooth' });
            refresh();
          }} />
        )}
      </div>
    </section>
  );
}
