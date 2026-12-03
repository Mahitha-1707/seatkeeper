import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import App from './App.jsx';
import { AuthProvider } from './auth.jsx';
import { wakeServer } from './api.js';
import WakeNotice from './components/WakeNotice.jsx';
// Self-hosted fonts (Latin subset only): nothing is fetched from another domain.
import '@fontsource/dm-sans/latin-400.css';
import '@fontsource/dm-sans/latin-500.css';
import '@fontsource/dm-sans/latin-700.css';
import '@fontsource/barlow-condensed/latin-700.css';
import './styles.css';

// Start the server while the page is still being read, so it is ready by the time someone signs in.
wakeServer();

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <AuthProvider>
        <App />
      </AuthProvider>
      <WakeNotice />
    </BrowserRouter>
  </StrictMode>,
);
