import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import * as api from '../api.js';
import { useAuth } from '../auth.jsx';
import Notice from '../components/Notice.jsx';

export default function CreateEventPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState('');
  const [capacity, setCapacity] = useState('');
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  if (user.role !== 'ORGANISER') {
    return (
      <section>
        <h1>Create event</h1>
        <Notice kind="error">Only organiser accounts can create events.</Notice>
        <p><Link to="/events">Back to events</Link></p>
      </section>
    );
  }

  const onSubmit = async (e) => {
    e.preventDefault();
    const trimmed = name.trim();
    const cap = Number(capacity);
    if (!trimmed) {
      setError('Enter an event name.');
      return;
    }
    if (!/^\d+$/.test(capacity.trim()) || !Number.isInteger(cap) || cap < 1) {
      setError('Capacity must be a positive whole number, such as 30.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.createEvent(trimmed, cap);
      navigate('/events');
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <section aria-labelledby="create-title" className="narrow">
      <h1 id="create-title">Create event</h1>
      <p className="muted">Capacity cannot be changed after the event is created.</p>
      <form className="card form" onSubmit={onSubmit} noValidate>
        <div className="field">
          <label htmlFor="event-name">Event name</label>
          <input id="event-name" value={name} maxLength={200} required
                 placeholder="Intro to Spring Boot workshop"
                 onChange={(e) => setName(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="event-capacity">Seat capacity</label>
          <input id="event-capacity" type="number" inputMode="numeric" min="1" step="1" required
                 value={capacity} placeholder="30" onChange={(e) => setCapacity(e.target.value)} />
        </div>
        <Notice kind="error">{error}</Notice>
        <button type="submit" className="btn btn-primary" disabled={busy}>
          {busy ? 'Creating...' : 'Create event'}
        </button>
      </form>
    </section>
  );
}
