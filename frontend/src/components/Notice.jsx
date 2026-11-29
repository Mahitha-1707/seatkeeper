/** Inline status message. Errors use role="alert" so screen readers announce them. */
export default function Notice({ kind = 'info', children, onDismiss }) {
  if (!children) return null;
  return (
    <div className={`notice notice-${kind}`} role={kind === 'error' ? 'alert' : 'status'}>
      <span>{children}</span>
      {onDismiss && (
        <button type="button" className="btn btn-link notice-dismiss" onClick={onDismiss}>
          Dismiss
        </button>
      )}
    </div>
  );
}
