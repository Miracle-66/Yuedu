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
import { initExternalLinkGuard, migrateConfig } from "./utils/common";
import { ConfigService } from "./assets/lib/kookit-extra-browser.min";
import { isElectron } from "react-device-detect";
import {
  configureTxtSync,
  seedTxtSyncWithCurrentService,
  startTxtProgressSync,
} from "./utils/reader/txtProgressSync";
initTheme();
initSystemFont();
migrateConfig();
initExternalLinkGuard();
applyCustomSystemCSS();
applyAppBackgroundImage();
if (
  isElectron &&
  typeof window !== "undefined" &&
  (window as any).electronAPI &&
  ConfigService.getReaderConfig("localTxtSync") === "yes"
) {
  (window as any).electronAPI
    .invoke("txt-sync-service-start")
    .then((info: any) => {
      if (info) {
        configureTxtSync({
          baseUrl: info.localUrl || `http://127.0.0.1:${info.port}`,
          token: info.token,
          deviceId: "windows",
        });
        void seedTxtSyncWithCurrentService();
        startTxtProgressSync();
      }
    })
    .catch(() => undefined);
}
const container = document.getElementById("root")!;
createRoot(container).render(<Router />);
StyleUtil.applyTheme();
