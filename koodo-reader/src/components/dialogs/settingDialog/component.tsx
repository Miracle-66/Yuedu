import { useEffect, useRef } from "react";
import "./settingDialog.css";
import { useAppStore } from "../../../store/useAppStore";
import { Trans } from "react-i18next";
import GeneralSetting from "../../../containers/settings/generalSetting";
import AccountSetting from "../../../containers/settings/accountSetting";
import PluginSetting from "../../../containers/settings/pluginSetting";
import ReadingSetting from "../../../containers/settings/readingSetting";
import AppearanceSetting from "../../../containers/settings/appearanceSetting";
import AboutSetting from "../../../containers/settings/aboutSetting";
import DataSetting from "../../../containers/settings/dataSetting";
import AISetting from "../../../containers/settings/aiSetting";
import BackgroundSetting from "../../../containers/settings/backgroundSetting";
import FontSetting from "../../../containers/settings/fontSetting";
import ChapterSetting from "../../../containers/settings/chapterSetting";
import TextSetting from "../../../containers/settings/textSetting";
import MoreSetting from "../../../containers/settings/moreSetting";
import ShortcutSetting from "../../../containers/settings/shortcutSetting";

interface SettingPage {
  mode: string;
  label: string;
  icon: string;
  fontSize: string;
  group: number;
  component: React.ReactNode;
  /** Hidden pages are reachable from in-reader prompts but have no sidebar row. */
  visible?: boolean;
}

// One table drives the sidebar rows, the header title and the body, so a page
// can no longer show another page's content.
const SETTING_PAGES: SettingPage[] = [
  { mode: "general", label: "General", icon: "icon-setting", fontSize: "", group: 1, component: <GeneralSetting /> },
  { mode: "data", label: "Data", icon: "icon-archive", fontSize: "15px", group: 1, component: <DataSetting /> },
  { mode: "reading", label: "Reading", icon: "icon-bookshelf-line", fontSize: "", group: 1, component: <ReadingSetting /> },
  { mode: "shortcut", label: "Shortcuts", icon: "icon-keyboard", fontSize: "", group: 1, component: <ShortcutSetting /> },
  { mode: "appearance", label: "Appearance", icon: "icon-highlight-line", fontSize: "20px", group: 1, component: <AppearanceSetting /> },
  { mode: "more", label: "More settings", icon: "icon-more", fontSize: "13px", group: 1, component: <MoreSetting /> },
  { mode: "about", label: "About", icon: "icon-detail", fontSize: "18px", group: 1, component: <AboutSetting /> },
  { mode: "plugins", label: "Plugins", icon: "icon-internet", fontSize: "", group: 2, component: <PluginSetting /> },
  { mode: "ai", label: "AI service", icon: "icon-idea-line", fontSize: "18px", group: 2, component: <AISetting /> },
  { mode: "background", label: "Background", icon: "icon-image", fontSize: "18px", group: 2, component: <BackgroundSetting /> },
  { mode: "font", label: "Font management", icon: "icon-font", fontSize: "18px", group: 2, component: <FontSetting /> },
  { mode: "chapter", label: "TXT parser", icon: "icon-convert-text", fontSize: "19px", group: 2, component: <ChapterSetting /> },
  { mode: "text", label: "Text rules", icon: "icon-edit-line", fontSize: "18px", group: 2, component: <TextSetting /> },
  { mode: "account", label: "Account", icon: "icon-user", fontSize: "", group: 2, component: <AccountSetting />, visible: false },
];

const SettingDialog = () => {
  const settingMode = useAppStore((s) => s.manager.settingMode);
  const handleSetting = useAppStore((s) => s.handleSetting);
  const handleFetchPlugins = useAppStore((s) => s.handleFetchPlugins);
  const handleFetchDataSourceList = useAppStore(
    (s) => s.handleFetchDataSourceList
  );
  const handleFetchDefaultSyncOption = useAppStore(
    (s) => s.handleFetchDefaultSyncOption
  );
  const handleSettingMode = useAppStore((s) => s.handleSettingMode);
  const contentRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    handleFetchPlugins();
    handleFetchDataSourceList();
    handleFetchDefaultSyncOption();
  }, []);

  useEffect(() => {
    contentRef.current?.scrollTo(0, 0);
  }, [settingMode]);

  const page = SETTING_PAGES.find((item) => item.mode === settingMode);

  const renderSidebarItem = (item: SettingPage) => {
    const isActive = settingMode === item.mode;
    return (
      <div
        className={"setting-dialog-sidebar-item" + (isActive ? " active" : "")}
        key={item.mode}
        onClick={() => {
          handleSettingMode(item.mode);
        }}
      >
        <span
          className={"setting-dialog-sidebar-icon " + item.icon}
          style={item.fontSize ? { fontSize: item.fontSize } : {}}
        ></span>
        <Trans>{item.label}</Trans>
      </div>
    );
  };

  return (
    <div className="setting-dialog-container">
      {/* Left sidebar */}
      <div className="setting-dialog-sidebar">
        <div className="setting-dialog-sidebar-title">
          <Trans>Setting</Trans>
        </div>

        <div className="setting-dialog-sidebar-group">
          {SETTING_PAGES.filter((item) => item.group === 1 && item.visible !== false).map(
            renderSidebarItem
          )}
        </div>

        <hr className="setting-dialog-sidebar-divider" />

        <div className="setting-dialog-sidebar-group">
          {SETTING_PAGES.filter((item) => item.group === 2 && item.visible !== false).map(
            renderSidebarItem
          )}
        </div>
      </div>

      {/* 右侧主内容区 */}
      <div className="setting-dialog-main">
        <div className="setting-dialog-main-header">
          <Trans>{page ? page.label : "Setting"}</Trans>
        </div>

        <div
          className="setting-close-container"
          onClick={() => {
            handleSetting(false);
            handleSettingMode("general");
          }}
        >
          <span className="icon-close setting-close"></span>
        </div>

        <div className="setting-dialog-info" ref={contentRef}>
          {page ? (
            page.component
          ) : (
            <div className="setting-page-missing">
              <div className="setting-dialog-new-title">
                <Trans>This page is not part of the local build</Trans>
              </div>
              <p className="setting-option-subtitle">
                <Trans>
                  Reading progress for TXT books is handled under Data. Cloud
                  library sync and the old backup routes are disabled here.
                </Trans>
              </p>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};

export default SettingDialog;
