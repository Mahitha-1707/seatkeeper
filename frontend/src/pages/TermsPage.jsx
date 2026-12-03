import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';
import { usePageTitle } from '../hooks.js';
import Missing from '../components/Missing.jsx';

export default function TermsPage() {
  usePageTitle('Terms');
  const incomplete = !SITE.ownerName || !SITE.jurisdiction;
  return (
    <article className="prose" aria-labelledby="terms-title">
      <h1 id="terms-title">Terms and Conditions</h1>
      <p className="muted">Last updated {SITE.legalUpdated}</p>
      {incomplete && <p className="notice notice-warning">Some operator details on this page have not been provided yet.</p>}

      <h2>The service</h2>
      <p>
        {SITE.product} lets signed-in users reserve seats at events such as workshops. It is operated by{' '}
        <Missing value={SITE.ownerName} what="operator name" />. {SITE.product} does not process
        payments: if an event has a price, you pay the organiser at the venue.
      </p>

      <h2>Accounts</h2>
      <ul>
        <li>Use a working email address and keep your password private.</li>
        <li>You are responsible for holds and bookings made with your account.</li>
        <li>When you sign up you choose an account type, which cannot be changed later. Attendee accounts hold and book seats. Organiser accounts create and publish events and see the attendee list for their own events only; they cannot book seats.</li>
      </ul>

      <h2>Holds and bookings</h2>
      <ul>
        <li>You can hold up to 10 seats at a time (never more than the event capacity), if that many seats are available, and have one active hold per event. A request is granted in full or not at all.</li>
        <li>A hold lasts 2 minutes, measured by our server clock. If you do not confirm in time, the hold expires and the seats are released.</li>
        <li>A booking exists only after you confirm a hold and see a booking reference.</li>
        <li>You can cancel your own holds and bookings. Cancelled seats become available to others and cannot be restored.</li>
        <li>Availability is decided by our server. A count on your screen can be a few seconds old.</li>
        <li>When several people request the last seats at the same moment, the server processes requests for that event one at a time and whichever is processed first gets the seats. A request that does not fit does not block smaller requests that do.</li>
      </ul>

      <h2>Organisers</h2>
      <p>Organisers create events as drafts and publish them when ready. Capacity is fixed once an event is created. Organisers can see the name, email address and seats of people who booked their events, and must use that information only to run the event. They are responsible for the accuracy of their event details and for running their events.</p>

      <h2>Acceptable use</h2>
      <p>Do not hold seats you do not intend to use, use automated tools to grab seats, try to access other users&apos; data, or interfere with the service. We may suspend accounts that do.</p>

      <h2>Liability</h2>
      <p>We aim to keep the service available and seat counts accurate, but the service is provided as is. To the extent the law allows, we are not liable for losses from downtime, expired holds or cancelled events.</p>

      <h2>Governing law and contact</h2>
      <p>
        These terms are governed by the laws of <Missing value={SITE.jurisdiction} what="jurisdiction" />. Questions:
        see the <Link to="/support">Support page</Link>.
      </p>
    </article>
  );
}
