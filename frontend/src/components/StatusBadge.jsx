// Status is always shown as text; colour is only a supporting cue.
const STYLE = {
  HELD: ['On hold', 'badge-warning'],
  CONFIRMED: ['Booking confirmed', 'badge-success'],
  CANCELLED: ['Cancelled', 'badge-neutral'],
  EXPIRED: ['Hold expired', 'badge-danger'],
  SOLD_OUT: ['Sold out', 'badge-danger'],
  AVAILABLE: ['Seats available', 'badge-success'],
  DRAFT: ['Draft', 'badge-neutral'],
  PUBLISHED: ['Published', 'badge-success'],
  UPCOMING: ['Upcoming', 'badge-success'],
  ONGOING: ['Ongoing', 'badge-warning'],
  COMPLETED: ['Event ended', 'badge-neutral'],
};

export default function StatusBadge({ status, label }) {
  const [text, cls] = STYLE[status] || [status, 'badge-neutral'];
  return <span className={`badge ${cls}`}>{label || text}</span>;
}
