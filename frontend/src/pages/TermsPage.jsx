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
        <Missing value={SITE.ownerName} what="operator name" />. Booking is free; {SITE.product} does not process payments.
      </p>

      <h2>Accounts</h2>
      <ul>
        <li>Use a working email address and keep your password private.</li>
        <li>You are responsible for holds and bookings made with your account.</li>
        <li>New accounts are attendee accounts. Organiser access is approved by the {SITE.product} team.</li>
      </ul>

      <h2>Holds and bookings</h2>
      <ul>
        <li>You can hold from 1 seat up to the event capacity, if that many seats are available.</li>
        <li>A hold lasts 2 minutes, measured by our server clock. If you do not confirm in time, the hold expires and the seats are released.</li>
        <li>A booking exists only after you confirm a hold and see a booking reference.</li>
        <li>You can cancel your own holds and bookings. Cancelled seats become available to others and cannot be restored.</li>
        <li>Availability is decided by our server. A count on your screen can be a few seconds old.</li>
        <li>When several people request the last seats at the same moment, the server processes requests one at a time per event; whichever request is processed first gets the seats.</li>
      </ul>

      <h2>Organisers</h2>
      <p>Organisers are responsible for the accuracy of their event details and for running their events.</p>

      <h2>Acceptable use</h2>
      <p>Do not hold seats you do not intend to use, use automated tools to grab seats, try to access other users' data, or interfere with the service. We may suspend accounts that do.</p>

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
