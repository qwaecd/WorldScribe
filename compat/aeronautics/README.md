# WorldScribe · 航空学操作附属

独立的服务端附属 `ws_aeronautics`。按所属模组查看[航空学设备](../../docs/aeronautics.md)、[Simulated 操控与拆卸](../../docs/simulated.md)及 [Sable 船体事件与航迹配置](../../docs/sable.md)。

已有的 [Sable 定位](../sable/README.md)和 [Create 调速](../create/README.md)仍可独立使用。只需要船上原版放置、破坏或 Create 调速的服务器可以不安装本附属。

## 构建与安装

使用 JDK 21，从仓库根目录执行以下命令。主包和 Sable 定位附属已经构建时可直接执行最后一行。

```powershell
.\gradlew.bat --version
.\gradlew.bat build
.\gradlew.bat -p compat/sable build
.\gradlew.bat -p compat/aeronautics build
```

主包可通过 `-PworldscribeJar=<路径>` 指定。把 `compat/aeronautics/build/libs/worldscribe-aeronautics-0.1.0.jar`、主包 1.0.0 与 `ws_sable` 0.1.0 安装到专服。两端的游戏环境为 Minecraft 1.21.1、NeoForge 21.1.269、Create 6.0.10-280、Sable 2.0.7、Create: Aeronautics 1.3.3（内含 Simulated 和 Offroad 1.3.3）。Sable 自带 Veil 4.6.0 与 Companion 1.6.0。构建时只提取编译所需的嵌套 JAR，产物不打包这些依赖。无需额外安装 Veil 或 Companion。`ws_create` 可选。

建议在 `config/worldscribe-common.toml` 的 `[locations]` 中设 `requiredResolvers = ["ws_sable:plot_center_v1"]`。保持原有 `recordWorldSample` 策略。普通审计仅在变化发生时按需获取位置，不会随着飞船移动重写操作记录。
