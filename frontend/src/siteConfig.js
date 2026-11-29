// Facts about the operator that appear on the Privacy, Terms and Support pages.
// Fill these in once; every page reads them from here. A value left as null is shown
// to visitors as "not yet provided" so nothing is invented.

export const SITE = {
  product: 'SeatKeeper',
  by: 'OrbitQo',
  domain: 'seatkeeper.orbitqo.in',
  legalUpdated: '29 November 2026',

  ownerName: null, // legal name of the person or organisation operating the service
  supportEmail: null, // for example support@orbitqo.in (must be a working mailbox)
  jurisdiction: null, // for example "India"; governing law for the Terms
  dataLaw: null, // for example "the Digital Personal Data Protection Act, 2023 (India)"
  retention: null, // for example "12 months after the event date"

  hosting: [
    { name: 'Vercel', role: 'serves the website', region: null },
    { name: 'Render', role: 'runs the booking API', region: null },
    { name: 'Aiven', role: 'hosts the MySQL database', region: null },
  ],
};
