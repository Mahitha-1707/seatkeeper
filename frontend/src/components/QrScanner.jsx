import { useEffect, useRef, useState } from 'react';

const SCAN_EVERY_MS = 150;
const MAX_FRAME = 640; // plenty for a ticket held at arm's length, and quick to decode on a phone
// After "Scan next ticket" the previous ticket may still be in view; do not read it straight back.
const SAME_CODE_PAUSE_MS = 3000;

function cameraMessage(err) {
  switch (err?.name) {
    case 'NotAllowedError':
      return 'Camera access is blocked. Allow the camera for this site in your browser settings, or type the entry code.';
    case 'NotFoundError':
    case 'OverconstrainedError':
      return 'No camera was found on this device. Type the entry code instead.';
    case 'NotReadableError':
      return 'The camera is being used by another app. Close it and try again, or type the entry code.';
    default:
      return 'The camera could not start. Try again, or type the entry code.';
  }
}

/**
 * Reads ticket QR codes with the device camera. Frames are decoded in the browser and never leave
 * the device. `onScan(text)` gets the QR text of a SeatKeeper ticket; scanning then pauses until
 * the organiser asks for the next one, so the result stays on screen.
 */
export default function QrScanner({ onScan, busy }) {
  const [mode, setMode] = useState('off'); // off, starting, scanning, paused
  const [message, setMessage] = useState(null);
  const videoRef = useRef(null);
  const streamRef = useRef(null);
  const decodeRef = useRef(null);
  const lastRef = useRef({ text: null, until: 0 });
  const sessionRef = useRef(0);
  const onScanRef = useRef(onScan);
  onScanRef.current = onScan;

  const stop = () => {
    sessionRef.current += 1; // a camera still starting up is closed as soon as it opens
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;
  };

  useEffect(() => stop, []);

  const start = async () => {
    setMessage(null);
    if (!navigator.mediaDevices?.getUserMedia) {
      setMessage('This browser cannot use the camera here. Type the entry code instead.');
      return;
    }
    setMode('starting');
    stop();
    const session = sessionRef.current;
    try {
      const [stream, decoder] = await Promise.all([
        navigator.mediaDevices.getUserMedia({ audio: false, video: { facingMode: { ideal: 'environment' } } })
          .then((s) => {
            if (session === sessionRef.current) streamRef.current = s;
            else s.getTracks().forEach((t) => t.stop());
            return s;
          }),
        import('jsqr'),
      ]);
      if (session !== sessionRef.current) return;
      decodeRef.current = decoder.default;
      stream.getVideoTracks()[0]?.addEventListener('ended', () => {
        if (session !== sessionRef.current) return;
        stop();
        setMode('off');
        setMessage('The camera stopped. Start it again to keep scanning.');
      });
      videoRef.current.srcObject = stream;
      await videoRef.current.play();
      if (session === sessionRef.current) setMode('scanning');
    } catch (err) {
      if (session !== sessionRef.current) return;
      stop();
      setMode('off');
      setMessage(cameraMessage(err));
    }
  };

  useEffect(() => {
    if (mode !== 'scanning') return undefined;
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    let timer;
    const tick = () => {
      const video = videoRef.current;
      if (video?.videoWidth && video.readyState >= 2) {
        const scale = Math.min(1, MAX_FRAME / Math.max(video.videoWidth, video.videoHeight));
        canvas.width = Math.round(video.videoWidth * scale);
        canvas.height = Math.round(video.videoHeight * scale);
        ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
        const frame = ctx.getImageData(0, 0, canvas.width, canvas.height);
        const text = decodeRef.current(frame.data, frame.width, frame.height, { inversionAttempts: 'dontInvert' })?.data;
        const last = lastRef.current;
        if (text && !(text === last.text && Date.now() < last.until)) {
          if (text.startsWith('SEATKEEPER:')) {
            lastRef.current = { text, until: 0 };
            setMessage(null);
            setMode('paused');
            onScanRef.current(text);
            return;
          }
          setMessage('That QR code is not a SeatKeeper ticket.');
        }
      }
      timer = setTimeout(tick, SCAN_EVERY_MS);
    };
    tick();
    return () => clearTimeout(timer);
  }, [mode]);

  const next = () => {
    lastRef.current = { ...lastRef.current, until: Date.now() + SAME_CODE_PAUSE_MS };
    setMode('scanning');
    videoRef.current?.play().catch(() => {}); // phones pause a hidden video
  };

  const close = () => {
    stop();
    setMode('off');
    setMessage(null);
  };

  return (
    <div className="card scanner">
      <h2>Scan a ticket</h2>
      <div className="scanner-view" hidden={mode !== 'starting' && mode !== 'scanning'}>
        <video ref={videoRef} muted playsInline aria-label="Camera view" />
      </div>
      {mode === 'off' && (
        <>
          <p className="hint">Point your camera at the QR code on the ticket. It is checked in as soon as it is read.</p>
          <button type="button" className="btn btn-primary btn-block" onClick={start}>Scan with camera</button>
        </>
      )}
      {mode === 'starting' && <p className="hint" role="status">Starting the camera...</p>}
      {mode === 'scanning' && <p className="hint" role="status">Hold the ticket&rsquo;s QR code in view.</p>}
      {mode === 'paused' && (
        <button type="button" className="btn btn-primary btn-block" onClick={next} disabled={busy}>
          {busy ? 'Checking...' : 'Scan next ticket'}
        </button>
      )}
      {mode !== 'off' && <button type="button" className="btn btn-secondary btn-block" onClick={close}>Stop camera</button>}
      {message && <p className="field-error" role="alert">{message}</p>}
    </div>
  );
}
