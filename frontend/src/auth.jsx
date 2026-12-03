import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import * as api from './api.js';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(Boolean(api.getToken()));

  useEffect(() => {
    if (!api.getToken()) return;
    api.me()
      .then(setUser)
      // Only a refused session signs you out (api.js clears it); a server that did not answer does not.
      .catch(() => {})
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    const onSignedOut = () => setUser(null);
    window.addEventListener('seatkeeper:signed-out', onSignedOut);
    return () => window.removeEventListener('seatkeeper:signed-out', onSignedOut);
  }, []);

  // Each returns the signed-in user so callers can send organisers and attendees to their own home page.
  const login = useCallback(async (email, password) => {
    const u = await api.login(email, password);
    setUser(u);
    return u;
  }, []);

  const signup = useCallback(async (email, password, displayName, role) => {
    const u = await api.signup(email, password, displayName, role);
    setUser(u);
    return u;
  }, []);

  /** Final step of verified signup: the server creates the account and returns a fresh session. */
  const completeSignup = useCallback(async (enrollmentToken, password, role) => {
    const u = await api.signupComplete(enrollmentToken, password, role);
    setUser(u);
    return u;
  }, []);

  /** Final step of password reset: every other session is signed out and this one is signed in. */
  const completeReset = useCallback(async (resetToken, password) => {
    const u = await api.resetComplete(resetToken, password);
    setUser(u);
    return u;
  }, []);

  const logout = useCallback(async () => {
    try {
      await api.logout();
    } finally {
      setUser(null);
    }
  }, []);

  const value = useMemo(() => ({ user, loading, login, signup, completeSignup, completeReset, logout }),
    [user, loading, login, signup, completeSignup, completeReset, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  return useContext(AuthContext);
}
