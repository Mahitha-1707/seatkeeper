// DRAFT. Items marked [OWNER TO COMPLETE] must be filled in by the site owner before launch.
export default function TermsPage() {
  return (
    <article className="legal narrow" aria-labelledby="terms-title">
      <h1 id="terms-title">Terms and Conditions</h1>
      <p className="muted">Last updated: 27 November 2026</p>
      <p className="notice notice-warning">
        Draft. The operator name, contact email and governing law are not yet filled in.
      </p>

      <h2>The service</h2>
      <p>
        Seatkeeper lets signed-in users reserve seats at events such as workshops. It is operated by
        [OWNER TO COMPLETE: legal name]. Bookings are free; Seatkeeper does not process payments.
      </p>

      <h2>Accounts</h2>
      <ul>
        <li>You must give a working email address and keep your password private.</li>
        <li>You are responsible for holds and bookings made with your account.</li>
        <li>New accounts are regular user accounts. Organiser access is granted only by the operator.</li>
      </ul>

      <h2>How holds and bookings work</h2>
      <ul>
        <li>You can hold from 1 seat up to the event capacity, if that many seats are available.</li>
        <li>A hold lasts 2 minutes from the time shown by our server. If you do not confirm in time, the hold expires and the seats are released to other users.</li>
        <li>A booking exists only after you confirm a hold and see a booking number.</li>
        <li>You can cancel your own active holds and confirmed bookings. Cancelled seats become available to others.</li>
        <li>Seat availability is decided by our server. A seat count shown in your browser may be a few seconds old.</li>
      </ul>

      <h2>Organisers</h2>
      <p>
        Organisers can create events with a name and a fixed seat capacity. Organisers are responsible for the accuracy of
        their event details and for running the event.
      </p>

      <h2>Acceptable use</h2>
      <p>
        Do not use automated tools to hold seats you do not intend to use, attempt to access other users&apos; data, or
        interfere with the service. We may suspend accounts that do.
      </p>

      <h2>Availability and liability</h2>
      <p>
        We aim to keep the service running and seat counts accurate, but the service is provided as is. To the extent the
        law allows, we are not liable for losses from downtime, expired holds or cancelled events.
      </p>

      <h2>Governing law and contact</h2>
      <p>
        These terms are governed by the laws of [OWNER TO COMPLETE: jurisdiction]. Questions: [OWNER TO COMPLETE: contact email].
      </p>
    </article>
  );
}
