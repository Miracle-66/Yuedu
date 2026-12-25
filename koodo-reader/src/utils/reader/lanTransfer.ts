import { isElectron } from "react-device-detect";
import { LibraryRejection, listActiveBooks, vexComfirmAsync } from "../common";

type Translate = (key: string, options?: any) => string;

export interface LanTransferInfo {
  port?: number;
  pairCode?: string;
  urls?: string[];
}

export interface LanTransferResult {
  started: boolean;
  count: number;
  message: string;
}

const canUseIpc = () =>
  isElectron && typeof window !== "undefined" && !!window.electronAPI?.invoke;

const REASON_KEYS: Record<string, string> = {
  trash: "Recycle bin",
  collection: "Collection",
  not_txt: "Not a TXT book",
  no_metadata: "No metadata",
  no_file: "File missing",
  file_missing: "File missing",
  file_unreadable: "File unreadable",
};

const describeRejections = (rejected: LibraryRejection[], t: Translate) => {
  const counts = new Map<string, number>();
  rejected.forEach((item) => {
    const label = t(REASON_KEYS[item.reason] || "Unavailable");
    counts.set(label, (counts.get(label) || 0) + 1);
  });
  return Array.from(counts, ([label, count]) => `${count} ${label}`).join(", ");
};

const describeTransfer = (
  info: LanTransferInfo | null,
  count: number,
  t: Translate
) => {
  const parts = [`${t("LAN transfer started")} · ${count} ${t("Books")}`];
  if (info?.pairCode) parts.push(`${t("Pairing code")}: ${info.pairCode}`);
  const urls = info?.urls || [];
  parts.push(urls.length ? urls.join(" / ") : `${t("Port")}: ${info?.port}`);
  return parts.join(" · ");
};

export const getLanTransferStatus =
  async (): Promise<LanTransferInfo | null> => {
    if (!canUseIpc()) return null;
    try {
      const info = await window.electronAPI.invoke("lan-transfer-status");
      return info as LanTransferInfo;
    } catch (error) {
      return null;
    }
  };

export const stopLanTransfer = async (): Promise<boolean> => {
  if (!canUseIpc()) return false;
  try {
    await window.electronAPI.invoke("lan-transfer-stop");
    return true;
  } catch (error) {
    return false;
  }
};

export const startLanTransferWithBooks = async (
  bookKeys: string[] | null,
  t: Translate
): Promise<LanTransferResult> => {
  if (!canUseIpc()) {
    const message = t("LAN transfer is only available on the desktop app");
    return { started: false, count: 0, message };
  }
  const selection = await listActiveBooks("transfer");
  const selected = (bookKeys || []).map(String);
  const picked = selected.length
    ? selection.candidates.filter((item) =>
        selected.includes(String(item.record?.key))
      )
    : selection.candidates;
  if (!picked.length) {
    const rejected = selected.length
      ? selection.rejected.filter((item) => selected.includes(String(item.key)))
      : selection.rejected;
    const count = selected.length ? selected.length : selection.rejected.length;
    const reasons = describeRejections(rejected, t);
    const message =
      selected.length && reasons
        ? t(
            "None of the selected books can be shared ({{count}} excluded: {{reasons}})",
            { count, reasons }
          )
        : t("No shareable TXT book in the library ({{count}} excluded)", {
            count,
          });
    return { started: false, count: 0, message };
  }
  const confirmed = (await vexComfirmAsync(
    t(
      "Share {{count}} TXT book(s) on this local network? {{excluded}} record(s) were excluded.",
      { count: picked.length, excluded: selection.rejected.length }
    ),
    "Confirm",
    "Cancel"
  )) as boolean;
  if (!confirmed) return { started: false, count: picked.length, message: "" };
  try {
    const info = (await window.electronAPI.invoke("lan-transfer-start", {
      books: picked.map(({ record, path }) => ({
        name: record.name,
        path,
        encoding: record.charset || "utf-8",
      })),
    })) as LanTransferInfo;
    return {
      started: true,
      count: picked.length,
      message: describeTransfer(info, picked.length, t),
    };
  } catch (error) {
    const message = t("LAN transfer failed");
    return { started: false, count: picked.length, message };
  }
};
