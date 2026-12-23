import toast from "react-hot-toast";
import {
  ConfigService,
  KookitConfig,
} from "../../assets/lib/kookit-extra-browser.min";
import i18n from "../../i18n";
import { getServerRegion } from "../common";
import TokenService from "../storage/tokenService";
// 本地版不使用官方第三方鉴权中转；保留导出以便后续自建方案接入
const authDisabled = { code: 401, msg: "Third-party auth disabled", data: {} };
const disabledThirdpartyRequest = new Proxy(
  {},
  { get: () => async () => authDisabled }
);
export const getThirdpartyRequest = async (): Promise<any> =>
  disabledThirdpartyRequest;
export const resetThirdpartyRequest = () => {};
export const onSyncCallback = async (service: string, authCode: string) => {
  toast.loading(i18n.t("Adding"), { id: "adding-sync-id" });

  let response = await authThirdToken(
    service,
    authCode,
    getServerRegion() === "china" &&
      (service === "microsoft" ||
        service === "microsoft_exp" ||
        service === "dubox" ||
        service === "yiyiwu" ||
        service === "adrive")
      ? KookitConfig.ThirdpartyConfig.cnCallbackUrl
      : KookitConfig.ThirdpartyConfig.callbackUrl
  );
  let result = response.data;
  if (!result || !result.refresh_token) {
    toast.error(i18n.t("Authorization failed"), { id: "adding-sync-id" });
    return;
  }
  let region = "0";
  if (service === "pcloud" && authCode.indexOf("$") > -1) {
    // pCloud uses authCode with region info
    let parts = authCode.split("$");
    region = parts[1];
  }
  // FOR PCLOUD, THE REFRESH TOKEN IS THE ACCESS TOKEN, ACCESS TOKEN NEVER EXPIRES
  let res = await encryptToken(
    service,
    service === "yiyiwu" || service === "dubox"
      ? {
          refresh_token: result.refresh_token,
          access_token: result.access_token || "",
          expires_at:
            new Date().getTime() +
            (service === "yiyiwu" ? 30 * 60 * 1000 : 2592000 * 1000),
          region,
          auth_date: new Date().getTime(),
          service: service,
          version: 1,
        }
      : {
          refresh_token: result.refresh_token,
          region,
          auth_date: new Date().getTime(),
          service: service,
          version: 1,
        }
  );
  if (res.code === 200) {
    ConfigService.setListConfig(service, "dataSourceList");
    toast.success(i18n.t("Binding successful"), { id: "adding-sync-id" });
  }
  if (service === "yiyiwu") {
    toast(
      "115 网盘只推荐 115 会员使用，非会员基本上无法使用，并且由于 115 网盘严格的API限制，请务必启用 Koodo Sync，并且 1 小时内不要导入超过5本书以防止被 115 风控。如果出现了风控，请等待至少半小时再使用。",
      { duration: 10000 }
    );
  }
  return res;
};
export const encryptToken = async (service: string, config: any) => {
  // 自建数据源（WebDAV / S3 / FTP / SFTP 等）凭据直接存本地，
  // 由 TokenService 按设备指纹加密，不再经过官方服务器加解密。
  let syncToken = JSON.stringify(config);
  await TokenService.setToken(service + "_token", syncToken);
  return { code: 200, data: { encrypted_token: syncToken } };
};
export const decryptToken = async (service: string) => {
  let localToken = await TokenService.getToken(service + "_token");
  if (!localToken || localToken === "{}") {
    return { code: 500, data: { token: "" }, msg: "No local credential" };
  }
  try {
    JSON.parse(localToken);
    return { code: 200, data: { token: localToken } };
  } catch (error) {
    // 旧版官方加密凭据在本机无法解密：不请求官方接口，交由用户重新配置数据源
    toast.error(i18n.t("Decryption failed, error code") + ": invalid token");
    return {
      code: 500,
      data: { token: "" },
      msg: "Local credential cannot be decrypted",
    };
  }
};
export const getCloudSyncToken = async (): Promise<{
  code: number;
  data: any;
  msg?: string;
}> => authDisabled;
export const authThirdToken = async (
  _provider: string,
  _code: string,
  _redirectUri: string
): Promise<{ code: number; data: any; msg?: string }> => authDisabled;
export const refreshThirdToken = async (
  _provider: string,
  _refresh_token: string
): Promise<{ code: number; data: any; msg?: string }> => ({
  code: 503,
  data: {},
  msg: "Third-party auth disabled",
});
