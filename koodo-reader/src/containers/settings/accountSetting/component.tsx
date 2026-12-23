import { useTranslation, Trans } from "react-i18next";

// 本地版：官方账号与会员体系已移除，仅保留占位以避免旧的 "account" 跳转报错
const AccountSetting = () => {
  const { t } = useTranslation();
  return (
    <div style={{ padding: "24px", lineHeight: 1.8 }}>
      <h3 style={{ margin: "0 0 8px" }}>{t("Local edition")}</h3>
      <p style={{ margin: 0, color: "var(--muted-foreground, #888)" }}>
        <Trans>
          No account or official server is required. Your library stays on this device.
        </Trans>
      </p>
    </div>
  );
};

export default AccountSetting;
