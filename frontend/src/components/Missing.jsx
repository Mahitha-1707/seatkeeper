/** Renders a config value, or a visible "not yet provided" marker so nothing is invented. */
export default function Missing({ value, what }) {
  if (value) return value;
  return <strong className="missing">[{what}: not yet provided]</strong>;
}
