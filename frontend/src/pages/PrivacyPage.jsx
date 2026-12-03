import { Link } from 'react-router-dom';
import { SITE } from '../siteConfig.js';
import { usePageTitle } from '../hooks.js';
import Missing from '../components/Missing.jsx';

export default function PrivacyPage() {
  usePageTitle('Privacy');
  const incomplete = !SITE.ownerName || !SITE.supportEmail || !SITE.retention || !SITE.dataLaw;
  return (
    <article className="prose" aria-labelledby="privacy-title">
      <h1 id="privacy-title">Privacy Policy</h1>
      <p className="muted">Last updated {SITE.legalUpdated}</p>
      {incomplete && <p className="notice notice-warning">Some operator details on this page have not been provided yet.</p>}

      <h2>Who runs SeatKeeper</h2>
      <p>
        {SITE.product} at {SITE.domain} is operated by <Missing value={SITE.ownerName} what="operator name" />.
        Contact: <Missing value={SITE.supportEmail && <a href={`mailto:${SITE.supportEmail}`}>{SITE.supportEmail}</a>} what="contact email" />.
      </p>

      <h2>What we collect</h2>
      <ul>
        <li><strong>Account details:</strong> your name, email address and account role (attendee or organiser).</li>
        <li><strong>Password:</strong> stored only as a bcrypt hash. We cannot see your password.</li>
        <li><strong>Sign-in token:</strong> a random token kept in your browser&apos;s local storage. Our database stores only a SHA-256 hash of it. It expires after 12 hours or when you log out.</li>
        <li><strong>Email codes:</strong> when you sign up or reset your password we email you a 6-digit code. We store only a keyed hash of it, with the time and the IP address of the request, to limit how many codes can be requested.</li>
        <li><strong>Bookings:</strong> the events you hold or book, seat counts, times, statuses, and the request keys used to confirm bookings safely.</li>
        <li><strong>Events created by organisers:</strong> name, capacity, date, venue and description.</li>
        <li><strong>Technical logs:</strong> our hosting providers record IP addresses and request details for security and troubleshooting.</li>
      </ul>

      <h2>What we do not do</h2>
      <p>We do not take payments online, sell data, show advertising, or use analytics or tracking cookies. SeatKeeper itself sets no cookies.</p>

      <h2>How we use your data</h2>
      <ul>
        <li>To sign you in and keep your account secure.</li>
        <li>To email you sign-up and password reset codes, and a notice when your password changes. We send no marketing email.</li>
        <li>To hold, confirm and cancel seats, and to show you your own bookings.</li>
        <li>To keep seat counts accurate for everyone.</li>
        <li>To let the organiser of an event you book see your name, email address, seat count and booking reference, so they can run the event. Organisers can download this list for their own events only.</li>
      </ul>

      <h2>Where it is stored</h2>
      <ul>
        {SITE.hosting.map((h) => (
          <li key={h.name}>{h.name} {h.role}{h.region ? ` (${h.region})` : ''}.</li>
        ))}
      </ul>

      <h2>How long we keep it</h2>
      <p>Account and booking records are kept while your account exists, and are <Missing value={SITE.retention} what="retention period" />.</p>

      <h2>Your rights</h2>
      <p>
        You can cancel your holds and bookings at any time in My bookings. To access, correct or delete your account data,
        contact us using the details on the <Link to="/support">Support page</Link>. Your rights under{' '}
        <Missing value={SITE.dataLaw} what="applicable data protection law" /> also apply.
      </p>

      <h2>Changes</h2>
      <p>We update the date at the top of this page whenever this policy changes.</p>
    </article>
  );
}
