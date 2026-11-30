/**
 * Account type, chosen once at signup. The server enforces what each type can do;
 * this only explains the choice. Values match the API: ATTENDEE or ORGANISER.
 */
const OPTIONS = [
  { value: 'ATTENDEE', title: 'Attendee', text: 'Browse events, hold and book seats, manage your bookings.' },
  { value: 'ORGANISER', title: 'Organiser', text: 'Create and publish events, see seat numbers and attendee lists. Cannot book seats.' },
];

export default function RoleChoice({ value, onChange, name = 'role' }) {
  return (
    <fieldset className="role-choice">
      <legend>Account type</legend>
      <div className="role-options">
        {OPTIONS.map((o) => (
          <label key={o.value} className="role-option">
            <input type="radio" name={name} value={o.value} checked={value === o.value}
                   onChange={() => onChange(o.value)} />
            <span>
              <span className="role-title">{o.title}</span>
              <span className="role-text">{o.text}</span>
            </span>
          </label>
        ))}
      </div>
      <p className="hint">You choose this once. To use the other type, sign up again with a different email.</p>
    </fieldset>
  );
}

/** Where each account type lands after signing in. */
export function homeFor(user) {
  return user?.role === 'ORGANISER' ? '/organiser' : '/events';
}
