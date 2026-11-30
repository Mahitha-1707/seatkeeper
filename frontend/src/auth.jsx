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
      .catch(() => api.setToken(null))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    const onSignedOut = () => setUser(null);
    window.addEventListener('seatkeeper:signed-out', onSignedOut);
    return () => window.removeEventListener('seatkeeper:signed-out', onSignedOut);
  }, []);

  const login = useCallback(async (email, password) => {
    setUser(await api.login(email, password));
  }, []);

  const signup = useCallback(async (email, password, displayName) => {
    setUser(await api.signup(email, password, displayName));
  }, []);

  /** Final step of verified signup: the server creates the account and returns a fresh session. */
  const completeSignup = useCallback(async (enrollmentToken, password) => {
    setUser(await api.signupComplete(enrollmentToken, password));
  }, []);

  /** Final step of password reset: every other session is signed out and this one is signed in. */
  const completeReset = useCallback(async (resetToken, password) => {
    setUser(await api.resetComplete(resetToken, password));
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
