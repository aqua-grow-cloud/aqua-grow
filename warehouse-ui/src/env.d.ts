/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** The warehouse service, such as https://warehouse.example.com; set at build time */
  readonly VITE_WAREHOUSE_URL?: string
  readonly VITE_KEYCLOAK_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
