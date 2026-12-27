# WorldScribe · Sable 移动空间定位

独立 NeoForge 服务端附属 `ws_sable` 提供 `ws_sable:plot_center_v1` 定位方案。查点、事发地采样和船体事件的区别见 [Sable 记录范围](../../docs/sable.md)。坐标换算和归属判断见[设计文档](../../AUDIT_SABLE_COMPAT.md)。

## 构建与部署

在仓库根目录用 JDK 21 执行。已有包含附属 API 的主包时可略过 `jar`，或用 `-PworldscribeJar=绝对路径` 指定主包。

```powershell
.\gradlew.bat --version
.\gradlew.bat jar
.\gradlew.bat -p compat/sable build generatePomFileForAddonPublication generateMetadataFileForAddonPublication
```

- 在 Minecraft 1.21.1、NeoForge 21.1.268 两端安装生产版 `sable-neoforge-1.21.1-2.0.5.jar`。Sable 完整包内嵌 Companion 1.6.0、Rapier 和 Veil，不再单独安装。
- 在专服安装主包 `worldscribe-1.0.0.jar` 及 `compat/sable/build/libs/worldscribe-sable-0.1.0.jar`。本附属无需装在客户端。单独定位无需 Create 或航空学。主包单独构建及安装均不依赖 Sable。
- 在需要移动空间审计的服将以下两项合入 `config/worldscribe.properties`。已有必需解析器时用逗号追加。配置在开服时读取。

```properties
requiredResolvers=ws_sable:plot_center_v1
recordWorldSample=false
```

检查启动注册列表中的 `ws_sable` 和 `WorldScribe READY`，再用 `/worldscribe status` 核对 `resolvers`、`missing`、`locationProblems`。若漏装附属且未配置必需方案，主包无法识别 Sable 存储格。配置后缺失必需方案会停用全服实时方块定位，包括地面。已加载附属时，单个 plot 归属不明只拒绝受影响的操作。普通服无需上述配置。
