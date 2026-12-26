import React from "react";
import { createRoot } from "react-dom/client";
import "./assets/styles/reset.css";
import "./assets/styles/global.css";
import "./assets/styles/style.css";
import "./i18n";
import Router from "./router/index";
import StyleUtil from "./utils/reader/styleUtil";
import {
  initSystemFont,
  initTheme,
  applyCustomSystemCSS,
  applyAppBackgroundImage,
} from "./utils/reader/launchUtil";
import {
  getTxtSyncPolicy,
  initExternalLinkGuard,
  isTxtSyncEnabled,
  migrateConfig,
} from "./utils/common";
import { ConfigService } from "./assets/lib/kookit-extra-browser.min";
import { isElectron } from "react-device-detect";
import {
  adoptLocalTxtSyncService,
  getTxtSyncConfig,
  initializeDesktopTxtSync,
  seedTxtSyncWithCurrentService,
} from "./utils/reader/txtProgressSyncClient";
initTheme();
initSystemFont();
migrateConfig();
initExternalLinkGuard();
applyCustomSystemCSS();
applyAppBackgroundImage();
if (
  isElectron &&
  typeof window !== "undefined" &&
  window.electronAPI?.txtProgress
) {
  const electronAPI = window.electronAPI;
  void (async () => {
    if (!initializeDesktopTxtSync(getTxtSyncPolicy())) return;
    // A running local server never overrides a manual public configuration.
    if (ConfigService.getReaderConfig("localTxtSync") === "yes") {
      const info = await electronAPI.invoke("txt-sync-service-start");
      if (info) adoptLocalTxtSyncService(info);
    }
    if (isTxtSyncEnabled() && getTxtSyncConfig()) {
      await seedTxtSyncWithCurrentService();
    }
  })().catch(() => console.warn("Failed to start desktop TXT progress sync"));
}
const container = document.getElementById("root")!;
createRoot(container).render(<Router />);
StyleUtil.applyTheme();
