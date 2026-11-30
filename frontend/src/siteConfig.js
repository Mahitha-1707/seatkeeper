// Facts about the operator that appear on the Privacy, Terms and Support pages.
// Fill these in once; every page reads them from here. A value left as null is shown
// to visitors as "not yet provided" so nothing is invented.

export const SITE = {
  product: 'SeatKeeper',
  by: 'OrbitQo',
  domain: 'seatkeeper.orbitqo.in',
  legalUpdated: '30 November 2026',

  ownerName: 'K. Mahitha Mohan', // an individual; no company
  supportEmail: 'support@orbitqo.in', // must be a working mailbox
  jurisdiction: 'India',
  dataLaw: 'the Digital Personal Data Protection Act, 2023 (India)',
  retention: 'deleted within 30 days after you ask us to delete them at the contact email above',

  hosting: [
    { name: 'Vercel', role: 'serves the website', region: null },
    { name: 'Render', role: 'runs the booking API', region: null },
    { name: 'Aiven', role: 'hosts the MySQL database', region: null },
    { name: 'Resend', role: 'sends sign-up and password reset codes to your email address', region: null },
  ],
};
