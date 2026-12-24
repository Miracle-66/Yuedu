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
  reloadManager,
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
import DatabaseService from "../../../utils/storage/databaseService";
import {
  dataSettingList,
  noteSyncSettingList,
  wordSyncSettingList,
} from "../../../constants/settingList";
import TokenService from "../../../utils/storage/tokenService";
import { useAppStore } from "../../../store/useAppStore";
import BookUtil from "../../../utils/file/bookUtil";
import {
  configureTxtSync,
  flushDirtyTxtBooks,
  getTxtSyncConfig,
  seedTxtSyncWithCurrentService,
} from "../../../utils/reader/txtProgressSync";
import {
  applyTxtCleanRules,
  getTxtCleanRules,
  resetTxtCleanRules,
  saveTxtCleanRules,
} from "../../../utils/reader/txtCleanRules";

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
const DataSetting = () => {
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
      if (!isElectron) {
        const status = await LocalFileManager.getPermissionStatus();
        setState({
          storageLocation: status.directoryName || "",
          snapshotList: [],
        });
      }
      if (isElectron) {
        setState({
          snapshotList: getSnapshots(),
        });
        loadCacheSizes();
        window.electronAPI
          .invoke("lan-transfer-status")
          .then((info: any) => {
            if (info) {
              setState({ lanTransferInfo: info });
            }
          })
          .catch(() => undefined);
        window.electronAPI
          .invoke("txt-sync-service-status")
          .then((info: any) => {
            if (info) {
              setState({ txtSyncServiceInfo: info });
              configureTxtSync({
                baseUrl: info.localUrl || `http://127.0.0.1:${info.port}`,
                token: info.token,
                deviceId: "windows",
              });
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
    const token = String(result.token || "").trim() || saved?.token || "";
    if (!baseUrl || !token) {
      toast.error(t("Please fill in all fields"));
      return;
    }
    configureTxtSync({
      baseUrl,
      token,
      deviceId: String(result.deviceId || "").trim() || "windows",
    });
    toast.success(t("Change successful"));
  };

  const handleStartLanTransfer = async () => {
    let storedBooks: any[] = [];
    try {
      storedBooks = (await DatabaseService.getAllRecords("books")) || [];
    } catch (error) {
      console.error("Failed to load books for LAN transfer:", error);
    }
    const sourceBooks = storedBooks.length ? storedBooks : books || [];
    const txtBooks = sourceBooks
      .filter(
        (book: any) =>
          String(book.format || "").toUpperCase() === "TXT" ||
          /\.txt$/i.test(String(book.path || ""))
      )
      .map((book: any) => {
        let bookPath = BookUtil.getBookPath(book);
        if (!bookPath && book.path) {
          bookPath = book.path;
        }
        return {
          name: book.name,
          path: bookPath,
          encoding: book.charset || "utf-8",
        };
      })
      .filter((book: any) => !!book.path);
    if (!txtBooks.length) {
      toast.error(t("No TXT books available"));
      return;
    }
    try {
      toast.loading(t("Starting LAN transfer") + "...", {
        id: "lan-transfer",
      });
      const info = await window.electronAPI.invoke("lan-transfer-start", {
        books: txtBooks,
      });
      setState({ lanTransferInfo: info });
      toast.success(t("LAN transfer started"), { id: "lan-transfer" });
    } catch (error) {
      toast.error(t("LAN transfer failed"), { id: "lan-transfer" });
    }
  };

  const handleStopLanTransfer = async () => {
    try {
      await window.electronAPI.invoke("lan-transfer-stop");
      setState({ lanTransferInfo: null });
      toast.success(t("LAN transfer stopped"));
    } catch (error) {
      toast.error(t("LAN transfer failed"));
    }
  };

  const handleTxtSyncNow = async () => {
    const results = await flushDirtyTxtBooks();
    if (!results.length) {
      toast.success(t("No pending TXT progress to sync"));
      return;
    }
    if (results.some((item) => item.status === "conflict")) {
      toast.error(t("Sync conflict"));
    } else if (results.some((item) => item.status === "auth_error")) {
      toast.error(t("Sync failed"));
    } else {
      toast.success(t("Sync complete"));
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
      }
      ConfigService.setReaderConfig("localTxtSync", "no");
      setState({ txtSyncServiceInfo: null });
      toast.success(t("TXT sync service stopped"));
      return;
    }
    try {
      const info = await window.electronAPI.invoke("txt-sync-service-start");
      configureTxtSync({
        baseUrl: info.localUrl || `http://127.0.0.1:${info.port}`,
        token: info.token,
        deviceId: "windows",
      });
      ConfigService.setReaderConfig("localTxtSync", "yes");
      setState({ txtSyncServiceInfo: info });
      toast.success(t("TXT sync service started"));
      void seedTxtSyncWithCurrentService();
    } catch (error) {
      toast.error(error instanceof Error ? error.message : String(error));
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
    const confirmed = await vexComfirmAsync(
      t(
        "Cleaning will modify TXT files in the library and keep .bak backups. Continue?"
      ),
      "Confirm",
      "Cancel"
    );
    if (!confirmed) {
      return;
    }
    const rules = getTxtCleanRules();
    const fs = window.electronAPI.fs;
    const booksFromDb: any[] =
      (await DatabaseService.getAllRecords("books")) || [];
    let cleaned = 0;
    let skipped = 0;
    let failed = 0;
    for (const record of booksFromDb) {
      if (String(record.format || "").toUpperCase() !== "TXT") {
        continue;
      }
      const filePath = BookUtil.getBookPath(record);
      if (!filePath || !fs.existsSync(filePath)) {
        failed++;
        continue;
      }
      try {
        const raw = fs.readFileSync(filePath);
        const charset = String(record.charset || "utf-8").toLowerCase();
        let text = "";
        try {
          text = new TextDecoder(charset).decode(raw);
        } catch {
          text = new TextDecoder("utf-8").decode(raw);
        }
        const result = applyTxtCleanRules(text, rules);
        if (!result.changed) {
          skipped++;
          continue;
        }
        const backupPath = filePath + ".bak";
        if (!fs.existsSync(backupPath)) {
          fs.copyFileSync(filePath, backupPath);
        }
        const output = new TextEncoder().encode(result.text);
        fs.writeFileSync(filePath, output);
        record.size = output.length;
        record.charset = "UTF-8";
        await DatabaseService.saveRecord(record, "books");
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
    toast.success(summary);
    handleFetchBooks();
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
    if (!newPath) {
      return;
    }
    let isSuccess = await changePath(newPath);
    if (!isSuccess) {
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
      const records: any[] =
        (await DatabaseService.getAllRecords("books")) || [];
      for (const record of records) {
        if (!record.key || !record.format) continue;
        const target = pathApi.join(
          bookDir,
          `${record.key}.${String(record.format).toLowerCase()}`
        );
        if (!fs.existsSync(target) && record.path && fs.existsSync(record.path)) {
          fs.copyFileSync(record.path, target);
          record.size = fs.statSync(target).size;
          await DatabaseService.saveRecord(record, "books");
        }
      }
    } catch (error) {
      console.error("Failed to migrate linked books:", error);
    }
    let targetDrive = ConfigService.getItem("defaultSyncOption");
    await ipcRenderer.invoke("cloud-close", {
      service: targetDrive,
    });

    toast.success(t("Change successful"));
    handleFetchBooks();
  };
  const handleSwitchLibrary = async () => {
    if (isElectron) {
      const ipcRenderer = window.electronAPI;
      const newPath = await ipcRenderer.invoke("select-path");
      if (!newPath) {
        return;
      }
      let isSuccess = await changeLibrary(newPath);
      if (!isSuccess) {
        toast.error(t("Switch failed"));
        return;
      }
      ConfigService.setItem("storageLocation", newPath);
      setState({ storageLocation: newPath });
      try {
        let fs = window.electronAPI.fs;
        let text = fs.readFileSync(
          window.electronAPI.path.join(newPath, "config", "config.json"),
          "utf-8"
        );
        let config = JSON.parse(text);
        for (let key in config) {
          ConfigService.setItem(key, config[key]);
        }
      } catch (error) {
        console.error("Error reading config.json:", error);
      }
      let targetDrive = ConfigService.getItem("defaultSyncOption");
      await ipcRenderer.invoke("cloud-close", {
        service: targetDrive,
      });
      toast.success(t("Switch successful"));
      handleFetchBooks();
      await generateSyncRecord();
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
        {renderSwitchOption(dataSettingList)}
        {isElectron && (
          <>
            <div className="setting-dialog-new-title">
              <Trans>Auto TXT sync service</Trans>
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
                Start the built-in sync service on port 8787 and connect
                automatically; no manual address or token is needed.
              </Trans>
            </p>
            {stateRef.current.txtSyncServiceInfo && (
              <div className="setting-dialog-location-title">
                {t("Service address")}:{" "}
                {(stateRef.current.txtSyncServiceInfo.urls || []).join(" / ")}{" "}
                · {t("Fixed port")}: {stateRef.current.txtSyncServiceInfo.port}{" "}
                · {t("Fixed token")}: {stateRef.current.txtSyncServiceInfo.token}
              </div>
            )}
          </>
        )}
        <div className="setting-dialog-new-title">
          <Trans>TXT progress sync</Trans>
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
              onClick={handleTxtSyncNow}
            >
              <Trans>Sync now</Trans>
            </span>
          </div>
        </div>
        <p className="setting-option-subtitle">
          <Trans>
            Sync TXT reading positions through your own HTTPS progress service.
          </Trans>
        </p>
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
            Apply editable regex rules to library TXT files to remove ads,
            watermarks and duplicate chapter titles; a .bak backup is kept.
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
        {renderNoteSyncOptions()}
        {renderWordSyncOptions()}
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
                  "Switch between multiple libraries without affecting the original library."
                }
              </Trans>
            </p>
            <div className="setting-dialog-location-title">
              {stateRef.current.storageLocation}
            </div>
          </>
        )}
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
              let books = await DatabaseService.getAllRecords("books");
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
                  {stateRef.current.ttsCacheSize}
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
                  {stateRef.current.tempCacheSize}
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
              {stateRef.current.allDataSize}
            </span>
            <span
              className="change-location-button"
              onClick={async () => {
                let answer = await vexPromptAsync(
                  t("Please type 'CLEAR' to confirm"),
                  "",
                  ""
                );
                window.vex.closeAll(); // 关闭对话框
                if (answer === "CLEAR") {
                  await clearAllData();
                  toast.success(t("Clear successful"));
                  setTimeout(() => {
                    reloadManager();
                  }, 300);
                } else if (answer) {
                  toast.error(t("Please type 'CLEAR' to confirm"));
                }
              }}
            >
              <Trans>Clear</Trans>
            </span>
          </div>
        </div>
      </>
    );
  };

  return render();
};

export default DataSetting;
