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
  initExternalLinkGuard,
  migrateConfig,
  applyTxtSyncPolicy,
  isTxtSyncEnabled,
} from "./utils/common";
import { ConfigService } from "./assets/lib/kookit-extra-browser.min";
import { isElectron } from "react-device-detect";
import {
  adoptLocalTxtSyncService,
  getTxtSyncConfig,
  seedTxtSyncWithCurrentService,
  startTxtProgressSync,
} from "./utils/reader/txtProgressSync";
initTheme();
initSystemFont();
migrateConfig();
initExternalLinkGuard();
applyCustomSystemCSS();
applyAppBackgroundImage();
if (isElectron && typeof window !== "undefined" && (window as any).electronAPI) {
  const electronAPI = (window as any).electronAPI;
  // Opening the app only wires the client to whatever service the user chose;
  // a running local server never overrides a manual public configuration.
  applyTxtSyncPolicy();
  const resumeClient = () => {
    if (!isTxtSyncEnabled() || !getTxtSyncConfig()) {
      return;
    }
    void seedTxtSyncWithCurrentService();
    startTxtProgressSync();
  };
  if (ConfigService.getReaderConfig("localTxtSync") === "yes") {
    electronAPI
      .invoke("txt-sync-service-start")
      .then((info: any) => {
        if (info) {
          adoptLocalTxtSyncService(info);
        }
        resumeClient();
      })
      .catch(() => undefined);
  } else {
    resumeClient();
  }
}
const container = document.getElementById("root")!;
createRoot(container).render(<Router />);
StyleUtil.applyTheme();
