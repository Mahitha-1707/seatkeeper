import { NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';
import Wordmark from './Wordmark.jsx';

export default function Header() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const onLogout = async () => {
    await logout();
    navigate('/login');
  };

  return (
    <header className="site-header">
      <div className="container header-row">
        <Wordmark to={user ? '/events' : '/login'} />
        {user ? (
          <nav aria-label="Main">
            <ul className="nav-list">
              <li><NavLink to="/events">Events</NavLink></li>
              <li><NavLink to="/bookings">My bookings</NavLink></li>
              {user.role === 'ORGANISER' && <li><NavLink to="/organiser">Organiser</NavLink></li>}
              <li className="nav-account">
                <span className="muted small">{user.displayName}</span>
                <button type="button" className="btn btn-secondary btn-small" onClick={onLogout}>Log out</button>
              </li>
            </ul>
          </nav>
        ) : (
          <nav aria-label="Account">
            <ul className="nav-list">
              <li><NavLink to="/login">Log in</NavLink></li>
              <li><NavLink to="/signup">Sign up</NavLink></li>
            </ul>
          </nav>
        )}
      </div>
    </header>
  );
}
