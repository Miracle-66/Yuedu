import { TXT_SYNC_KEY_PREFIX } from "../reader/txtProgressSync";

// Skipped when a library's config is exported, restored or merged on switch:
// they are security switches, not reading preferences.
export const BACKUP_SKIP_CONFIG_KEYS = ["allowScriptBooks"];

// Which folder this computer opens as its library is a property of the machine,
// not of the library archive, so it must never be imported from one either.
const DEVICE_LOCAL_KEYS = ["storageLocation", "txtSyncEnabled", "localTxtSync", "isEnableKoReaderSync"];
export function portableConfig(key:string,value:any,local?:any) {
  if (key !== 'readerConfig') return value;
  const decode = (v:any) => {
    const parsed = typeof v === 'string' ? JSON.parse(v || '{}') : v ?? {};
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('Invalid readerConfig');
    return parsed;
  };
  const result:Record<string,unknown>={};
  for (const [k,v] of Object.entries(decode(value))) if (!isDeviceLocalConfigKey(k)) result[k]=v;
  for (const [k,v] of Object.entries(decode(local))) if (isDeviceLocalConfigKey(k)) result[k]=v;
  return typeof value==='string' ? JSON.stringify(result) : result;
}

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
