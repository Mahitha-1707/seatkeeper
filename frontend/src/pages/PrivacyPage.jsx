// DRAFT. Items marked [OWNER TO COMPLETE] must be filled in by the site owner before launch.
export default function PrivacyPage() {
  return (
    <article className="legal narrow" aria-labelledby="privacy-title">
      <h1 id="privacy-title">Privacy Policy</h1>
      <p className="muted">Last updated: 27 November 2026</p>
      <p className="notice notice-warning">
        Draft. The operator name, contact email, hosting provider and governing jurisdiction are not yet filled in.
      </p>

      <h2>Who runs this service</h2>
      <p>
        Seatkeeper is operated by [OWNER TO COMPLETE: legal name of the person or organisation]. Contact:
        [OWNER TO COMPLETE: contact email].
      </p>

      <h2>What we collect</h2>
      <ul>
        <li><strong>Account details:</strong> your email address, the name you enter, and your account role (user or organiser).</li>
        <li><strong>Password:</strong> stored only as a bcrypt hash. We never store or see your password in plain text.</li>
        <li><strong>Sign-in tokens:</strong> when you log in, a random token is issued. Your browser keeps it in local storage; our database keeps only a SHA-256 hash of it. Tokens expire after 12 hours or when you log out.</li>
        <li><strong>Booking records:</strong> the events you hold seats for, seat counts, hold and booking times, statuses, and the request keys used to confirm bookings.</li>
        <li><strong>Events you create</strong> (organisers): the event name, capacity and creation time.</li>
        <li><strong>Server logs:</strong> our hosting provider may record IP addresses and request details for security and troubleshooting.</li>
      </ul>

      <h2>What we do not collect</h2>
      <p>
        We do not take payments, use advertising or analytics trackers, or set tracking cookies. The app itself sets no cookies.
      </p>

      <h2>How we use it</h2>
      <ul>
        <li>To sign you in and keep your account secure.</li>
        <li>To hold, confirm and cancel seats, and to show you your own holds and bookings.</li>
        <li>To keep seat counts accurate for every user.</li>
      </ul>
      <p>Other users cannot see your bookings. Seat totals shown on the events page do not identify anyone.</p>

      <h2>Where it is stored</h2>
      <p>
        Data is stored in a MySQL database run by [OWNER TO COMPLETE: hosting provider and region].
      </p>

      <h2>How long we keep it</h2>
      <p>
        Account and booking records are kept while your account exists. [OWNER TO COMPLETE: retention period after the
        event or after account closure.]
      </p>

      <h2>Your choices</h2>
      <p>
        You can cancel your own holds and bookings at any time in My bookings. To access, correct or delete your account
        data, email [OWNER TO COMPLETE: contact email]. Depending on where you live, you may have further rights under
        local data protection law ([OWNER TO COMPLETE: applicable law, for example the Digital Personal Data Protection
        Act 2023 (India) or GDPR]).
      </p>

      <h2>Changes</h2>
      <p>We will update the date at the top of this page when this policy changes.</p>
    </article>
  );
}
