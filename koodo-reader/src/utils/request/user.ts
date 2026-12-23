// 本地版切断官方账号服务：所有用户/令牌/Pro 相关请求改为空实现，
// 保留导出签名以兼容尚未清理的调用方，不触碰本地书库与自建数据源。
interface DisabledResponse {
  code: number;
  msg: string;
  data?: any;
}

const accountDisabled: DisabledResponse = {
  code: 401,
  msg: "Account service is disabled in local edition",
};

const disabledUserRequest = new Proxy(
  {},
  {
    get: () => async (): Promise<DisabledResponse> => accountDisabled,
  }
);

export const getUserRequest = async (): Promise<any> => disabledUserRequest;
export const resetUserRequest = () => {};
export const loginRegister = async (
  _service?: string,
  _code?: string
): Promise<DisabledResponse> => accountDisabled;
export const getTempToken = async (): Promise<DisabledResponse> =>
  accountDisabled;
export const fetchUserInfo = async (): Promise<DisabledResponse> =>
  accountDisabled;
export const updateUserConfig = async (_config?: any) => {};
export const getDeviceName = async () => "Desktop";
