import { useId } from 'react';

/*
 * Event poster artwork. Pure SVG, drawn in the browser: no image requests, nothing to fail to load.
 *
 * The composition comes from the event's own category when the organiser chose one. Events without
 * a category get one of the general prints, picked from the event id, so the same event always shows
 * the same poster on its card, detail page, held ticket and booking. The interface never shows a
 * guessed category as event data; the general prints are deliberately abstract.
 *
 * The SVG is decorative (aria-hidden): the title, date and seats are always real text beside it.
 */

const C = {
  ink: '#0A1020',
  navy: '#131D32',
  ivory: '#FFF5E4',
  marigold: '#FFC64A',
  coral: '#FF715B',
  cyan: '#39C9DA',
  cobalt: '#446BFF',
};

export const CATEGORIES = [
  { value: 'WORKSHOP', label: 'Workshop' },
  { value: 'CODING', label: 'Coding workshop' },
  { value: 'CONCERT', label: 'Concert' },
  { value: 'TALK', label: 'Talk or meetup' },
  { value: 'FILM', label: 'Film screening' },
];

export function categoryLabel(value) {
  return CATEGORIES.find((c) => c.value === value)?.label || null;
}

/** Stable small integer from an event id (numbers as-is, anything else hashed). */
function seed(id) {
  const n = Number(id);
  if (Number.isFinite(n)) return Math.abs(Math.trunc(n));
  let h = 0;
  for (const ch of String(id ?? '')) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
  return h;
}

// General prints: four colour schemes, each a dominant field plus two supporting colours.
const SCHEMES = [
  [C.cobalt, C.coral, C.marigold],
  [C.coral, C.cyan, C.ink],
  [C.marigold, C.cobalt, C.coral],
  [C.cyan, C.coral, C.navy],
];

/** Which composition and colours an event gets. Exported so lists can vary their rhythm. */
export function posterFor(event) {
  const cat = event?.category;
  if (cat && ['WORKSHOP', 'CODING', 'CONCERT', 'TALK', 'FILM'].includes(cat)) return { kind: cat, scheme: null };
  const s = seed(event?.id);
  return { kind: ['ARCS', 'FOLDS', 'ORBITS'][s % 3], scheme: SCHEMES[Math.floor(s / 3) % SCHEMES.length] };
}

/** The dominant colour, used for the thin accent edge on cards and tickets. */
export function posterAccent(event) {
  const { kind, scheme } = posterFor(event);
  return {
    WORKSHOP: C.cyan, CODING: C.cobalt, CONCERT: C.coral, TALK: C.marigold, FILM: C.coral,
  }[kind] || scheme[0];
}

function Workshop() {
  // Cyan field, a fan of folded paper from the lower left, ivory and cobalt blocks.
  const blades = [];
  const n = 7;
  for (let i = 0; i < n; i += 1) {
    const a0 = (-84 + i * 11) * (Math.PI / 180);
    const a1 = (-84 + (i + 1) * 11) * (Math.PI / 180);
    const r = 250;
    const ox = 30;
    const oy = 215;
    const p0 = `${ox + r * Math.cos(a0)},${oy + r * Math.sin(a0)}`;
    const p1 = `${ox + r * Math.cos(a1)},${oy + r * Math.sin(a1)}`;
    const mid = (a0 + a1) / 2;
    const pm = `${ox + r * 0.98 * Math.cos(mid)},${oy + r * 0.98 * Math.sin(mid)}`;
    blades.push(
      <g key={i}>
        <polygon points={`${ox},${oy} ${p0} ${pm}`} fill={i % 2 ? '#BDEFF4' : C.ivory} />
        <polygon points={`${ox},${oy} ${pm} ${p1}`} fill={i % 2 ? '#7FDCE7' : '#E4F7F8'} />
      </g>,
    );
  }
  return (
    <>
      <rect width="320" height="200" fill={C.cyan} />
      <rect x="214" y="104" width="120" height="110" fill={C.cobalt} />
      <rect x="250" y="20" width="44" height="44" fill={C.ivory} transform="rotate(12 272 42)" />
      <g>{blades}</g>
      <polygon points="214,104 334,104 334,130 240,150" fill={C.ink} opacity="0.16" />
    </>
  );
}

function Coding() {
  // Cobalt field, a precise grid, bracket forms and interlocking modules.
  const grid = [];
  for (let x = 20; x < 320; x += 20) grid.push(<line key={`x${x}`} x1={x} y1="0" x2={x} y2="200" />);
  for (let y = 20; y < 200; y += 20) grid.push(<line key={`y${y}`} x1="0" y1={y} x2="320" y2={y} />);
  return (
    <>
      <rect width="320" height="200" fill={C.cobalt} />
      <g stroke={C.ivory} strokeWidth="1" opacity="0.22">{grid}</g>
      <rect x="180" y="40" width="80" height="80" fill={C.cyan} />
      <rect x="220" y="80" width="80" height="80" fill={C.ink} opacity="0.85" />
      <rect x="220" y="80" width="40" height="40" fill={C.ivory} />
      <polyline points="110,40 50,100 110,160" fill="none" stroke={C.marigold} strokeWidth="24" strokeLinejoin="miter" />
      <line x1="160" y1="30" x2="124" y2="170" stroke={C.coral} strokeWidth="16" />
      <rect x="40" y="170" width="60" height="10" fill={C.ivory} />
      <rect x="110" y="170" width="24" height="10" fill={C.marigold} />
    </>
  );
}

function Concert() {
  // Coral and cobalt: screen-printed speaker cones, boldly cropped, with rhythm lines.
  const rings = (cx, cy, r, color) => {
    const out = [];
    for (let k = 0.92; k > 0.36; k -= 0.075) {
      out.push(<circle key={k} cx={cx} cy={cy} r={r * k} fill="none" stroke={color} strokeWidth={r * 0.018} />);
    }
    return out;
  };
  return (
    <>
      <rect width="320" height="200" fill={C.cobalt} />
      <polygon points="0,150 320,40 320,62 0,172" fill={C.ivory} opacity="0.9" />
      <circle cx="92" cy="58" r="58" fill={C.marigold} />
      {rings(92, 58, 58, C.ink)}
      <circle cx="92" cy="58" r="17" fill={C.ink} />
      <circle cx="226" cy="122" r="112" fill={C.coral} />
      <circle cx="226" cy="122" r="112" fill="none" stroke={C.ink} strokeWidth="6" />
      {rings(226, 122, 112, C.ink)}
      <circle cx="226" cy="122" r="36" fill={C.ink} />
      <circle cx="216" cy="112" r="12" fill={C.coral} opacity="0.7" />
    </>
  );
}

function Talk() {
  // Marigold: an abstract microphone between overlapping speech forms.
  return (
    <>
      <rect width="320" height="200" fill={C.marigold} />
      <circle cx="78" cy="132" r="64" fill={C.coral} />
      <polygon points="38,176 22,206 70,190" fill={C.coral} />
      <circle cx="258" cy="58" r="50" fill={C.cobalt} />
      <polygon points="288,92 312,118 266,104" fill={C.cobalt} />
      <circle cx="232" cy="82" r="36" fill={C.ivory} opacity="0.9" />
      <rect x="136" y="22" width="56" height="96" rx="28" fill={C.ink} />
      <g stroke={C.ivory} strokeWidth="3" opacity="0.8">
        <line x1="146" y1="46" x2="182" y2="46" />
        <line x1="142" y1="58" x2="186" y2="58" />
        <line x1="142" y1="70" x2="186" y2="70" />
        <line x1="146" y1="82" x2="182" y2="82" />
      </g>
      <path d="M120 92 v14 a44 44 0 0 0 88 0 v-14" fill="none" stroke={C.ink} strokeWidth="9" />
      <line x1="164" y1="150" x2="164" y2="184" stroke={C.ink} strokeWidth="9" />
      <rect x="132" y="182" width="64" height="12" fill={C.ink} />
    </>
  );
}

function Film() {
  // Film-screening only: a strip with sprocket holes, a reel and a projector beam.
  const holes = [];
  for (let x = -20; x < 360; x += 26) {
    holes.push(<rect key={`t${x}`} x={x} y="92" width="14" height="10" rx="2" fill={C.ivory} />);
    holes.push(<rect key={`b${x}`} x={x} y="146" width="14" height="10" rx="2" fill={C.ivory} />);
  }
  return (
    <>
      <rect width="320" height="200" fill={C.coral} />
      <polygon points="320,0 320,64 120,200 40,200" fill={C.ivory} opacity="0.28" />
      <g transform="rotate(-14 160 124)">
        <rect x="-40" y="84" width="420" height="80" fill={C.ink} />
        {holes}
        <rect x="-40" y="108" width="420" height="32" fill={C.cobalt} opacity="0.85" />
      </g>
      <circle cx="78" cy="62" r="50" fill={C.ivory} />
      <circle cx="78" cy="62" r="12" fill={C.ink} />
      {[0, 72, 144, 216, 288].map((deg) => {
        const a = (deg * Math.PI) / 180;
        return <circle key={deg} cx={78 + 30 * Math.cos(a)} cy={62 + 30 * Math.sin(a)} r="10" fill={C.coral} />;
      })}
    </>
  );
}

function Arcs({ scheme: [a, b, c] }) {
  return (
    <>
      <rect width="320" height="200" fill={a} />
      <path d="M0 200 A160 160 0 0 1 160 40 V200 Z" fill={b} />
      <path d="M160 200 A100 100 0 0 1 260 100 V200 Z" fill={C.ivory} />
      <path d="M260 200 A60 60 0 0 1 320 140 V200 Z" fill={c} />
      <circle cx="250" cy="48" r="26" fill={c} />
      <path d="M0 0 H90 A90 90 0 0 1 0 90 Z" fill={C.ivory} opacity="0.85" />
    </>
  );
}

function Folds({ scheme: [a, b, c] }) {
  return (
    <>
      <rect width="320" height="200" fill={a} />
      <polygon points="0,200 120,0 200,0 80,200" fill={b} />
      <polygon points="120,0 200,0 160,70" fill={C.ink} opacity="0.2" />
      <polygon points="150,200 270,0 320,0 320,40 220,200" fill={C.ivory} />
      <polygon points="270,0 320,0 296,40" fill={C.ink} opacity="0.15" />
      <polygon points="0,0 70,0 0,110" fill={c} />
      <rect x="250" y="150" width="34" height="34" fill={c} />
    </>
  );
}

function Orbits({ scheme: [a, b, c] }) {
  return (
    <>
      <rect width="320" height="200" fill={a} />
      <circle cx="110" cy="110" r="86" fill={b} />
      <circle cx="210" cy="96" r="70" fill={C.ivory} style={{ mixBlendMode: 'multiply' }} />
      <circle cx="210" cy="96" r="70" fill="none" stroke={C.ink} strokeWidth="3" />
      <circle cx="262" cy="160" r="40" fill={c} />
      <g stroke={C.ink} strokeWidth="3" opacity="0.5">
        <line x1="0" y1="186" x2="160" y2="186" />
        <line x1="0" y1="176" x2="120" y2="176" />
      </g>
    </>
  );
}

const ART = {
  WORKSHOP: Workshop, CODING: Coding, CONCERT: Concert, TALK: Talk, FILM: Film, ARCS: Arcs, FOLDS: Folds, ORBITS: Orbits,
};

/**
 * <Poster event={{ id, category }} /> fills its box (the parent sets the size and aspect ratio);
 * the artwork is cropped, never stretched. `className` is added to the svg.
 */
export default function Poster({ event, className = '' }) {
  const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '');
  const { kind, scheme } = posterFor(event);
  const Art = ART[kind];
  return (
    <svg className={`poster ${className}`} viewBox="0 0 320 200" preserveAspectRatio="xMidYMid slice"
         aria-hidden="true" focusable="false" data-poster={kind.toLowerCase()}>
      <defs>
        {/* Screen-print grain: fine dark speckle over the flat colour. */}
        <filter id={`grain${uid}`} x="0" y="0" width="100%" height="100%">
          <feTurbulence type="fractalNoise" baseFrequency="0.85" numOctaves="2" seed={seed(event?.id) % 97} stitchTiles="stitch" />
          <feColorMatrix values="0 0 0 0 0.04  0 0 0 0 0.06  0 0 0 0 0.13  0 0 0 1.6 -0.75" />
        </filter>
      </defs>
      <Art scheme={scheme} />
      <rect width="320" height="200" filter={`url(#grain${uid})`} opacity="0.35" />
    </svg>
  );
}
