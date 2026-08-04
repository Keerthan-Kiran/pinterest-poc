import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { ApiException } from '../api/client';
import {
  pinterestApi,
  type Board,
  type BoardSection,
  type CreatePinInput,
  type Pin,
} from '../api/pinterest';

type ImageSource = 'url' | 'upload';

/** Mirrors the backend's supported list — anything else is rejected before the round trip. */
const SUPPORTED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/gif'];

/**
 * Step 2 of the POC: pick a board, attach an image, create a Pin.
 *
 * The two image paths exist for different reasons. A URL is what BloomSocial will use once media
 * lives in object storage; an upload is what makes this testable from a laptop with no public URL.
 */
export default function ComposePage() {
  const [boards, setBoards] = useState<Board[]>([]);
  const [sections, setSections] = useState<BoardSection[]>([]);
  const [loadingBoards, setLoadingBoards] = useState(true);
  const [boardsError, setBoardsError] = useState<string | null>(null);
  // The server's own message is kept alongside the flag. Showing a fixed "your token expired"
  // string instead actively misleads: a missing-scope 401 also sets reconnectRequired, and the
  // useful detail ("Missing: ['boards:write']") lives only in the server message.
  const [reconnectReason, setReconnectReason] = useState<string | null>(null);

  const [boardId, setBoardId] = useState('');
  const [boardSectionId, setBoardSectionId] = useState('');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [link, setLink] = useState('');
  const [altText, setAltText] = useState('');

  const [imageSource, setImageSource] = useState<ImageSource>('url');
  const [imageUrl, setImageUrl] = useState('');
  const [imageBase64, setImageBase64] = useState('');
  const [imageContentType, setImageContentType] = useState('');
  const [imagePreview, setImagePreview] = useState('');

  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [createdPin, setCreatedPin] = useState<Pin | null>(null);

  // Only used to name the connected account in the "no boards" message. An empty board list is
  // almost always the wrong profile being authorized rather than a genuinely empty account, and
  // saying which username Pinterest returned is what makes that visible.
  const [username, setUsername] = useState<string | null>(null);

  // Board creation is only surfaced when there are none — it exists to bootstrap an empty sandbox
  // account, not as a general board-management feature.
  const [showCreateBoard, setShowCreateBoard] = useState(false);
  const [newBoardName, setNewBoardName] = useState('');
  const [creatingBoard, setCreatingBoard] = useState(false);

  const handleApiError = useCallback((err: unknown, fallback: string): string => {
    if (err instanceof ApiException) {
      if (err.reconnectRequired) setReconnectReason(err.message);
      return err.message;
    }
    return fallback;
  }, []);

  const loadBoards = useCallback(async () => {
    setLoadingBoards(true);
    setBoardsError(null);
    try {
      const page = await pinterestApi.boards();
      setBoards(page.items);
      // Preselect when there is only one board — saves a click in the common POC case.
      if (page.items.length === 1) setBoardId(page.items[0].id);
    } catch (err) {
      setBoardsError(handleApiError(err, 'Could not load boards'));
    } finally {
      setLoadingBoards(false);
    }
  }, [handleApiError]);

  useEffect(() => {
    void loadBoards();
  }, [loadBoards]);

  useEffect(() => {
    void (async () => {
      try {
        setUsername((await pinterestApi.status()).account?.username ?? null);
      } catch {
        // Cosmetic only — the composer works fine without knowing the username.
        setUsername(null);
      }
    })();
  }, []);

  // Sections belong to a board, so they are refetched whenever the board changes.
  useEffect(() => {
    setBoardSectionId('');
    setSections([]);
    if (!boardId) return;

    let cancelled = false;
    void (async () => {
      try {
        const found = await pinterestApi.sections(boardId);
        if (!cancelled) setSections(found);
      } catch {
        // Sections are optional; a board without them (or a plan that cannot read them) should not
        // block posting.
        if (!cancelled) setSections([]);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [boardId]);

  const createBoard = async () => {
    setCreatingBoard(true);
    setSubmitError(null);
    try {
      const board = await pinterestApi.createBoard({
        name: newBoardName.trim(),
        privacy: 'PUBLIC',
      });
      setBoards((current) => [...current, board]);
      // Select it immediately — the only reason to create a board here is to post to it.
      setBoardId(board.id);
      setShowCreateBoard(false);
      setNewBoardName('');
    } catch (err) {
      setSubmitError(handleApiError(err, 'Could not create the board'));
    } finally {
      setCreatingBoard(false);
    }
  };

  const onFileSelected = (file: File | undefined) => {
    setSubmitError(null);
    if (!file) return;
    if (!SUPPORTED_IMAGE_TYPES.includes(file.type)) {
      setSubmitError(`Pinterest accepts ${SUPPORTED_IMAGE_TYPES.join(', ')} — got ${file.type || 'unknown'}`);
      return;
    }

    const reader = new FileReader();
    reader.onload = () => {
      const dataUri = String(reader.result);
      setImagePreview(dataUri);
      // The backend strips the "data:…;base64," prefix too, but sending only the payload keeps the
      // request smaller and the intent obvious.
      setImageBase64(dataUri.slice(dataUri.indexOf(',') + 1));
      setImageContentType(file.type);
    };
    reader.onerror = () => setSubmitError('Could not read that file');
    reader.readAsDataURL(file);
  };

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setSubmitError(null);
    setCreatedPin(null);

    if (!boardId) {
      setSubmitError('Pick a board first');
      return;
    }
    if (imageSource === 'url' && !imageUrl.trim()) {
      setSubmitError('A Pin needs an image — paste an image URL');
      return;
    }
    if (imageSource === 'upload' && !imageBase64) {
      setSubmitError('A Pin needs an image — choose a file');
      return;
    }

    const input: CreatePinInput = {
      boardId,
      // Only ever send one image source; the backend rejects both being present.
      ...(imageSource === 'url'
        ? { imageUrl: imageUrl.trim() }
        : { imageBase64, imageContentType }),
    };
    if (boardSectionId) input.boardSectionId = boardSectionId;
    if (title.trim()) input.title = title.trim();
    if (description.trim()) input.description = description.trim();
    if (link.trim()) input.link = link.trim();
    if (altText.trim()) input.altText = altText.trim();

    setSubmitting(true);
    try {
      setCreatedPin(await pinterestApi.createPin(input));
    } catch (err) {
      setSubmitError(handleApiError(err, 'Could not create the Pin'));
    } finally {
      setSubmitting(false);
    }
  };

  if (reconnectReason) {
    return (
      <div className="card card-error">
        <h2>Pinterest needs reconnecting</h2>
        <p>{reconnectReason}</p>
        <p className="muted small">
          Reconnecting also re-grants scopes. If the message above names a missing scope, the
          existing grant predates it and only a fresh authorization can add it.
        </p>
        <div className="actions">
          <Link to="/connect" className="button">Go to Connect</Link>
        </div>
      </div>
    );
  }

  if (loadingBoards) {
    return <p className="muted">Loading boards…</p>;
  }

  if (boardsError) {
    return (
      <div className="card card-error">
        <h2>Could not load boards</h2>
        <p>{boardsError}</p>
        <div className="actions">
          <button onClick={() => void loadBoards()}>Retry</button>
          <Link to="/connect" className="button secondary">Check connection</Link>
        </div>
      </div>
    );
  }

  return (
    <section className="stack">
      {createdPin && (
        <div className="card card-success">
          <h2>Pin created</h2>
          <dl className="facts">
            <dt>Pin ID</dt>
            <dd><code>{createdPin.id}</code></dd>
            {createdPin.pinUrl && (
              <>
                <dt>Permalink</dt>
                <dd>
                  <a href={createdPin.pinUrl} target="_blank" rel="noreferrer">
                    {createdPin.pinUrl}
                  </a>
                </dd>
              </>
            )}
          </dl>
          {createdPin.imageUrl && (
            <img src={createdPin.imageUrl} alt={createdPin.altText ?? ''} className="pin-preview" />
          )}
          <p className="muted small">
            In sandbox the permalink will not resolve and the rendered image may be absent — the Pin
            id coming back is the signal that the write succeeded.
          </p>
          <div className="actions">
            <Link to="/pins" className="button secondary">View all Pins</Link>
          </div>
        </div>
      )}

      <form className="card stack" onSubmit={submit}>
        <h2>Create a Pin</h2>

        {submitError && <div className="banner banner-error">{submitError}</div>}

        <label>
          Board <span className="required">*</span>
          <select value={boardId} onChange={(e) => setBoardId(e.target.value)} required>
            <option value="">Select a board…</option>
            {boards.map((board) => (
              <option key={board.id} value={board.id}>
                {board.name ?? board.id}
                {board.pinCount !== null ? ` (${board.pinCount} pins)` : ''}
              </option>
            ))}
          </select>
        </label>
        {boards.length === 0 && (
          <div className="banner banner-warning stack">
            <div>
              <strong>
                Pinterest returned no boards for
                {username ? ` @${username}` : ' the connected account'}.
              </strong>{' '}
              A sandbox account starts empty, so create one here to get going. Two other things that
              produce an empty list: Pinterest's newer <em>private</em> boards are invisible to API
              v5 entirely, and a personal versus linked business profile are separate accounts.
            </div>
            <div className="actions">
              <button type="button" onClick={() => setShowCreateBoard((open) => !open)}>
                {showCreateBoard ? 'Cancel' : 'Create a board'}
              </button>
            </div>

            {showCreateBoard && (
              <div className="stack">
                <label>
                  Board name
                  <input
                    value={newBoardName}
                    onChange={(e) => setNewBoardName(e.target.value)}
                    maxLength={180}
                    placeholder="Bloomsocial Test Board"
                  />
                </label>
                <div className="actions">
                  <button type="button" onClick={createBoard} disabled={creatingBoard || !newBoardName.trim()}>
                    {creatingBoard ? 'Creating…' : 'Create board'}
                  </button>
                  {/* Public on purpose: a private board would not come back from the API, which is
                      exactly the dead end this button exists to get out of. */}
                  <span className="muted small">Created as PUBLIC so the API can see it.</span>
                </div>
              </div>
            )}
          </div>
        )}

        {sections.length > 0 && (
          <label>
            Section
            <select value={boardSectionId} onChange={(e) => setBoardSectionId(e.target.value)}>
              <option value="">No section</option>
              {sections.map((section) => (
                <option key={section.id} value={section.id}>
                  {section.name ?? section.id}
                </option>
              ))}
            </select>
          </label>
        )}

        <fieldset className="stack">
          <legend>Image <span className="required">*</span></legend>
          <div className="radios">
            <label className="inline">
              <input
                type="radio"
                checked={imageSource === 'url'}
                onChange={() => setImageSource('url')}
              />
              Image URL
            </label>
            <label className="inline">
              <input
                type="radio"
                checked={imageSource === 'upload'}
                onChange={() => setImageSource('upload')}
              />
              Upload a file
            </label>
          </div>

          {imageSource === 'url' ? (
            <>
              <input
                type="url"
                value={imageUrl}
                onChange={(e) => setImageUrl(e.target.value)}
                placeholder="https://example.com/image.jpg"
              />
              <p className="muted small">
                Pinterest fetches this URL from its own servers, so it has to be publicly reachable —
                a localhost URL will fail.
              </p>
            </>
          ) : (
            <>
              <input
                type="file"
                accept={SUPPORTED_IMAGE_TYPES.join(',')}
                onChange={(e) => onFileSelected(e.target.files?.[0])}
              />
              {imagePreview && <img src={imagePreview} alt="" className="pin-preview" />}
            </>
          )}
        </fieldset>

        <label>
          Title
          <input
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            maxLength={100}
            placeholder="Up to 100 characters"
          />
        </label>

        <label>
          Description
          <textarea
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            maxLength={800}
            rows={4}
            placeholder="Up to 800 characters"
          />
        </label>

        <label>
          Destination link
          <input
            type="url"
            value={link}
            onChange={(e) => setLink(e.target.value)}
            placeholder="https://bloomsocial.ai"
          />
        </label>

        <label>
          Alt text
          <input
            value={altText}
            onChange={(e) => setAltText(e.target.value)}
            maxLength={500}
            placeholder="Describe the image for screen readers"
          />
        </label>

        <div className="actions">
          <button type="submit" disabled={submitting || !boardId}>
            {submitting ? 'Posting…' : 'Create Pin'}
          </button>
        </div>
      </form>
    </section>
  );
}
