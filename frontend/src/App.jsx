import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { useAuth } from './auth.jsx';
import Header from './components/Header.jsx';
import Footer from './components/Footer.jsx';
import LoginPage from './pages/LoginPage.jsx';
import SignupPage from './pages/SignupPage.jsx';
import ForgotPasswordPage from './pages/ForgotPasswordPage.jsx';
import EventsPage from './pages/EventsPage.jsx';
import EventDetailsPage from './pages/EventDetailsPage.jsx';
import MyBookingsPage from './pages/MyBookingsPage.jsx';
import OrganiserPage from './pages/OrganiserPage.jsx';
import CheckTicketsPage from './pages/CheckTicketsPage.jsx';
import PrivacyPage from './pages/PrivacyPage.jsx';
import TermsPage from './pages/TermsPage.jsx';
import SupportPage from './pages/SupportPage.jsx';
import NotFoundPage from './pages/NotFoundPage.jsx';
import { homeFor } from './components/RoleChoice.jsx';

/** Header, main and footer for every signed-in and public content page. */
function AppShell() {
  return (
    <div className="layout">
      <a className="skip-link" href="#main">Skip to content</a>
      <Header />
      <main id="main" className="container" tabIndex={-1}>
        <Outlet />
      </main>
      <Footer />
    </div>
  );
}

/**
 * Signed-in pages. `role` limits a page to one account type (the server enforces the same rule);
 * the other type is sent to its own home page instead of a page whose actions it cannot use.
 */
function RequireAuth({ children, role }) {
  const { user, loading } = useAuth();
  const location = useLocation();
  if (loading) return <p className="muted" role="status">Loading your account...</p>;
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  if (role && user.role !== role) return <Navigate to={homeFor(user)} replace />;
  return children;
}

export default function App() {
  const { user } = useAuth();
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/signup" element={<SignupPage />} />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route element={<AppShell />}>
        <Route path="/" element={<Navigate to={user ? homeFor(user) : '/login'} replace />} />
        <Route path="/events" element={<RequireAuth><EventsPage /></RequireAuth>} />
        <Route path="/events/new" element={<Navigate to="/organiser" replace />} />
        <Route path="/events/:id" element={<RequireAuth><EventDetailsPage /></RequireAuth>} />
        <Route path="/bookings" element={<RequireAuth role="USER"><MyBookingsPage /></RequireAuth>} />
        <Route path="/organiser" element={<RequireAuth role="ORGANISER"><OrganiserPage /></RequireAuth>} />
        <Route path="/organiser/check" element={<RequireAuth role="ORGANISER"><CheckTicketsPage /></RequireAuth>} />
        <Route path="/privacy" element={<PrivacyPage />} />
        <Route path="/terms" element={<TermsPage />} />
        <Route path="/support" element={<SupportPage />} />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  );
}
