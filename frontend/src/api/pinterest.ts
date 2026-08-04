/**
 * Every Pinterest endpoint the POC calls, in one place.
 *
 * Paths match the backend's `/api/auth/pinterest/…` and `/api/pinterest/…` mappings, which follow
 * the same convention as BloomSocial's other providers — so on merge these move into
 * `src/api/endpoints/` unchanged.
 */

import { api } from './client';

export interface PinterestAccount {
  accountId: string;
  username: string | null;
  accountType: string | null;
  profileImage: string | null;
  websiteUrl: string | null;
  scopes: string | null;
  connectedAt: string | null;
  expiresAt: string | null;
  /** Routine — the backend refreshes it on the next call. */
  accessTokenExpired: boolean;
  /** Not routine — the refresh token is dead and the user must reconnect. */
  reconnectRequired: boolean;
}

export interface ConnectionStatus {
  /** False until PINTEREST_CLIENT_ID / PINTEREST_CLIENT_SECRET are set on the backend. */
  configured: boolean;
  connected: boolean;
  sandbox: boolean;
  apiBase: string;
  scopes: string;
  tokenStorePath: string;
  account: PinterestAccount | null;
}

export interface AuthUrl {
  url: string;
  state: string;
}

export interface Board {
  id: string;
  name: string | null;
  description: string | null;
  privacy: string | null;
  imageCoverUrl: string | null;
  pinCount: number | null;
}

export interface BoardsPage {
  items: Board[];
  /** Opaque cursor for the next page; null on the last page. */
  bookmark: string | null;
}

export interface BoardSection {
  id: string;
  name: string | null;
}

export interface CreatePinInput {
  boardId: string;
  boardSectionId?: string;
  title?: string;
  description?: string;
  link?: string;
  altText?: string;
  /** A publicly reachable URL Pinterest fetches server-side. */
  imageUrl?: string;
  /** Raw base64 bytes, for when there is no public URL to hand. */
  imageBase64?: string;
  imageContentType?: string;
}

export interface Pin {
  id: string;
  title: string | null;
  description: string | null;
  link: string | null;
  altText: string | null;
  boardId: string | null;
  boardSectionId: string | null;
  imageUrl: string | null;
  /** Built by the backend; does not resolve in sandbox. */
  pinUrl: string | null;
  createdAt: string | null;
}

export interface CreateBoardInput {
  name: string;
  description?: string;
  /**
   * PUBLIC, PROTECTED or SECRET — uppercase, unlike the lowercase `privacy` filter on reads.
   * Note there is no "private": Pinterest's UI-private boards are invisible to API v5.
   */
  privacy?: 'PUBLIC' | 'PROTECTED' | 'SECRET';
}

export interface PinsPage {
  items: Pin[];
  /** Opaque cursor for the next page; null on the last page. */
  bookmark: string | null;
}

export const pinterestApi = {
  status: () => api.get<ConnectionStatus>('/api/auth/pinterest/status'),

  loginUrl: () => api.get<AuthUrl>('/api/auth/pinterest/login-url'),

  disconnect: () => api.delete<{ disconnected: boolean; message: string }>(
    '/api/auth/pinterest/disconnect',
  ),

  boards: (bookmark?: string) =>
    api.get<BoardsPage>(
      `/api/pinterest/boards${bookmark ? `?bookmark=${encodeURIComponent(bookmark)}` : ''}`,
    ),

  /**
   * Creates a board. Exists to bootstrap the sandbox account, which starts with none — and
   * sandbox is the only environment where an app with Trial access may create Pins.
   */
  createBoard: (input: CreateBoardInput) => api.post<Board>('/api/pinterest/boards', input),

  sections: (boardId: string) =>
    api.get<BoardSection[]>(`/api/pinterest/boards/${encodeURIComponent(boardId)}/sections`),

  /**
   * Already-posted Pins. Omit `boardId` for the whole account, pass it to scope to one board.
   * Pass the previous response's `bookmark` to get the next page.
   */
  pins: (options: { boardId?: string; bookmark?: string } = {}) => {
    const query = new URLSearchParams();
    if (options.boardId) query.set('boardId', options.boardId);
    if (options.bookmark) query.set('bookmark', options.bookmark);
    const suffix = query.toString();
    return api.get<PinsPage>(`/api/pinterest/pins${suffix ? `?${suffix}` : ''}`);
  },

  createPin: (input: CreatePinInput) => api.post<Pin>('/api/pinterest/pins', input),

  getPin: (pinId: string) => api.get<Pin>(`/api/pinterest/pins/${encodeURIComponent(pinId)}`),
};
