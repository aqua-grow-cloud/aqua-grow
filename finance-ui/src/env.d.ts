/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** The finance service, such as https://finance.example.com; set at build time */
  readonly VITE_FINANCE_URL?: string
  /** The farm's api, read for batch names only; set at build time */
  readonly VITE_FARM_API_URL?: string
  readonly VITE_KEYCLOAK_URL?: string
  /** The farm app, linked to for correcting a harvest; set at build time */
  readonly VITE_FARM_APP_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
