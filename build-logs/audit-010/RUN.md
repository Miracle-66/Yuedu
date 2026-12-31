在仓库外解压，假设目录为 D:\audit。JDK 17，在仓库 rebuild 目录下运行 PowerShell：

```powershell
./gradlew.bat '-DauditRoot=D:\audit' -I D:\audit\audit.gradle :core:desktopTest :app:desktopTest --continue
```

检查两个模块 build/test-results/desktopTest 中带 Audit 的 XML。0.10 基线上预期 interleaving 和 noFalseFinish 两条失败；wheelZones 记录三个坐标的输出，不自动判定。修复后若移除无键 change，请把 interleaving 改为调用绑定 A 的真实会话，并保留重新读库断言。截图是 0.10 当前版本的离屏基准，不是修改后的设计。
