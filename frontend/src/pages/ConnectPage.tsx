import { useCallback, useEffect, useState } from 'react';
import { ApiException } from '../api/client';
import { pinterestApi, type ConnectionStatus } from '../api/pinterest';

/**
 * Step 1 of the POC: show whether Pinterest is configured and connected, and start the OAuth flow.
 *
 * The whole page is driven by one `/status` call so there is a single source of truth about what
 * the backend thinks the state is — useful when debugging a flow that spans two hosts.
 */
export default function ConnectPage() {
  const [status, setStatus] = useState<ConnectionStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const refresh = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setStatus(await pinterestApi.status());
    } catch (err) {
      setError(err instanceof ApiException ? err.message : 'Could not load Pinterest status');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const connect = async () => {
    setBusy(true);
    setError(null);
    try {
      const { url } = await pinterestApi.loginUrl();
      // A full navigation, not a popup: Pinterest's consent screen refuses to render in an iframe,
      // and a popup would be blocked unless this handler stays synchronous with the click.
      window.location.href = url;
    } catch (err) {
      setError(err instanceof ApiException ? err.message : 'Could not start the Pinterest connect flow');
      setBusy(false);
    }
  };

  const disconnect = async () => {
    setBusy(true);
    setError(null);
    try {
      await pinterestApi.disconnect();
      await refresh();
    } catch (err) {
      setError(err instanceof ApiException ? err.message : 'Could not disconnect');
    } finally {
      setBusy(false);
    }
  };

  if (loading) {
    return <p className="muted">Loading Pinterest status…</p>;
  }

  return (
    <section className="stack">
      {error && <div className="banner banner-error">{error}</div>}

      {status?.sandbox && (
        <div className="banner banner-info">
          <strong>Sandbox mode.</strong> Pins go to <code>{status.apiBase}</code> and never touch real
          boards. Sandbox permalinks do not resolve — that is expected. Set{' '}
          <code>PINTEREST_API_BASE=https://api.pinterest.com</code> to go live.
        </div>
      )}

      {status && !status.configured && (
        <div className="banner banner-warning">
          <strong>Not configured.</strong> Set <code>PINTEREST_CLIENT_ID</code> and{' '}
          <code>PINTEREST_CLIENT_SECRET</code> on the backend, then restart it.
        </div>
      )}

      <div className="card">
        <h2>Connection</h2>

        {status?.connected && status.account ? (
          <>
            <div className="account">
              {status.account.profileImage && (
                <img src={status.account.profileImage} alt="" className="avatar" />
              )}
              <div>
                <div className="account-name">@{status.account.username ?? status.account.accountId}</div>
                <div className="muted">
                  {status.account.accountType ?? 'Unknown account type'} · connected{' '}
                  {formatDate(status.account.connectedAt)}
                </div>
              </div>
            </div>

            {status.account.reconnectRequired && (
              <div className="banner banner-warning">
                The refresh token has expired. Reconnect to keep posting.
              </div>
            )}

            <dl className="facts">
              <dt>Account ID</dt>
              <dd><code>{status.account.accountId}</code></dd>
              <dt>Granted scopes</dt>
              <dd><code>{status.account.scopes ?? '—'}</code></dd>
              <dt>Access token expires</dt>
              <dd>
                {formatDate(status.account.expiresAt)}
                {status.account.accessTokenExpired && ' — will refresh on the next call'}
              </dd>
            </dl>

            <div className="actions">
              <button onClick={disconnect} disabled={busy} className="secondary">
                Disconnect
              </button>
              <button onClick={connect} disabled={busy || !status.configured}>
                Reconnect
              </button>
            </div>
            <p className="muted small">
              Disconnecting only forgets the local tokens — Pinterest v5 has no revocation endpoint.
              Remove the app from your Pinterest account settings to revoke the grant itself.
            </p>
          </>
        ) : (
          <>
            <p className="muted">No Pinterest account is connected yet.</p>
            <div className="actions">
              <button onClick={connect} disabled={busy || !status?.configured}>
                {busy ? 'Redirecting…' : 'Connect Pinterest'}
              </button>
            </div>
          </>
        )}
      </div>

      {status && (
        <details className="card">
          <summary>Backend configuration</summary>
          <dl className="facts">
            <dt>API base</dt>
            <dd><code>{status.apiBase}</code></dd>
            <dt>Requested scopes</dt>
            <dd><code>{status.scopes}</code></dd>
            <dt>Token store</dt>
            <dd><code>{status.tokenStorePath}</code></dd>
          </dl>
        </details>
      )}
    </section>
  );
}

function formatDate(value: string | null): string {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString();
}
