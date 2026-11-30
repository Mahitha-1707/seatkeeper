import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';
import { usePageTitle } from '../hooks.js';
import Missing from '../components/Missing.jsx';

export default function SupportPage() {
  usePageTitle('Support');
  return (
    <article className="prose" aria-labelledby="support-title">
      <h1 id="support-title">Support</h1>

      <h2>Contact</h2>
      <p>
        Email <Missing value={SITE.supportEmail && <a href={`mailto:${SITE.supportEmail}`}>{SITE.supportEmail}</a>} what="support email" />.
        Write from the email address on your account and include your booking reference (for example SK-000042) if your question is about a booking.
      </p>

      <h2>Common questions</h2>
      <h3>My hold disappeared</h3>
      <p>Holds last 2 minutes. If you did not confirm in time, the seats were released. Go back to the event and hold seats again if any are left.</p>
      <h3>I pressed Confirm but the page lost connection</h3>
      <p>Press Try again. The app repeats the same request, so you cannot be booked twice. Check <Link to="/bookings">My bookings</Link> to see the result.</p>
      <h3>How do I cancel?</h3>
      <p>Open <Link to="/bookings">My bookings</Link> and choose Cancel booking. The seats go back on sale.</p>
      <h3>I want to run events</h3>
      <p>Sign up and choose Organiser as the account type. An account keeps the type it was created with, so if you already have an attendee account, sign up again with a different email.</p>
    </article>
  );
}
