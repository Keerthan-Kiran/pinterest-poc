import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiException } from '../api/client';
import { pinterestApi, type Board, type Pin } from '../api/pinterest';

/**
 * Already-posted Pins for the connected account.
 *
 * Paging is by opaque cursor, not page number — Pinterest returns a `bookmark` and no total count,
 * so this appends pages ("Load more") rather than offering numbered pages it could not implement.
 */
export default function PinsPage() {
  const [pins, setPins] = useState<Pin[]>([]);
  const [bookmark, setBookmark] = useState<string | null>(null);
  const [boards, setBoards] = useState<Board[]>([]);
  const [boardFilter, setBoardFilter] = useState('');

  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Server message kept, not replaced by a fixed string — see ComposePage for why.
  const [reconnectReason, setReconnectReason] = useState<string | null>(null);
  const [sandbox, setSandbox] = useState(false);
  // Named in the empty state: an empty feed is usually the wrong profile authorized, not an
  // account with nothing on it.
  const [username, setUsername] = useState<string | null>(null);

  const describeError = useCallback((err: unknown, fallback: string): string => {
    if (err instanceof ApiException) {
      if (err.reconnectRequired) setReconnectReason(err.message);
      return err.message;
    }
    return fallback;
  }, []);

  // Boards drive the filter dropdown and let a Pin show its board's name — Pinterest returns only
  // board_id on a Pin, so the name has to be joined client-side.
  useEffect(() => {
    void (async () => {
      try {
        setBoards((await pinterestApi.boards()).items);
      } catch {
        // A failed board fetch degrades the filter and board names, but the Pin list still works.
        setBoards([]);
      }
    })();
    void (async () => {
      try {
        const status = await pinterestApi.status();
        setSandbox(status.sandbox);
        setUsername(status.account?.username ?? null);
      } catch {
        setSandbox(false);
        setUsername(null);
      }
    })();
  }, []);

  const loadFirstPage = useCallback(
    async (boardId: string) => {
      setLoading(true);
      setError(null);
      try {
        const page = await pinterestApi.pins({ boardId: boardId || undefined });
        setPins(page.items);
        setBookmark(page.bookmark);
      } catch (err) {
        setError(describeError(err, 'Could not load Pins'));
        setPins([]);
        setBookmark(null);
      } finally {
        setLoading(false);
      }
    },
    [describeError],
  );

  useEffect(() => {
    void loadFirstPage(boardFilter);
  }, [boardFilter, loadFirstPage]);

  const loadMore = async () => {
    if (!bookmark) return;
    setLoadingMore(true);
    setError(null);
    try {
      const page = await pinterestApi.pins({
        boardId: boardFilter || undefined,
        bookmark,
      });
      setPins((current) => [...current, ...page.items]);
      setBookmark(page.bookmark);
    } catch (err) {
      setError(describeError(err, 'Could not load more Pins'));
    } finally {
      setLoadingMore(false);
    }
  };

  const boardName = (boardId: string | null): string | null => {
    if (!boardId) return null;
    return boards.find((board) => board.id === boardId)?.name ?? null;
  };

  if (reconnectReason) {
    return (
      <div className="card card-error">
        <h2>Pinterest needs reconnecting</h2>
        <p>{reconnectReason}</p>
        <div className="actions">
          <Link to="/connect" className="button">Go to Connect</Link>
        </div>
      </div>
    );
  }

  return (
    <section className="stack">
      <div className="card">
        <div className="row-between">
          <h2>Posted Pins</h2>
          <label className="inline-filter">
            Board
            <select value={boardFilter} onChange={(e) => setBoardFilter(e.target.value)}>
              <option value="">All boards</option>
              {boards.map((board) => (
                <option key={board.id} value={board.id}>
                  {board.name ?? board.id}
                </option>
              ))}
            </select>
          </label>
        </div>

        {sandbox && (
          <div className="banner banner-info">
            <strong>Sandbox.</strong> Only Pins created through this POC appear here — Pins on your
            real Pinterest account are in a separate environment and will not show up.
          </div>
        )}
      </div>

      {error && <div className="banner banner-error">{error}</div>}

      {loading ? (
        <p className="muted">Loading Pins…</p>
      ) : pins.length === 0 && !error ? (
        <div className="card">
          <h2>No Pins yet</h2>
          <p className="muted">
            {boardFilter
              ? 'This board has no Pins.'
              : `Pinterest returned no Pins for ${username ? `@${username}` : 'the connected account'}.`}
          </p>
          {!boardFilter && (
            <p className="muted small">
              If you expected Pins here, the authorized profile may not be the one that owns them —
              a personal and a linked business account are separate on Pinterest.{' '}
              <Link to="/connect">Reconnect</Link> and pick the right profile.
            </p>
          )}
          <div className="actions">
            <Link to="/compose" className="button">Create a Pin</Link>
          </div>
        </div>
      ) : (
        <>
          <div className="pin-grid">
            {pins.map((pin) => (
              <article key={pin.id} className="pin-card">
                {pin.imageUrl ? (
                  <img src={pin.imageUrl} alt={pin.altText ?? ''} loading="lazy" />
                ) : (
                  // Sandbox frequently returns a Pin before any image sizes exist.
                  <div className="pin-card-noimage">No image rendered</div>
                )}
                <div className="pin-card-body">
                  <h3>{pin.title || <span className="muted">Untitled</span>}</h3>
                  {pin.description && <p className="muted small">{pin.description}</p>}
                  <div className="muted small">
                    {boardName(pin.boardId) ?? pin.boardId ?? '—'}
                    {pin.createdAt && ` · ${new Date(pin.createdAt).toLocaleDateString()}`}
                  </div>
                  <div className="pin-card-links small">
                    {pin.pinUrl && (
                      <a href={pin.pinUrl} target="_blank" rel="noreferrer">
                        Open on Pinterest
                      </a>
                    )}
                    {pin.link && (
                      <a href={pin.link} target="_blank" rel="noreferrer">
                        Destination
                      </a>
                    )}
                  </div>
                </div>
              </article>
            ))}
          </div>

          <div className="actions">
            {bookmark ? (
              <button onClick={loadMore} disabled={loadingMore} className="secondary">
                {loadingMore ? 'Loading…' : 'Load more'}
              </button>
            ) : (
              <span className="muted small">
                {pins.length} Pin{pins.length === 1 ? '' : 's'} — end of list
              </span>
            )}
          </div>
        </>
      )}
    </section>
  );
}
