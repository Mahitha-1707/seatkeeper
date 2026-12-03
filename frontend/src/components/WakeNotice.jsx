import { useEffect, useState } from 'react';

/** Shown while the first request waits for a sleeping server, instead of an error (see api.wakeServer). */
export default function WakeNotice() {
  const [waking, setWaking] = useState(false);
  useEffect(() => {
    const on = (e) => setWaking(e.detail);
    window.addEventListener('seatkeeper:waking', on);
    return () => window.removeEventListener('seatkeeper:waking', on);
  }, []);
  return (
    <div className="wake-notice-area" role="status">
      {waking && <p className="wake-notice">Connecting to the server. This can take up to a minute; please keep this page open.</p>}
    </div>
  );
}
