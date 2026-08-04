import { useEffect } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';

/**
 * Where the backend sends the browser after the OAuth exchange.
 *
 * By this point the work is already done — the backend has swapped the code for tokens and stored
 * them — so this page only reports the outcome. It carries no `code` and makes no API call, which
 * matters: a page that re-posted the code on mount would break under React StrictMode's double
 * render and on any refresh.
 */
export default function CallbackPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();

  const status = params.get('status');
  const message = params.get('message');
  const succeeded = status === 'success';

  useEffect(() => {
    if (!succeeded) return;
    const timer = window.setTimeout(() => navigate('/connect', { replace: true }), 2000);
    return () => window.clearTimeout(timer);
  }, [succeeded, navigate]);

  return (
    <section className="stack">
      <div className={`card ${succeeded ? 'card-success' : 'card-error'}`}>
        <h2>{succeeded ? 'Pinterest connected' : 'Could not connect Pinterest'}</h2>
        {succeeded ? (
          <p className="muted">Taking you back to the connection page…</p>
        ) : (
          <>
            <p>{message ?? 'Pinterest did not complete the authorization.'}</p>
            <p className="muted small">
              The usual causes are a cancelled consent screen, an expired state (the flow was left
              open too long), or a <code>redirect_uri</code> that does not exactly match the one
              registered in the Pinterest app dashboard.
            </p>
          </>
        )}
        <div className="actions">
          <Link to="/connect" className="button">
            Back to Connect
          </Link>
          {succeeded && (
            <Link to="/compose" className="button secondary">
              Create a Pin
            </Link>
          )}
        </div>
      </div>
    </section>
  );
}
