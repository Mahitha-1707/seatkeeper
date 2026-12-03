import { useEffect, useRef, useState } from 'react';
import { NavLink, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth.jsx';
import NotificationBell from './NotificationBell.jsx';
import Wordmark from './Wordmark.jsx';
import { homeFor } from './RoleChoice.jsx';

function initials(name) {
  const parts = String(name || '').trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return '?';
  return (parts[0][0] + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase();
}

/** Account button with a small menu: who is signed in, the account type, and Log out. */
function AccountMenu({ user, onLogout }) {
  const [open, setOpen] = useState(false);
  const ref = useRef(null);
  const location = useLocation();

  useEffect(() => setOpen(false), [location.pathname]);
  useEffect(() => {
    if (!open) return undefined;
    const onDown = (e) => { if (ref.current && !ref.current.contains(e.target)) setOpen(false); };
    const onKey = (e) => {
      if (e.key === 'Escape') {
        setOpen(false);
        ref.current?.querySelector('button')?.focus();
      }
    };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  const type = user.role === 'ORGANISER' ? 'Organiser' : 'Attendee';
  return (
    <div className="account" ref={ref}>
      <button type="button" className="account-button" aria-expanded={open} aria-controls="account-menu"
              onClick={() => setOpen((v) => !v)}>
        <span className="avatar" aria-hidden="true">{initials(user.displayName)}</span>
        <span className="account-name">{user.displayName}</span>
        <span className="visually-hidden">, {type} account. Account menu</span>
      </button>
      {open && (
        <div id="account-menu" className="account-menu">
          <p className="account-who">
            <strong>{user.displayName}</strong>
            <span className="muted small">{user.email}</span>
            <span className="account-type">{type} account</span>
          </p>
          <button type="button" className="btn btn-secondary btn-block" onClick={onLogout}>Log out</button>
        </div>
      )}
    </div>
  );
}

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
        <Wordmark to={user ? homeFor(user) : '/login'} />
        {user ? (
          <>
            <nav aria-label="Main" className="main-nav">
              <ul className="nav-list">
                <li><NavLink to="/events">Events</NavLink></li>
                {user.role === 'ORGANISER'
                  ? <><li><NavLink to="/organiser" end>My events</NavLink></li><li><NavLink to="/organiser/check">Check tickets</NavLink></li></>
                  : <li><NavLink to="/bookings">My bookings</NavLink></li>}
              </ul>
            </nav>
            <div className="header-tools">
              {user.role !== 'ORGANISER' && <NotificationBell />}
              <AccountMenu user={user} onLogout={onLogout} />
            </div>
          </>
        ) : (
          <nav aria-label="Account" className="main-nav">
            <ul className="nav-list">
              <li><NavLink to="/login">Sign in</NavLink></li>
              <li><NavLink to="/signup">Create an account</NavLink></li>
            </ul>
          </nav>
        )}
      </div>
    </header>
  );
}
