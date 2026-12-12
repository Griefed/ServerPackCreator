/**
 * Minimal shapes of the ServerPackCreator web-API payloads the frontend actually reads. These are
 * not exhaustive mirrors of the backend DTOs — they cover the fields the components and templates
 * consume, so single-file-component templates type-check under strict mode.
 */

/** A single configuration/generation error attached to a history event, rendered by ErrorsCard. */
export interface ErrorItem {
  id: number
  error: string
}

/** A modpack record as keyed by id in SubmitModPackForm's modpack picker. */
export interface ModPack {
  id: string
  projectID: string
  versionID: string
  dateCreated: string | number
  name: string
  size: number
  status: string
  source: string
  sha256: string
  serverPacks: unknown[]
}

/** A run-configuration record as keyed by id in SubmitModPackForm's run-config picker. */
export interface RunConfiguration {
  id: string
  minecraftVersion: string
  modloader: string
  modloaderVersion: string
  startArgs: string[]
  clientMods: string[]
  whitelistedMods: string[]
}

/**
 * An address's upload allowance, from `GET modpacks/upload/allowance`. Every limit field is null while uploads are not
 * limited; `banned` and `bannedUntil` say whether an earlier threat paused the address, and `blacklisted` whether the
 * server's blacklist bars it for good.
 */
export interface UploadAllowance {
  enabled: boolean
  limit: number | null
  remaining: number | null
  resetsAt: string | null
  retryAfterSeconds: number | null
  banned?: boolean
  bannedUntil?: string | null
  blacklisted?: boolean
}
