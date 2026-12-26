import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router-dom";
import { useEffect, useRef, useState } from "react";
import { Trans } from "react-i18next";
import {
  clearAllData,
  confirmBrowserExtensionAsync,
  generateSyncRecord,
  getStorageLocation,
  getWebsiteLang,
  getWebsiteUrl,
  listActiveBooks,
  checkActiveTxtBooks,
  reloadManager,
  applyTxtSyncPolicy,
  isTxtSyncEnabled,
  vexComfirmAsync,
  vexOpenAsync,
  vexPromptAsync,
} from "../../../utils/common";

import toast from "react-hot-toast";
import { isElectron } from "react-device-detect";
import { LocalFileManager } from "../../../utils/file/localFile";
import {
  ConfigService,
  KOReaderUtil,
} from "../../../assets/lib/kookit-extra-browser.min";
import { changeLibrary, changePath } from "../../../utils/file/common";
import { isDeviceLocalConfigKey, portableConfig } from "../../../utils/file/deviceLocalConfig";
import SwitchRow from "../../../components/readerSettings/switchRow";
import { getSnapshots } from "../../../utils/file/backup";
import { restoreFromSnapshot } from "../../../utils/file/restore";
import {
  exportBooks,
  exportDictionaryHistory,
  exportHighlights,
  exportNotes,
} from "../../../utils/file/export";
import { importNotesData } from "../../../utils/file/import";
import {
  getLanTransferStatus,
  startLanTransferWithBooks,
  stopLanTransfer,
} from "../../../utils/reader/lanTransfer";
import DatabaseService from "../../../utils/storage/databaseService";
import {
  dataSettingList,
  noteSyncSettingList,
  wordSyncSettingList,
} from "../../../constants/settingList";
import TokenService from "../../../utils/storage/tokenService";
import { useAppStore } from "../../../store/useAppStore";
import BookUtil from "../../../utils/file/bookUtil";
import { formatTxtCheck } from "../../../utils/reader/txtProgressSync";
import {
  adoptLocalTxtSyncService,
  configureTxtSync,
  getTxtSyncConfig,
  getTxtSyncProfileSource,
  invalidateTxtTasks,
  isLocalTxtSyncServiceAdoptable,
  releaseLocalTxtSyncService,
  pauseTxtSyncQueue,
  seedTxtSyncWithCurrentService,
  setTxtSyncProfileSource,
} from "../../../utils/reader/txtProgressSyncClient";
import {
  cleanTxtContent,
  getTxtCleanRules,
  resetTxtCleanRules,
  saveTxtCleanRules,
} from "../../../utils/reader/txtCleanRules";
import { migrateTxtLocation } from "../../../utils/reader/txtCleanApply";
import { clearTxtSourceCache } from "../../../utils/reader/txtSource";

export interface SettingInfoState {
  storageLocation: string;
  snapshotList: { file: string; time: number }[];
  ttsCacheSize: string;
  tempCacheSize: string;
  allDataSize: string;
  exportNotesFormat: string;
  exportHighlightsFormat: string;
  exportWordsFormat: string;
  isEnableDiscordRPC: boolean;
  isEnableKoReaderSync: boolean;
  isEnableNotionSync: boolean;
  isEnableYuqueSync: boolean;
  isEnableReadwiseSync: boolean;
  isEnableMarkdownSync: boolean;
  isEnableEudicSync: boolean;
  isEnableAnkiSync: boolean;

  isEnableSiYuanSync: boolean;
  showCleanRules?: boolean;
  cleanRulesText?: string;
  cleanStatus?: string;
  txtSyncServiceInfo?: any;
  [key: string]: any;
}

declare var window: any;
type Section = 'progress'|'host'|'transfer'|'library'|'backup'|'cleanup'|'legacy'|'cache';
const DataSetting = ({section = 'library'}:{section?:Section}) => {
  const handleFetchBooks = useAppStore((s) => s.handleFetchBooks);
  const books = useAppStore((s) => s.manager.books) || [];
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [state, setStateObj] = useState<SettingInfoState>(() => ({
    storageLocation: getStorageLocation() || "",
    snapshotList: [],
    ttsCacheSize: "",
    tempCacheSize: "",
    allDataSize: "",
    exportNotesFormat: "",
    exportHighlightsFormat: "",
    exportWordsFormat: "",
    isEnableDiscordRPC:
      ConfigService.getReaderConfig("isEnableDiscordRPC") === "yes",
    isEnableKoReaderSync:
      ConfigService.getReaderConfig("isEnableKoReaderSync") === "yes",
    isEnableNotionSync:
      ConfigService.getReaderConfig("isEnableNotionSync") === "yes",
    isEnableYuqueSync:
      ConfigService.getReaderConfig("isEnableYuqueSync") === "yes",
    isEnableReadwiseSync:
      ConfigService.getReaderConfig("isEnableReadwiseSync") === "yes",
    isEnableMarkdownSync:
      ConfigService.getReaderConfig("isEnableMarkdownSync") === "yes",
    isEnableEudicSync:
      ConfigService.getReaderConfig("isEnableEudicSync") === "yes",
    isEnableAnkiSync:
      ConfigService.getReaderConfig("isEnableAnkiSync") === "yes",
    isEnableSiYuanSync:
      ConfigService.getReaderConfig("isEnableSiYuanSync") === "yes",
    isTxtSyncEnabled: isTxtSyncEnabled(),
  }));
  const stateRef = useRef<SettingInfoState>(state);
  const setState = (
    patch:
      | Partial<SettingInfoState>
      | ((prev: SettingInfoState) => Partial<SettingInfoState>)
  ) => {
    const prev = stateRef.current;
    const partial =
      typeof patch === "function"
        ? (patch as (prev: SettingInfoState) => Partial<SettingInfoState>)(prev)
        : patch;
    const next = { ...prev, ...partial };
    stateRef.current = next;
    setStateObj(next);
  };

  useEffect(() => {
    const init = async () => {
      if (!isElectron && section === 'library') {
        const status = await LocalFileManager.getPermissionStatus();
        setState({
          storageLocation: status.directoryName || "",
          snapshotList: [],
        });
      }
      if (isElectron) {
        if (section === 'backup') setState({snapshotList:getSnapshots()});
        if (section === 'transfer') getLanTransferStatus()
          .then((info) => {
            if (info) {
              setState({ lanTransferInfo: info });
            }
          })
          .catch(() => undefined);
        // Status is read-only here: opening the page must never re-point the
        // progress client at another service.
        if (section === 'host') window.electronAPI
          .invoke("txt-sync-service-status")
          .then((info: any) => {
            if (info) {
              setState({ txtSyncServiceInfo: info });
            }
          })
          .catch(() => undefined);
      }
    };
    init();
  }, []);
  const getCacheSizeLabel = (bytes: number): string => {
    if (!bytes || bytes <= 0) {
      return "0 MB";
    }
    const megaBytes = bytes / 1024 / 1024;
    if (megaBytes >= 1024) {
      return (megaBytes / 1024).toFixed(2) + " GB";
    }
    return megaBytes.toFixed(1) + " MB";
  };
  const loadCacheSizes = async () => {
    if (!isElectron || !window.electronAPI) {
      return;
    }
    try {
      const ttsSize = await window.electronAPI.invoke("get-cache-size", {
        type: "tts",
      });
      const tempSize = await window.electronAPI.invoke("get-cache-size", {
        type: "temp",
      });
      const allSize = await window.electronAPI.invoke("get-cache-size", {
        type: "all",
        storagePath: getStorageLocation(),
      });
      setState({
        ttsCacheSize: getCacheSizeLabel(ttsSize),
        tempCacheSize: getCacheSizeLabel(tempSize),
        allDataSize: getCacheSizeLabel(allSize),
      });
    } catch (error) {
      console.error("Error loading cache sizes:", error);
    }
  };
  const handleClearTTSCache = async () => {
    try {
      await window.electronAPI.invoke("clear-tts", {});
      toast.success(t("Clear successful"));
    } catch (error) {
      toast.error(t("Clear failed"));
    }
    loadCacheSizes();
  };
  const handleClearTempCache = async () => {
    try {
      await window.electronAPI.invoke("clear-temp-cache", {});
      toast.success(t("Clear successful"));
    } catch (error) {
      toast.error(t("Clear failed"));
    }
    loadCacheSizes();
  };
  const handleClearAllData = async () => {
    let message = t("Please type 'CLEAR' to confirm");
    if (isElectron) {
      let targets: any = null;
      try {
        targets = await window.electronAPI.invoke("clear-data-targets", {
          storagePath: getStorageLocation(),
        });
      } catch (error) {
        console.error("Failed to read clear data targets:", error);
      }
      if (targets) {
        message =
          t("The following folders will be permanently deleted") +
          ":\n" +
          `${t("Library")}: ${targets.storagePath}\n` +
          `${t("TTS cache")}: ${targets.ttsPath}\n` +
          `${t("App preferences")}: ${targets.configPath}\n` +
          t(
            "Books imported as links are only removed from the library; their original files stay on disk."
          ) +
          "\n" +
          t("Please type 'CLEAR' to confirm");
      }
    }
    const answer = await vexPromptAsync(message, "", "");
    window.vex.closeAll();
    if (answer !== "CLEAR") {
      if (answer) {
        toast.error(t("Please type 'CLEAR' to confirm"));
      }
      return;
    }
    try {
      await clearAllData();
    } catch (error) {
      console.error("Failed to clear application data", error);
      toast.error(t("Clear failed"));
      return;
    }
    toast.success(t("Clear successful"));
    setTimeout(() => {
      reloadManager();
    }, 300);
  };
  const handleSetting = (stateName: string) => {
    const currentValue = stateRef.current[stateName];
    setState({ [stateName]: !currentValue } as any);
    ConfigService.setReaderConfig(stateName, currentValue ? "no" : "yes");
    toast.success(t("Change successful"));
  };

  const handleKOReaderSyncSetting = async () => {
    const currentlyEnabled = stateRef.current.isEnableKoReaderSync;
    if (currentlyEnabled) {
      setState({ isEnableKoReaderSync: false });
      ConfigService.setReaderConfig("isEnableKoReaderSync", "no");
      toast.success(t("Change successful"));
      return;
    }

    if (!isElectron) {
      if (!(await confirmBrowserExtensionAsync())) {
        return;
      }
    }

    if (isTxtSyncEnabled()) {
      toast.error(
        t("TXT progress sync is the only progress source for TXT books"),
        { id: "ko-reader-sync", duration: 6000 }
      );
      return;
    }

    const savedConfig =
      ConfigService.getObjectConfig(
        "koReaderSyncConfig",
        "thirdpartyToken",
        {}
      ) || {};
    const labels = {
      serverUrl: t("Server address"),
      username: t("Username"),
      password: t("Password"),
    };
    const result = await vexOpenAsync(
      {
        serverUrl: {
          value: savedConfig.serverUrl || "",
          placeholder: "https://sync.koreader.rocks",
          type: "text",
        },
        username: {
          value: savedConfig.username || "",
          placeholder: t("Enter username"),
          type: "text",
        },
        password: {
          value: "",
          placeholder:
            savedConfig.passwordHash && savedConfig.username
              ? t("Leave blank to keep the current password")
              : t("Enter password"),
          type: "password",
        },
      },
      "",
      labels,
      getWebsiteUrl() + getWebsiteLang() + "/add-thirdparty"
    );

    if (!result) {
      return;
    }

    if (!result.serverUrl || !result.username) {
      toast.error(t("Please fill in all fields"));
      return;
    }
    if (!result.password && !savedConfig.passwordHash) {
      toast.error(t("Please fill in all fields"));
      return;
    }

    try {
      toast.loading(t("Validating server info..."), {
        id: "ko-reader-sync",
      });
      const koReaderUtil = new KOReaderUtil(
        ConfigService,
        TokenService,
        DatabaseService
      );
      const verifiedConfig =
        await koReaderUtil.verifyAndBuildKOReaderSyncConfig({
          serverUrl: result.serverUrl,
          username: result.username,
          password: result.password,
          passwordHash:
            !result.password && savedConfig.username === result.username
              ? savedConfig.passwordHash
              : "",
        });
      ConfigService.setObjectConfig(
        "koReaderSyncConfig",
        verifiedConfig,
        "thirdpartyToken"
      );
      setState({ isEnableKoReaderSync: true });
      ConfigService.setReaderConfig("isEnableKoReaderSync", "yes");
      toast.success(t("Validation successful"), {
        id: "ko-reader-sync",
      });
    } catch (error) {
      toast.error(
        error instanceof Error ? error.message : t("Validation failed"),
        {
          id: "ko-reader-sync",
        }
      );
    }
  };

  const handleTxtSyncSetting = async () => {
    const saved = getTxtSyncConfig();
    const result = await vexOpenAsync(
      {
        baseUrl: {
          value: saved?.baseUrl || "",
          placeholder: "https://your-progress-service.example",
          type: "text",
        },
        token: {
          value: "",
          placeholder: saved?.token
            ? t("Leave blank to keep the current token")
            : t("Enter token"),
          type: "password",
        },
        deviceId: {
          value: saved?.deviceId || "windows",
          placeholder: "windows",
          type: "text",
        },
      },
      "",
      {
        baseUrl: t("Server address"),
        token: t("Access token"),
        deviceId: t("Device ID"),
      },
      ""
    );
    if (!result) {
      return;
    }
    const baseUrl = String(result.baseUrl || "").trim();
    const token = String(result.token || "").trim() || (baseUrl === saved?.baseUrl ? saved.token : '');
    if (!baseUrl || !token) {
      toast.error(t("Please fill in all fields"));
      return;
    }
    configureTxtSync({
      baseUrl,
      token,
      deviceId: String(result.deviceId || "").trim() || "windows",
    });
    setTxtSyncProfileSource("manual");
    setState({txtSyncStatus:''});
    toast.success(t("Change successful"));
  };

  const handleStartLanTransfer = async () => {
    const selectedKeys: string[] =
      useAppStore.getState().manager.isSelectBook
        ? useAppStore.getState().manager.selectedBooks || []
        : [];
    toast.loading(t("Starting LAN transfer") + "...", { id: "lan-transfer" });
    const result = await startLanTransferWithBooks(selectedKeys, t);
    if (result.started) {
      const info = await getLanTransferStatus();
      setState({ lanTransferInfo: info });
      toast.success(result.message, { id: "lan-transfer", duration: 6000 });
      return;
    }
    if (result.message) {
      toast.error(result.message, { id: "lan-transfer", duration: 6000 });
      return;
    }
    toast.dismiss("lan-transfer");
  };

  const handleStopLanTransfer = async () => {
    if (await stopLanTransfer()) {
      setState({ lanTransferInfo: null });
      toast.success(t("LAN transfer stopped"));
    } else {
      toast.error(t("LAN transfer failed"));
    }
  };

  const handleToggleTxtSyncMaster = async () => {
    const nextEnabled = !stateRef.current.isTxtSyncEnabled;
    if (
      nextEnabled &&
      ConfigService.getReaderConfig("isEnableKoReaderSync") === "yes"
    ) {
      const confirmed = await vexComfirmAsync(
        t("Turn off KOReader sync so TXT progress is only written by one service?"),
        "Confirm",
        "Cancel"
      );
      if (!confirmed) {
        return;
      }
      ConfigService.setReaderConfig("isEnableKoReaderSync", "no");
      setState({ isEnableKoReaderSync: false });
    }
    invalidateTxtTasks();
    ConfigService.setReaderConfig("txtSyncEnabled", nextEnabled ? "yes" : "no");
    applyTxtSyncPolicy();
    setState({ isTxtSyncEnabled: nextEnabled });
    if (!nextEnabled) {
      setState({ txtSyncStatus: t("TXT progress sync is turned off") });
      toast.success(t("TXT progress sync is turned off"));
      return;
    }
    if (!getTxtSyncConfig()) {
      toast.success(t("Change successful"));
      setState({ txtSyncStatus: t("No TXT progress service configured") });
      return;
    }
    toast.success(t("Change successful"));
  };

  const runTxtSyncCheck = async (uploadPending: boolean) => {
    if (!isTxtSyncEnabled()) {
      toast.error(t("TXT progress sync is turned off"));
      return;
    }
    applyTxtSyncPolicy();
    const report = await checkActiveTxtBooks(uploadPending).catch(error=>{
      toast.error(String(error));return null;
    });
    if (!report) return;
    if (report.requiresConfig) {
      setState({ txtSyncStatus: t("No TXT progress service configured") });
      toast.error(t("No TXT progress service configured"));
      return;
    }
    const summary = formatTxtCheck(report);
    setState({ txtSyncStatus: summary });
    if (report.conflicts || report.failed) {
      toast.error(summary);
    } else {
      toast.success(summary);
    }
  };

  const handleToggleLocalTxtSyncService = async () => {
    if (!isElectron) {
      return;
    }
    if (stateRef.current.txtSyncServiceInfo) {
      try {
        await window.electronAPI.invoke("txt-sync-service-stop");
      } catch (error) {
        console.error("Failed to stop TXT sync service:", error);
        toast.error('停止失败，请检查本机服务');
        return;
      }
      // Stopping the local server gives back the profile that was in use
      // before, instead of leaving the client pointed at a dead address.
      releaseLocalTxtSyncService();
      ConfigService.setReaderConfig("localTxtSync", "no");
      setState({ txtSyncServiceInfo: null });
      toast.success(t("TXT sync service stopped"));
      return;
    }
    try {
      const info = await window.electronAPI.invoke("txt-sync-service-start");
      ConfigService.setReaderConfig("localTxtSync", "yes");
      setState({ txtSyncServiceInfo: info });
      if (adoptLocalTxtSyncService(info)) {
        toast.success(t("TXT sync service started"));
        void seedTxtSyncWithCurrentService();
      } else {
        toast(
          t(
            "Service is running. Your own progress service stays selected; use Take over to switch."
          )
        );
      }
    } catch (error) {
      toast.error(error instanceof Error ? error.message : String(error));
    }
  };

  const handleUseLocalTxtSyncService = async () => {
    const info = stateRef.current.txtSyncServiceInfo;
    if (!info) {
      return;
    }
    if (adoptLocalTxtSyncService(info, true)) {
      setState({ txtSyncStatus: t("Using the local service") });
      toast.success(t("Change successful"));
      void seedTxtSyncWithCurrentService();
    }
  };

  const handleToggleCleanRules = () => {
    const opening = !stateRef.current.showCleanRules;
    if (opening) {
      setState({
        showCleanRules: true,
        cleanRulesText: JSON.stringify(getTxtCleanRules(), null, 2),
      });
    } else {
      setState({ showCleanRules: false });
    }
  };

  const handleSaveCleanRules = () => {
    try {
      const parsed = JSON.parse(stateRef.current.cleanRulesText || "[]");
      if (!Array.isArray(parsed)) {
        throw new Error("Invalid rules");
      }
      saveTxtCleanRules(parsed);
      setState({ cleanRulesText: JSON.stringify(parsed, null, 2) });
      toast.success(t("Change successful"));
    } catch (error) {
      console.error("Invalid TXT cleanup rules:", error);
      toast.error(t("Invalid rule JSON"));
    }
  };

  const handleResetCleanRules = () => {
    const rules = resetTxtCleanRules();
    setState({ cleanRulesText: JSON.stringify(rules, null, 2) });
    toast.success(t("Change successful"));
  };

  const handleCleanLibraryTxt = async () => {
    if (!isElectron) {
      return;
    }
    const selection = await listActiveBooks("clean");
    if (!selection.candidates.length) {
      toast.error(t("No TXT books available"));
      return;
    }
    const confirmed = await vexComfirmAsync(
      t(
        "Cleaning rewrites {{count}} TXT book(s) in the library and keeps a .bak backup of each original. {{excluded}} record(s) excluded. Continue?",
        { count: selection.candidates.length, excluded: selection.rejected.length }
      ),
      "Confirm",
      "Cancel"
    );
    if (!confirmed) {
      return;
    }
    const rules = getTxtCleanRules();
    const fs = window.electronAPI.fs;
    const pathApi = window.electronAPI.path;
    const libraryDir = pathApi.join(getStorageLocation() || "", "book");
    let cleaned = 0;
    let skipped = 0;
    let failed = 0;
    setState({ cleanStatus: t("Cleaning library TXT...") });
    for (const { record, path } of selection.candidates) {
      const key = String(record.key);
      try {
        // The reader always loads the library copy, so that is the file to fix.
        const target = pathApi.join(
          libraryDir,
          key + "." + String(record.format || "txt").toLowerCase()
        );
        const source = fs.existsSync(target) ? target : path;
        const raw = fs.readFileSync(source);
        const bytes = raw instanceof Uint8Array ? raw : new Uint8Array(raw);
        const declared = String(record.charset || "utf-8");
        let text = "";
        let decoded = false;
        for (const charset of [declared, "utf-8", "gb18030"]) {
          try {
            text = new TextDecoder(charset, { fatal: true }).decode(bytes);
            decoded = true;
            break;
          } catch {
            // Try the next candidate encoding.
          }
        }
        if (!decoded) {
          throw new Error("Undecodable text encoding");
        }
        const result = cleanTxtContent(text, rules);
        if (!result.changed) {
          skipped++;
          continue;
        }
        const outBytes = new TextEncoder().encode(result.text);
        // Keep the original once; a second run must not overwrite the backup.
        const backup = target + ".bak";
        if (!fs.existsSync(backup)) {
          fs.copyFileSync(source, backup);
        }
        const temp = target + ".cleaning";
        fs.writeFileSync(temp, outBytes);
        fs.renameSync(temp, target);
        // BookUtil.isBookExist deletes files whose size differs from the record,
        // so the row must be updated in the same step as the file.
        await DatabaseService.saveRecord(
          {
            ...record,
            size: outBytes.length,
            charset: "UTF-8",
            md5: window.electronAPI.crypto.md5(outBytes),
          },
          "books"
        );
        // Drop derived caches that were built from the old bytes.
        try {
          const cache = pathApi.join(libraryDir, "cache-" + key + ".zip");
          if (fs.existsSync(cache)) {
            fs.unlinkSync(cache);
          }
        } catch (error) {
          console.error("TXT cleanup cache removal failed:", error);
        }
        clearTxtSourceCache(key);
        try {
          const previous = ConfigService.getObjectConfig(
            key,
            "recordLocation",
            {}
          );
          const migrated = await migrateTxtLocation(text, result.text, previous);
          if (migrated) {
            ConfigService.setObjectConfig(
              key,
              migrated.location,
              "recordLocation"
            );
          }
        } catch (error) {
          console.error("TXT cleanup position migration failed:", error);
        }
        cleaned++;
      } catch (error) {
        console.error("TXT cleanup failed:", error);
        failed++;
      }
    }
    const summary = t(
      "Cleaned {{cleaned}} book(s), skipped {{skipped}}, failed {{failed}}",
      { cleaned, skipped, failed }
    );
    setState({ cleanStatus: summary });
    if (cleaned > 0) {
      await handleFetchBooks();
    }
    if (failed > 0) {
      toast.error(summary);
    } else {
      toast.success(summary);
    }
  };

  const handleDataSetting = async (item: any) => {
    if (item.propName === "isEnableKoReaderSync") {
      await handleKOReaderSyncSetting();
      return;
    }
    handleSetting(item.propName);
  };

  const handleNoteSyncSetting = async (item: any) => {
    const currentlyEnabled = stateRef.current[item.propName];

    if (!currentlyEnabled && item.requiresAuth) {
      if (!isElectron) {
        if (!(await confirmBrowserExtensionAsync())) {
          return;
        }
      }

      // Special case: Markdown sync uses a folder picker in Electron
      if (item.propName === "isEnableMarkdownSync" && isElectron) {
        const ipcRenderer = window.electronAPI;
        const folder = await ipcRenderer.invoke("select-path");
        if (!folder) return;
        ConfigService.setObjectConfig(
          item.authConfigKey,
          { folder: folder },
          "thirdpartyToken"
        );
        setState({ [item.propName]: true } as any);
        ConfigService.setReaderConfig(item.propName, "yes");
        toast.success(t("Change successful"));
        return;
      }

      // Enabling: prompt for auth credentials
      const existingConfig = ConfigService.getObjectConfig(
        item.authConfigKey,
        "thirdpartyToken",
        {}
      );
      let savedValues: Record<string, any> = {};
      if (existingConfig && Object.keys(existingConfig).length > 0) {
        savedValues = existingConfig;
      }
      // Build defaultValues record: key -> saved value or placeholder
      const defaultValues: Record<string, any> = {};
      const labelsMap: Record<string, string> = {};
      for (const field of item.authFields as Array<{
        key: string;
        label: string;
        placeholder: string;
      }>) {
        defaultValues[field.key] =
          savedValues[field.key] ?? "[" + t(field.placeholder) + "]";
        labelsMap[field.key] = t(field.label);
      }

      const result = await vexOpenAsync(
        defaultValues,
        "",
        labelsMap,
        getWebsiteUrl() + getWebsiteLang() + "/add-thirdparty"
      );

      if (!result) {
        // User cancelled
        return;
      }

      // Validate that all fields are filled
      const allFilled = Object.values(result).every(
        (v) => v && String(v).trim().length > 0
      );
      if (!allFilled) {
        toast.error(t("Please fill in all fields"));
        return;
      }

      // Save auth config
      ConfigService.setObjectConfig(
        item.authConfigKey,
        result,
        "thirdpartyToken"
      );

      // Enable the setting
      setState({ [item.propName]: true } as any);
      ConfigService.setReaderConfig(item.propName, "yes");
      toast.success(t("Change successful"));
    } else {
      // Disabling: just toggle off
      setState({ [item.propName]: false } as any);
      ConfigService.setReaderConfig(item.propName, "no");
      toast.success(t("Change successful"));
    }
  };

  const renderNoteSyncOptions = () => {
    return noteSyncSettingList.map((item) => {
      return (
        <div
          style={item.isElectron ? (isElectron ? {} : { display: "none" }) : {}}
          key={item.propName}
        >
          <SwitchRow
            variant="setting"
            title={<Trans>{item.title}</Trans>}
            isEnabled={stateRef.current[item.propName]}
            onClick={() => {
              handleNoteSyncSetting(item);
            }}
          />
          <p className="setting-option-subtitle">
            <Trans>{item.desc}</Trans>
          </p>
          {item.propName === "isEnableMarkdownSync" &&
            stateRef.current[item.propName] &&
            isElectron &&
            (() => {
              let folder = "";

              const config = ConfigService.getObjectConfig(
                item.authConfigKey,
                "thirdpartyToken",
                {}
              );
              if (config && Object.keys(config).length > 0) {
                const parsed = config;
                folder = parsed["folder"] || "";
              }

              return folder ? (
                <div className="setting-dialog-location-title">{folder}</div>
              ) : null;
            })()}
        </div>
      );
    });
  };

  const renderWordSyncOptions = () => {
    return wordSyncSettingList.map((item) => {
      return (
        <div key={item.propName}>
          <SwitchRow
            variant="setting"
            title={<Trans>{item.title}</Trans>}
            isEnabled={stateRef.current[item.propName]}
            onClick={() => {
              handleNoteSyncSetting(item);
            }}
          />
          <p className="setting-option-subtitle">
            <Trans>{item.desc}</Trans>
          </p>
        </div>
      );
    });
  };

  const renderSwitchOption = (optionList: any[]) => {
    return optionList.map((item) => {
      return (
        <div
          style={item.isElectron ? (isElectron ? {} : { display: "none" }) : {}}
          key={item.propName}
        >
          <SwitchRow
            variant="setting"
            title={<Trans>{item.title}</Trans>}
            isEnabled={stateRef.current[item.propName]}
            onClick={() => {
              handleDataSetting(item);
            }}
          />
          <p className="setting-option-subtitle">
            <Trans>{item.desc}</Trans>
          </p>
        </div>
      );
    });
  };

  const handleChangeLocation = async () => {
    const ipcRenderer = window.electronAPI;
    const newPath = await ipcRenderer.invoke("select-path");
    if (!newPath) return;
    pauseTxtSyncQueue(true);
    try {
      if (!(await changePath(newPath))) {
        toast.error(t("Change failed"));
        return;
      }
      ConfigService.setItem("storageLocation", newPath);
      setState({ storageLocation: newPath });
      try {
        const fs = window.electronAPI.fs;
        const pathApi = window.electronAPI.path;
        const bookDir = pathApi.join(newPath, "book");
        fs.mkdirSync(bookDir, { recursive: true });
        const records: any[] = (await DatabaseService.getAllRecords("books")) || [];
        for (const record of records) {
          if (!record.key || !record.format) continue;
          const target = pathApi.join(bookDir, `${record.key}.${String(record.format).toLowerCase()}`);
          if (!fs.existsSync(target) && record.path && fs.existsSync(record.path)) {
            fs.copyFileSync(record.path, target);
            record.size = fs.statSync(target).size;
            await DatabaseService.saveRecord(record, "books");
          }
        }
      } catch (error) {
        console.error("Failed to migrate linked books:", error);
      }
      await ipcRenderer.invoke("cloud-close", { service: ConfigService.getItem("defaultSyncOption") });
    } catch (error) {
      console.error(error);
      toast.error(t("Change failed"));
      return;
    } finally {
      applyTxtSyncPolicy();
      pauseTxtSyncQueue(false);
    }
    toast.success(t("Change successful"));
    handleFetchBooks();
  };
  const handleSwitchLibrary = async () => {
    if (isElectron) {
      const ipcRenderer = window.electronAPI;
      const newPath = await ipcRenderer.invoke("select-path");
      if (!newPath) return;
      pauseTxtSyncQueue(true);
      try {
        if (!(await changeLibrary(newPath))) {
          toast.error(t("Switch failed"));
          return;
        }
        ConfigService.setItem("storageLocation", newPath);
        setState({ storageLocation: newPath });
        try {
          const text = window.electronAPI.fs.readFileSync(
            window.electronAPI.path.join(newPath, "config", "config.json"),
            "utf-8"
          );
          const config = JSON.parse(text);
          for (const key in config) {
            if (isDeviceLocalConfigKey(key)) continue;
            ConfigService.setItem(key, portableConfig(key, config[key], ConfigService.getItem(key)));
          }
        } catch (error) {
          console.error("Error reading config.json:", error);
        }
        await ipcRenderer.invoke("cloud-close", { service: ConfigService.getItem("defaultSyncOption") });
        if (ConfigService.getItem("yueduSyncRecordMigrated") !== "yes") {
          await generateSyncRecord();
          ConfigService.setItem("yueduSyncRecordMigrated", "yes");
        }
      } catch (error) {
        console.error(error);
        toast.error(t("Switch failed"));
        return;
      } finally {
        applyTxtSyncPolicy();
        pauseTxtSyncQueue(false);
      }
      toast.success(t("Switch successful"));
      handleFetchBooks();
      setTimeout(() => {
        navigate("/manager/home");
      }, 2000);
    } else {
      try {
        const directoryHandle = await LocalFileManager.requestDirectoryAccess();

        if (directoryHandle) {
          // 成功获取权限
          ConfigService.setItem("isUseLocal", "yes");
          setState({
            storageLocation: directoryHandle.name,
          });
          toast.success(t("Local folder access granted successfully"));
          handleFetchBooks();
          setTimeout(() => {
            navigate("/manager/home");
          }, 2000);
        } else {
          toast.success(t("Failed to get folder access permission"));
        }
      } catch (error) {
        toast.error(
          "Error selecting folder:" +
            (error instanceof Error ? error.message : String(error))
        );
        console.error("Error selecting folder:", error);
        toast.success(t("Error occurred while selecting folder"));
      }
    }
  };
  const handleRestoreSnapshot = async (event: any) => {
    let targetFile = event.target.value;
    if (!targetFile) {
      return;
    }
    let confirm = await vexComfirmAsync(
      t(
        "Restoring from a snapshot will overwrite your current data. Are you sure you want to continue?"
      )
    );
    if (!confirm) {
      return;
    }
    let result = await restoreFromSnapshot(targetFile);
    if (result) {
      toast.success(t("Restore successful"), {
        id: "restore-snapshot",
      });
      handleFetchBooks();
      setTimeout(() => {
        navigate("/manager/home");
      }, 2000);
    }
    event.target.value = "";
  };
  const handleImportNotesData = async () => {
    const result = await importNotesData();
    if (result === "cancel" || result === "failed") {
      return;
    }
    const { imported, skipped } = result as {
      imported: number;
      skipped: number;
    };
    toast.success(
      t("Imported {{imported}} records, skipped {{skipped}} existing records", {
        imported,
        skipped,
      })
    );
    handleFetchBooks();
  };
  const render = () => {
    const bookFolderPath =
      stateRef.current.storageLocation && window.electronAPI?.path
        ? window.electronAPI.path.join(
            stateRef.current.storageLocation,
            "book"
          )
        : "";
    return (
      <>
        {section === 'progress' && <>
        <div className="setting-dialog-new-title">
          阅读进度同步
          <div style={{ display: "flex", justifyContent: "flex-end" }}>
            <span
              className="change-location-button"
              onClick={handleToggleTxtSyncMaster}
            >
              {stateRef.current.isTxtSyncEnabled ? (
                <Trans>Turn off</Trans>
              ) : (
                <Trans>Turn on</Trans>
              )}
            </span>
          </div>
        </div>
        <p className="setting-option-subtitle">
          <Trans>
            When off, no manual, scheduled, pull-to-refresh or discovery
            progress request is sent. Saved profiles and pending offsets are
            kept.
          </Trans>
        </p>
        <div className="setting-dialog-new-title">
          进度服务
          <div style={{ display: "flex", justifyContent: "flex-end" }}>
            <span
              className="change-location-button"
              style={{ marginRight: "10px" }}
              onClick={handleTxtSyncSetting}
            >
              <Trans>Configure</Trans>
            </span>
            <span
              className="change-location-button"
              style={{ marginRight: "10px" }}
              onClick={() => runTxtSyncCheck(false)}
            >
              检查差异
            </span>
            <span className="change-location-button" onClick={() => runTxtSyncCheck(true)}>
              上传待传进度
            </span>
          </div>
        </div>
        <p className="setting-option-subtitle">
          <Trans>
            Sync TXT reading positions through your own HTTPS progress service.
          </Trans>
        </p>
        <div className="setting-dialog-location-title">
          {getTxtSyncConfig()
            ? `${t("Active service")}: ${getTxtSyncConfig()?.baseUrl} (${
                getTxtSyncProfileSource() === "local" ? t("This PC") : t("Manual")
              })`
            : t("No TXT progress service configured")}
        </div>
        {stateRef.current.txtSyncStatus && (
          <div className="setting-dialog-location-title">
            {stateRef.current.txtSyncStatus}
          </div>
        )}
        </>}
        {section === 'host' && <>
        {isElectron && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>Run LAN progress service on this PC</Trans>
              <div style={{ display: "flex", justifyContent: "flex-end" }}>
                <span
                  className="change-location-button"
                  onClick={handleToggleLocalTxtSyncService}
                >
                  {stateRef.current.txtSyncServiceInfo ? (
                    <Trans>Stop</Trans>
                  ) : (
                    <Trans>Start</Trans>
                  )}
                </span>
              </div>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                Experimental. Serves TXT reading positions to phones on the same
                network on port 8787; starting it does not change which service
                this computer uses.
              </Trans>
            </p>
            {stateRef.current.txtSyncServiceInfo && (
              <div className="setting-dialog-location-title">
                {t("Service address")}:{" "}
                {(stateRef.current.txtSyncServiceInfo.urls || []).join(" / ")}{" "}
                · {t("Fixed port")}: {stateRef.current.txtSyncServiceInfo.port}
              </div>
            )}
            {stateRef.current.txtSyncServiceInfo &&
            !isLocalTxtSyncServiceAdoptable() ? (
              <div
                className="setting-dialog-location-title"
                style={{ display: "block" }}
              >
                <span
                  className="change-location-button"
                  onClick={handleUseLocalTxtSyncService}
                >
                  <Trans>Take over with this service</Trans>
                </span>
              </div>
            ) : null}
          </>
        )}
        </>}
        {section === 'cleanup' && <>
        <div className="setting-dialog-new-title">
          <Trans>TXT cleanup</Trans>
          <div style={{ display: "flex", justifyContent: "flex-end" }}>
            <span
              className="change-location-button"
              style={{ marginRight: "10px" }}
              onClick={handleToggleCleanRules}
            >
              <Trans>Configure rules</Trans>
            </span>
            <span
              className="change-location-button"
              onClick={handleCleanLibraryTxt}
            >
              <Trans>Clean library TXT</Trans>
            </span>
          </div>
        </div>
        <p className="setting-option-subtitle">
          <Trans>
            Clean library TXT files in place: remove ads, watermarks and repeated
            chapter headings, repair split paragraphs and renumber full-width
            chapter digits. Each original is kept once as a .bak file next to the
            book, and the library record plus reading position are updated so
            reopening lands on the same chapter. Books in the recycle bin and
            unreadable files are excluded.
          </Trans>
        </p>
        {stateRef.current.showCleanRules && (
          <div
            className="setting-dialog-location-title"
            style={{ display: "block" }}
          >
            <textarea
              value={stateRef.current.cleanRulesText || "[]"}
              onChange={(event) =>
                setState({ cleanRulesText: event.target.value })
              }
              spellCheck={false}
              style={{
                width: "100%",
                minHeight: "180px",
                fontFamily: "monospace",
                fontSize: "12px",
                boxSizing: "border-box",
              }}
            />
            <div style={{ display: "flex", gap: "10px", marginTop: "6px" }}>
              <span
                className="change-location-button"
                onClick={handleSaveCleanRules}
              >
                <Trans>Save rules</Trans>
              </span>
              <span
                className="change-location-button"
                onClick={handleResetCleanRules}
              >
                <Trans>Restore defaults</Trans>
              </span>
            </div>
          </div>
        )}
        {stateRef.current.cleanStatus && (
          <div className="setting-dialog-location-title">
            {stateRef.current.cleanStatus}
          </div>
        )}
        </>}
        {section === 'transfer' && <>
        {isElectron && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>LAN book transfer</Trans>
              <div style={{ display: "flex", justifyContent: "flex-end" }}>
                {stateRef.current.lanTransferInfo ? (
                  <span
                    className="change-location-button"
                    onClick={handleStopLanTransfer}
                  >
                    <Trans>Stop</Trans>
                  </span>
                ) : (
                  <span
                    className="change-location-button"
                    onClick={handleStartLanTransfer}
                  >
                    <Trans>Start</Trans>
                  </span>
                )}
              </div>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                Share TXT books on your local network with a one-time pairing
                code.
              </Trans>
            </p>
            {stateRef.current.lanTransferInfo && (
              <div className="setting-dialog-location-title">
                {t("Pairing code")}:{" "}
                {stateRef.current.lanTransferInfo.pairCode} ·{" "}
                {stateRef.current.lanTransferInfo.books?.length || 0}{" "}
                {t("Books")} ·{" "}
                {(stateRef.current.lanTransferInfo.urls || []).join(" / ")}
              </div>
            )}
          </>
        )}
        </>}
        {section === 'legacy' && <>
        {renderSwitchOption(dataSettingList)}
        {renderNoteSyncOptions()}
        {renderWordSyncOptions()}
        </>}
        {section === 'library' && <>
        {isElectron && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>Change storage location</Trans>
              <div style={{ display: "flex", justifyContent: "flex-end" }}>
                {bookFolderPath && (
                  <span
                    className="change-location-button"
                    onClick={() => {
                      window.electronAPI.invoke("open-explorer-folder", {
                        path: bookFolderPath,
                        isFolder: true,
                      });
                    }}
                    style={{ marginRight: "10px" }}
                  >
                    <Trans>Open book folder</Trans>
                  </span>
                )}
                <span
                  className="change-location-button"
                  onClick={() => {
                    const ipcRenderer = window.electronAPI;
                    ipcRenderer.invoke("open-explorer-folder", {
                      path: stateRef.current.storageLocation,
                      isFolder: true,
                    });
                  }}
                  style={{ marginRight: "10px" }}
                >
                  <Trans>Locate</Trans>
                </span>
                <span
                  className="change-location-button"
                  onClick={() => {
                    handleChangeLocation();
                  }}
                >
                  <Trans>Select</Trans>
                </span>
              </div>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                Imported books are saved automatically in the book folder below.
                Changing the location migrates existing books to the new folder;
                empty or existing folders are both supported.
              </Trans>
            </p>
            <div className="setting-dialog-location-title">
              {t("Data folder")}: {stateRef.current.storageLocation}
            </div>
            {bookFolderPath && (
              <div className="setting-dialog-location-title">
                {t("Book folder")}: {bookFolderPath}
              </div>
            )}
          </>
        )}
        {stateRef.current.storageLocation && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>Switch Library</Trans>
              <div style={{ display: "flex", justifyContent: "flex-end" }}>
                {isElectron && (
                  <span
                    className="change-location-button"
                    onClick={() => {
                      const ipcRenderer = window.electronAPI;
                      ipcRenderer.invoke("open-explorer-folder", {
                        path: stateRef.current.storageLocation,
                        isFolder: true,
                      });
                    }}
                    style={{ marginRight: "10px" }}
                  >
                    <Trans>Locate</Trans>
                  </span>
                )}
                <span
                  className="change-location-button"
                  onClick={() => {
                    handleSwitchLibrary();
                  }}
                >
                  <Trans>Select</Trans>
                </span>
              </div>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                {
                  "Switching libraries only changes which library folder this computer opens. Nothing is sent to your phone; use Migrate to move the current library to another folder."
                }
              </Trans>
            </p>
            <div className="setting-dialog-location-title">
              {stateRef.current.storageLocation}
            </div>
          </>
        )}
        </>}
        {section === 'backup' && <>
        {isElectron && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>Restore from snapshots</Trans>
              <select
                name=""
                className="lang-setting-dropdown"
                onChange={handleRestoreSnapshot}
              >
                <option value={""} className="lang-setting-option">
                  {t("Please select")}
                </option>
                {stateRef.current.snapshotList
                  .map((item) => {
                    return {
                      label: new Date(item.time).toLocaleString(),
                      value: item.file,
                    };
                  })
                  .map((item) => (
                    <option
                      value={item.value}
                      key={item.value}
                      className="lang-setting-option"
                    >
                      {item.label}
                    </option>
                  ))}
              </select>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                {
                  "Each time you open Koodo Reader, it automatically creates a snapshot of your library (excluding books and covers). You can use these snapshots to restore your library to a previous state. Please note that restoring from a snapshot will overwrite your current data"
                }
              </Trans>
            </p>
          </>
        )}
        <div className="setting-dialog-new-title">
          <Trans>Export all books</Trans>
          <span
            className="change-location-button"
            onClick={async () => {
              const selection = await listActiveBooks("export");
              const books = selection.candidates.map((item) => item.record);
              if (selection.rejected.length) {
                toast(
                  t("{{count}} record(s) excluded (recycle bin, collection or missing file)", {
                    count: selection.rejected.length,
                  })
                );
              }
              if (books.length > 0) {
                const result = await exportBooks(books);
                if (result === "success") {
                  toast.success(t("Export successful"), { id: "exporting" });
                } else if (result === "failed") {
                  toast.dismiss("exporting");
                  toast.error(t("Failed to export"), { id: "exporting" });
                }
              } else {
                toast(t("Nothing to export"));
              }
            }}
          >
            <Trans>Export</Trans>
          </span>
        </div>
        <div className="setting-dialog-new-title">
          <Trans>Export all notes</Trans>
          <select
            className="lang-setting-dropdown"
            value={stateRef.current.exportNotesFormat}
            onChange={async (event) => {
              const fmt = event.target.value as
                | "csv"
                | "md"
                | "txt"
                | "html"
                | "pdf"
                | "json"
                | "";
              if (!fmt) return;
              setState({ exportNotesFormat: "" });
              let books = await DatabaseService.getAllRecords("books");
              let notes = await DatabaseService.getAllRecords("notes");
              notes = notes.filter(
                (note: any) =>
                  note.notes &&
                  note.notes.length > 0 &&
                  note.notes !== "annotation"
              );
              if (notes.length > 0) {
                const result = await exportNotes(notes, books, fmt);
                if (result === "success") {
                  toast.success(t("Export successful"), { id: "exporting" });
                } else if (result === "failed") {
                  toast.error(t("Failed to export"), { id: "exporting" });
                }
              } else {
                toast(t("Nothing to export"));
              }
            }}
          >
            <option value="" className="lang-setting-option">
              {t("Select format")}
            </option>
            <option value="csv" className="lang-setting-option">
              CSV
            </option>
            <option value="md" className="lang-setting-option">
              Markdown
            </option>
            <option value="txt" className="lang-setting-option">
              TXT
            </option>
            <option value="html" className="lang-setting-option">
              HTML
            </option>
            <option value="pdf" className="lang-setting-option">
              PDF
            </option>
            <option value="json" className="lang-setting-option">
              JSON
            </option>
          </select>
        </div>
        <div className="setting-dialog-new-title">
          <Trans>Export all highlights</Trans>
          <select
            className="lang-setting-dropdown"
            value={stateRef.current.exportHighlightsFormat}
            onChange={async (event) => {
              const fmt = event.target.value as
                | "csv"
                | "md"
                | "txt"
                | "html"
                | "pdf"
                | "json"
                | "";
              if (!fmt) return;
              setState({ exportHighlightsFormat: "" });
              let books = await DatabaseService.getAllRecords("books");
              let notes = await DatabaseService.getAllRecords("notes");
              notes = notes.filter((note: any) => note.notes === "");
              if (notes.length > 0) {
                const result = await exportHighlights(notes, books, fmt);
                if (result === "success") {
                  toast.success(t("Export successful"), { id: "exporting" });
                } else if (result === "failed") {
                  toast.error(t("Failed to export"), { id: "exporting" });
                }
              } else {
                toast(t("Nothing to export"));
              }
            }}
          >
            <option value="" className="lang-setting-option">
              {t("Select format")}
            </option>
            <option value="csv" className="lang-setting-option">
              CSV
            </option>
            <option value="md" className="lang-setting-option">
              Markdown
            </option>
            <option value="txt" className="lang-setting-option">
              TXT
            </option>
            <option value="html" className="lang-setting-option">
              HTML
            </option>
            <option value="pdf" className="lang-setting-option">
              PDF
            </option>
            <option value="json" className="lang-setting-option">
              JSON
            </option>
          </select>
        </div>
        <div className="setting-dialog-new-title">
          <Trans>Export all dictionary history</Trans>
          <select
            className="lang-setting-dropdown"
            value={stateRef.current.exportWordsFormat}
            onChange={async (event) => {
              const fmt = event.target.value as "csv" | "json" | "";
              if (!fmt) return;
              setState({ exportWordsFormat: "" });
              let dictHistory = await DatabaseService.getAllRecords("words");
              let books = await DatabaseService.getAllRecords("books");
              if (dictHistory.length > 0) {
                const result = await exportDictionaryHistory(
                  dictHistory,
                  books,
                  fmt
                );
                if (result === "success") {
                  toast.success(t("Export successful"), { id: "exporting" });
                } else if (result === "failed") {
                  toast.error(t("Failed to export"), { id: "exporting" });
                }
              } else {
                toast(t("Nothing to export"));
              }
            }}
          >
            <option value="" className="lang-setting-option">
              {t("Select format")}
            </option>
            <option value="csv" className="lang-setting-option">
              CSV
            </option>
            <option value="json" className="lang-setting-option">
              JSON
            </option>
          </select>
        </div>
        <div className="setting-dialog-new-title">
          <Trans>Import notes, highlights and dictionary history</Trans>
          <span
            className="change-location-button"
            onClick={handleImportNotesData}
          >
            <Trans>Select</Trans>
          </span>
        </div>
        <p className="setting-option-subtitle">
          <Trans>
            {
              "Select previously exported CSV or JSON files to import notes, highlights and dictionary history back to the library"
            }
          </Trans>
        </p>
        </>}
        {section === 'cache' && <>

        {isElectron && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>Clear TTS cache</Trans>
              <div
                style={{
                  display: "flex",
                  justifyContent: "flex-end",
                  alignItems: "center",
                }}
              >
                <span
                  id="tts-cache-size"
                  style={{ marginRight: "10px", opacity: 0.6, fontSize: 13 }}
                >
                  {stateRef.current.ttsCacheSize || "-"}
                </span>
                <span
                  className="change-location-button"
                  style={{ marginRight: "10px" }}
                  onClick={loadCacheSizes}
                >
                  <Trans>Calculate size</Trans>
                </span>
                <span
                  className="change-location-button"
                  onClick={handleClearTTSCache}
                >
                  <Trans>Clear</Trans>
                </span>
              </div>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                {
                  "Cached listen-book audio is stored locally and reused across sessions. Clearing it only frees up disk space"
                }
              </Trans>
            </p>
            <div className="setting-dialog-new-title">
              <Trans>Clear temp cache</Trans>
              <div
                style={{
                  display: "flex",
                  justifyContent: "flex-end",
                  alignItems: "center",
                }}
              >
                <span
                  id="temp-cache-size"
                  style={{ marginRight: "10px", opacity: 0.6, fontSize: 13 }}
                >
                  {stateRef.current.tempCacheSize || "-"}
                </span>
                <span
                  className="change-location-button"
                  style={{ marginRight: "10px" }}
                  onClick={loadCacheSizes}
                >
                  <Trans>Calculate size</Trans>
                </span>
                <span
                  className="change-location-button"
                  onClick={handleClearTempCache}
                >
                  <Trans>Clear</Trans>
                </span>
              </div>
            </div>
            <p className="setting-option-subtitle">
              <Trans>
                {
                  "Cached comic extraction files, OCR results and full-text translations are stored locally and reused across sessions. Clearing them only frees up disk space"
                }
              </Trans>
            </p>
          </>
        )}
        <div className="setting-dialog-new-title">
          <Trans>Clear all data</Trans>
          <div
            style={{
              display: "flex",
              justifyContent: "flex-end",
              alignItems: "center",
            }}
          >
            <span
              id="all-data-size"
              style={{ marginRight: "10px", opacity: 0.6, fontSize: 13 }}
            >
              {stateRef.current.allDataSize || "-"}
            </span>
            {isElectron && (
              <span
                className="change-location-button"
                style={{ marginRight: "10px" }}
                onClick={loadCacheSizes}
              >
                <Trans>Calculate size</Trans>
              </span>
            )}
            <span
              className="change-location-button"
              onClick={handleClearAllData}
            >
              <Trans>Clear</Trans>
            </span>
          </div>
        </div>
        </>}
      </>
    );
  };

  return render();
};

export default DataSetting;
