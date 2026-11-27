import { Link, NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';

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
        <Link to={user ? '/events' : '/login'} className="brand">
          <img src="/favicon.svg" alt="" width="24" height="24" />
          Seatkeeper
        </Link>
        {user ? (
          <nav aria-label="Main">
            <ul className="nav-list">
              <li><NavLink to="/events" end>Events</NavLink></li>
              <li><NavLink to="/bookings">My bookings</NavLink></li>
              {user.role === 'ORGANISER' && <li><NavLink to="/events/new">Create event</NavLink></li>}
              <li className="nav-user">
                <span className="muted">{user.displayName}</span>
                <button type="button" className="btn btn-link" onClick={onLogout}>Log out</button>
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
