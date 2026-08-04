/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** POC backend origin. Defaults to http://localhost:8081 when unset. */
  readonly VITE_API_BASE_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
