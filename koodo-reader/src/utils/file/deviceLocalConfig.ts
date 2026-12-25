import { TXT_SYNC_KEY_PREFIX } from "../reader/txtProgressSync";

// Skipped when a library's config is exported, restored or merged on switch:
// they are security switches, not reading preferences.
export const BACKUP_SKIP_CONFIG_KEYS = ["allowScriptBooks"];

// Which folder this computer opens as its library is a property of the machine,
// not of the library archive, so it must never be imported from one either.
const DEVICE_LOCAL_KEYS = ["storageLocation"];

/** A config key that describes this computer rather than the library: script
 *  permissions, the library path, and everything about TXT progress sync —
 *  the server address, the device id this machine claims, and the offsets that
 *  are still waiting to be uploaded. Carrying them across a library switch or a
 *  backup restore would silently repoint the progress service, impersonate
 *  another device and replay another library's offsets. */
export const isDeviceLocalConfigKey = (key: string) =>
  BACKUP_SKIP_CONFIG_KEYS.includes(key) ||
  DEVICE_LOCAL_KEYS.includes(key) ||
  key.startsWith(TXT_SYNC_KEY_PREFIX);
