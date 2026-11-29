/**
 * Inline status message. Errors use role="alert" (announced immediately); everything else
 * uses role="status" (announced politely). The kind is also stated in text for screen readers.
 */
const LABEL = { error: 'Error', warning: 'Warning', success: 'Success', info: 'Note' };

export default function Notice({ kind = 'info', children, onDismiss, action }) {
  if (!children) return null;
  return (
    <div className={`notice notice-${kind}`} role={kind === 'error' ? 'alert' : 'status'}>
      <div>
        <span className="visually-hidden">{LABEL[kind]}: </span>
        {children}
        {action && <div className="actions notice-actions">{action}</div>}
      </div>
      {onDismiss && (
        <button type="button" className="btn btn-link" onClick={onDismiss}>
          Dismiss<span className="visually-hidden"> message</span>
        </button>
      )}
    </div>
  );
}
