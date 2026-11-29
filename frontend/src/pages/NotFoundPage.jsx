import { Link } from 'react-router-dom';
import { usePageTitle } from '../hooks.js';

export default function NotFoundPage() {
  usePageTitle('Page not found');
  return (
    <div className="empty">
      <h1>Page not found</h1>
      <p className="muted">The address may be mistyped, or the page has moved.</p>
      <div className="actions"><Link className="btn btn-primary" to="/events">Go to events</Link></div>
    </div>
  );
}
